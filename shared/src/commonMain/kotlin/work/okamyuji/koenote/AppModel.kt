package work.okamyuji.koenote

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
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
        platform.player.stop()
        currentScreen.value = screen
        scope.launch { refresh() }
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
        scope.launch { controller.open(id).edit(change) }
    }

    fun play(id: String, fromSample: Long) =
        platform.player.play(store.audio(id).toString(), fromSample * 1000 / SAMPLE_RATE)

    fun delete(id: String) {
        show(Screen.List)
        scope.launch {
            val deleted = controller.delete(id)
            currentMessage.value = if (deleted) null else "処理が終わってから削除してください"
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

    private fun refresh() {
        summaries.value = store.list().map { transcript ->
            val text = transcript.utterances.joinToString(" ") { it.text }
            RecordingSummary(transcript.id, transcript.createdAt, transcript.samples, text.take(PREVIEW_LENGTH))
        }
    }
}
