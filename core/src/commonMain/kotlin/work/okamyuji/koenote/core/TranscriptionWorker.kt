package work.okamyuji.koenote.core

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import kotlin.concurrent.Volatile

private const val BLOCK_SAMPLES = 31 * WINDOW_SAMPLES
private const val POLL_MS = 500L
private const val RELEASE_PAUSE_MS = 30_000L

/** 録音ファイルを後ろから追いかけて文字にする。途中で終わっても、次は処理済みの位置から続ける */
class TranscriptionWorker(
    private val store: RecordingStore,
    private val id: String,
    private val loadModel: suspend () -> SpeechModel,
) {
    private val state = MutableStateFlow(store.load(id))
    private val editing = Mutex()

    @Volatile
    private var releaseRequested = false

    val transcript: StateFlow<Transcript> = state.asStateFlow()

    suspend fun edit(change: (Transcript) -> Transcript) = editing.withLock {
        val changed = change(state.value)
        if (changed != state.value) {
            store.save(changed)
            state.value = changed
        }
    }

    /** メモリが足りないときに呼ぶ。録音中は少し待ってから、続きを処理する */
    fun releaseEngine() {
        releaseRequested = true
    }

    /** [recording]がfalseになり、残りをすべて処理したら戻る */
    suspend fun run(recording: StateFlow<Boolean>) {
        if (state.value.finished) return
        if (store.hasAudio(id)) {
            val model = loadModel()
            store.openAudio(id).use { Session(it, model).use { session -> session.follow(recording) } }
        }
        edit { it.joinContinued().copy(finished = true) }
    }

    private inner class Session(private val audio: WavReader, private val model: SpeechModel) : AutoCloseable {
        private val chunker = Chunker(model.config.chunk, state.value.transcribed)
        private var timeline = SpeakerTimeline()
        private var engine: SpeechEngine? = null
        private var textPosition = state.value.transcribed
        private var speakerPosition = 0L

        suspend fun follow(recording: StateFlow<Boolean>) {
            while (true) {
                yield()
                if (releaseRequested) pause(recording)
                // 録音の終わりを先に見ないと、最後に書かれた音声を読み落とす
                val live = recording.value
                val moved = advance(live)
                if (moved) continue
                if (!live) return finish(audio.samples())
                delay(POLL_MS)
            }
        }

        private suspend fun pause(recording: StateFlow<Boolean>) {
            releaseRequested = false
            close()
            // 話者分離は途中から続けられないので、先頭からやり直す
            timeline = SpeakerTimeline()
            speakerPosition = 0
            withTimeoutOrNull(RELEASE_PAUSE_MS) { recording.first { !it } }
        }

        /** 1ブロック分だけ進める。進むものがなければfalse */
        private suspend fun advance(live: Boolean): Boolean {
            val speakers = audio.read(speakerPosition, BLOCK_SAMPLES)
            val text = readWindows(live)
            if (speakers.isEmpty() && text.isEmpty()) return false
            if (speakers.isNotEmpty()) {
                engine().feedSpeakers(speakers)
                speakerPosition += speakers.size
            }
            text.forEach { window ->
                val chunk = chunker.accept(window, engine().isSpeech(window))
                textPosition += WINDOW_SAMPLES
                if (chunk != null) transcribe(chunk)
            }
            collectSpeakers(complete = false)
            return true
        }

        /** 録音中は端数を次に回し、終わったあとは無音で埋める */
        private fun readWindows(live: Boolean): List<FloatArray> {
            val windows = audio.read(textPosition, BLOCK_SAMPLES).asList().chunked(WINDOW_SAMPLES)
            val usable = if (live) windows.filter { it.size == WINDOW_SAMPLES } else windows
            return usable.map { it.toFloatArray().copyOf(WINDOW_SAMPLES) }
        }

        private suspend fun transcribe(chunk: SampleRange) {
            val available = audio.samples()
            val end = minOf(chunk.end, available)
            val words = decodeTokens(engine().transcribe(audio.read(chunk.start, (end - chunk.start).toInt())))
                .map { it.copy(start = it.start + chunk.start) }
            val tokens =
                if (model.config.addPunctuation) words.punctuated(chunk.continues, engine()::punctuate) else words
            val text = tokens.joinToString("") { it.text }
            edit {
                val utterance = Utterance(it.nextUtteranceId(), chunk.start, end, null, text, tokens)
                it.copy(
                    modelId = model.config.id,
                    samples = available,
                    transcribed = end,
                    utterances = if (text.isBlank()) it.utterances else it.utterances + utterance,
                )
            }
        }

        private suspend fun finish(available: Long) {
            chunker.finish()?.let { transcribe(it) }
            if (available > 0) {
                engine().finishSpeakers()
                collectSpeakers(complete = true)
            }
            edit { it.copy(modelId = model.config.id, samples = available, transcribed = available) }
        }

        private suspend fun collectSpeakers(complete: Boolean) {
            generateSequence { engine().nextSpeakers() }.forEach(timeline::append)
            edit { it.assignSpeakers(timeline, complete) }
        }

        private fun engine(): SpeechEngine = engine ?: model.newEngine().also { engine = it }

        override fun close() {
            engine?.close()
            engine = null
        }
    }
}
