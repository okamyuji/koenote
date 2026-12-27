package work.okamyuji.koenote

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okio.IOException
import work.okamyuji.koenote.core.AppLock
import work.okamyuji.koenote.core.RecordingController
import work.okamyuji.koenote.core.RecordingStore
import work.okamyuji.koenote.core.SAMPLE_RATE
import work.okamyuji.koenote.core.Transcript

private const val PREVIEW_LENGTH = 60

sealed interface Screen {
    data object List : Screen

    data class Detail(val id: String) : Screen

    data object Licenses : Screen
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
)

/** 画面が作り直されても残る状態。プロセスに1つだけ作る */
class AppModel(
    val controller: RecordingController,
    val lock: AppLock,
    val platform: Platform,
    private val store: RecordingStore,
    private val scope: CoroutineScope,
) {
    private val summaries = MutableStateFlow<List<RecordingSummary>>(emptyList())
    private val currentScreen = MutableStateFlow<Screen>(Screen.List)
    private val currentMessage = MutableStateFlow<String?>(null)
    private val refreshing = Mutex()

    val recordings: StateFlow<List<RecordingSummary>> = summaries.asStateFlow()
    val screen: StateFlow<Screen> = currentScreen.asStateFlow()
    val message: StateFlow<String?> = currentMessage.asStateFlow()

    init {
        scope.launch {
            controller.state.map { it.id to it.transcribing }.distinctUntilChanged().collect { refresh() }
        }
        controller.resumePending()
    }

    fun show(screen: Screen) {
        open(screen)
        scope.launch { refresh() }
    }

    private fun open(screen: Screen) {
        platform.player.stop()
        currentMessage.value = null
        currentScreen.value = screen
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
                controller.open(id).edit(change)
                null
            }
        }
    }

    fun play(id: String, fromSample: Long) =
        platform.player.play(store.audio(id).toString(), fromSample * 1000 / SAMPLE_RATE)

    fun delete(id: String) {
        open(Screen.List)
        scope.launch {
            currentMessage.value = messageOf("削除できませんでした") {
                if (controller.delete(id)) null else "処理が終わってから削除してください"
            }
            refresh()
        }
    }

    fun unlock() {
        scope.launch { lock.unlock() }
    }

    fun onBackground() {
        platform.player.stop()
        lock.lock()
    }

    private suspend fun messageOf(failure: String, action: suspend () -> String?): String? = try {
        action()
    } catch (e: IOException) {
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
