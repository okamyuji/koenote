package work.okamyuji.koenote

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.text.TextRange
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okio.IOException
import work.okamyuji.koenote.core.AppLock
import work.okamyuji.koenote.core.RecordingController
import work.okamyuji.koenote.core.RecordingStore
import work.okamyuji.koenote.core.SAMPLE_RATE
import work.okamyuji.koenote.core.Transcript
import work.okamyuji.koenote.core.Utterance
import work.okamyuji.koenote.core.WordStore
import work.okamyuji.koenote.core.editText

private const val PREVIEW_LENGTH = 60
private const val MAX_HISTORY = 100

sealed interface Screen {
    data object List : Screen

    data class Detail(val id: String, val editing: Boolean = false) : Screen

    data object Licenses : Screen

    /** 施錠されて画面が消えても、書きかけの言葉を残す */
    class Words(words: kotlin.collections.List<String>) : Screen {
        val field = TextFieldState(words.joinToString("\n"))
    }
}

/** いま直している1つの発言。長い会話でも、入力欄はこの1つだけを作る */
class ActiveEdit(val recordingId: String, val utterance: Utterance, cursor: Int) {
    val field = TextFieldState(utterance.text, TextRange(cursor))
}

data class RecordingSummary(val id: String, val createdAt: Long, val samples: Long, val preview: String)

data class License(val name: String, val text: String)

interface Player {
    /** 再生している録音の位置（ミリ秒）。止まっていればnull */
    val position: StateFlow<Long?>

    fun play(path: String, fromMs: Long)

    fun stop()
}

/** OSごとに違うもの */
class Platform(
    val player: Player,
    /** マイクの使用を利用者に尋ね、許可されていればtrue */
    val requestMicrophone: suspend () -> Boolean,
    val formatDate: (Long) -> String,
    val licenses: () -> List<License>,
    /** 渡した言葉のうち、文字起こしのモデルで使えるもの */
    val usableWords: suspend (List<String>) -> List<String>,
)

/** 画面が作り直されても残る状態。プロセスに1つだけ作る */
class AppModel(
    val controller: RecordingController,
    val lock: AppLock,
    val platform: Platform,
    private val store: RecordingStore,
    private val words: WordStore,
    private val scope: CoroutineScope,
) {
    private val summaries = MutableStateFlow<List<RecordingSummary>>(emptyList())
    private val currentScreen = MutableStateFlow<Screen>(Screen.List)
    private val currentMessage = MutableStateFlow<String?>(null)
    private val refreshing = Mutex()
    private val currentEdit = MutableStateFlow<ActiveEdit?>(null)
    private val committing = Mutex()
    private val history = MutableStateFlow<List<Transcript>>(emptyList())

    val recordings: StateFlow<List<RecordingSummary>> = summaries.asStateFlow()
    val screen: StateFlow<Screen> = currentScreen.asStateFlow()
    val message: StateFlow<String?> = currentMessage.asStateFlow()
    val activeEdit: StateFlow<ActiveEdit?> = currentEdit.asStateFlow()

    /** 元に戻せる編集の、直前の状態。録音の画面を離れるまで覚える */
    val undoable: StateFlow<List<Transcript>> = history.asStateFlow()

    init {
        scope.launch {
            controller.state.map { it.id to it.transcribing }.distinctUntilChanged().collect { refresh() }
        }
        controller.resumePending()
    }

    fun show(screen: Screen) = commitEdit {
        open(screen)
        refresh()
    }

    private fun open(screen: Screen) {
        platform.player.stop()
        currentMessage.value = null
        if (screen !is Screen.Detail) history.value = emptyList()
        currentScreen.value = screen
    }

    fun showWords() = commitEdit { open(Screen.Words(words.read())) }

    /** 保存してから一覧に戻り、使えない言葉があれば伝える */
    fun finishWords(screen: Screen.Words) {
        scope.launch {
            currentMessage.value = messageOf("保存できませんでした") {
                words.write(screen.field.text.toString())
                open(Screen.List)
                messageOf("登録した言葉を確かめられませんでした") { unusableWords(words.read()) }
            }
        }
    }

    private suspend fun unusableWords(saved: List<String>): String? {
        val unusable = saved - platform.usableWords(saved).toSet()
        if (unusable.isEmpty()) return null
        return unusable.joinToString("", postfix = "は使えません。英数字、記号、モデルの知らない漢字を含まない言葉にしてください") { "「$it」" }
    }

    fun startRecording() {
        platform.player.stop()
        scope.launch {
            val allowed = platform.requestMicrophone()
            currentMessage.value = if (allowed) null else "マイクを使えません。端末の設定で、コエノートにマイクの使用を許可してください"
            if (allowed) controller.start()
        }
    }

    /** 止めたあとは、その録音の文字起こしを続けて見せる */
    fun stopRecording() {
        controller.state.value.id?.let { currentScreen.value = Screen.Detail(it) }
        controller.stop()
    }

    fun edit(id: String, change: (Transcript) -> Transcript) {
        scope.launch {
            currentMessage.value = messageOf("保存できませんでした") {
                apply(id, change)
                null
            }
        }
    }

    fun startEdit(id: String, utteranceId: Int, cursor: Int) = commitEdit {
        platform.player.stop()
        val utterance = controller.open(id).transcript.value.utterances.firstOrNull { it.id == utteranceId }
        currentScreen.value = Screen.Detail(id, editing = true)
        currentEdit.value = utterance?.let { ActiveEdit(id, it, cursor.coerceIn(0, it.text.length)) }
    }

    /** 直している本文を保存してから、同じ発言に[change]を加える */
    fun changeEdited(change: (Transcript, Utterance, String, Int) -> Transcript) {
        val active = currentEdit.value ?: return
        val text = active.field.text.toString()
        val cursor = active.field.selection.start
        commitEdit { apply(active.recordingId) { change(it, active.utterance, text, cursor) } }
    }

    /** 保存できたときだけ[next]へ進む。保存できなければ、直した本文を入力欄に残す */
    fun commitEdit(next: suspend () -> Unit = {}) {
        scope.launch {
            committing.withLock {
                currentMessage.value = messageOf("保存できませんでした") {
                    currentEdit.value?.let { save(it) }
                    currentEdit.value = null
                    next()
                    null
                }
            }
        }
    }

    /** 文字起こしの途中の状態には戻さない。あとから届いた発言が消えてしまうため */
    private suspend fun apply(id: String, change: (Transcript) -> Transcript) {
        var previous: Transcript? = null
        controller.open(id).edit { before -> change(before).also { previous = before.takeIf { _ -> before.finished && it != before } } }
        previous?.let { before -> history.update { (it + before).takeLast(MAX_HISTORY) } }
    }

    fun undo(id: String) = commitEdit {
        val before = history.value.lastOrNull { it.id == id } ?: return@commitEdit
        controller.open(id).edit { before }
        history.update { it - before }
    }

    /** 保存している間に打たれた文字も残す */
    private suspend fun save(active: ActiveEdit) {
        var saved = active.utterance
        while (saved.text != active.field.text.toString()) {
            val before = saved
            val text = active.field.text.toString()
            apply(active.recordingId) { it.editText(before, text) }
            saved = before.copy(text = text)
        }
    }

    fun play(id: String, fromSample: Long) =
        platform.player.play(store.audio(id).toString(), fromSample * 1000 / SAMPLE_RATE)

    fun delete(id: String) {
        scope.launch {
            currentMessage.value = messageOf("削除できませんでした") {
                if (controller.delete(id)) {
                    currentEdit.value = null
                    open(Screen.List)
                    null
                } else {
                    "処理が終わってから削除してください"
                }
            }
            refresh()
        }
    }

    fun unlock() {
        scope.launch { lock.unlock() }
    }

    fun onBackground() {
        commitEdit { (currentScreen.value as? Screen.Words)?.let { words.write(it.field.text.toString()) } }
        platform.player.stop()
        lock.lock()
    }

    private suspend fun messageOf(failure: String, action: suspend () -> String?): String? = try {
        action()
    } catch (e: IOException) {
        "$failure: ${e.message}"
    } catch (e: IllegalArgumentException) {
        "$failure: ${e.message}"
    }

    /** 古い読み取りの結果が新しい一覧を上書きしないよう、1回ずつ読む */
    private suspend fun refresh() = refreshing.withLock {
        summaries.value = store.list().map { transcript ->
            val text = transcript.utterances.joinToString(" ") { it.text }
            RecordingSummary(transcript.id, transcript.createdAt, transcript.samples, text.take(PREVIEW_LENGTH))
        }
    }
}
