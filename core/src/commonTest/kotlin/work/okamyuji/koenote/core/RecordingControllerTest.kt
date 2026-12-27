package work.okamyuji.koenote.core

import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okio.IOException
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

private const val MB = 1024L * 1024

private class FakeMicrophone : Microphone {
    var starts = 0
    var stops = 0
    var failure: Exception? = null
    private var listener: Microphone.Listener? = null

    override fun start(listener: Microphone.Listener) {
        starts++
        failure?.let { throw it }
        this.listener = listener
    }

    fun interrupt(started: Boolean) = listener?.onInterrupted(started)

    override fun stop() {
        stops++
    }

    fun speak(seconds: Double, level: Short = 8192) {
        val buffer = ShortArray((seconds * SAMPLE_RATE).toInt() + 100) { level }
        listener?.onPcm(buffer, buffer.size - 100)
        // 渡したあとの配列は使い回される
        buffer.fill(0)
    }
}

/** 音声があれば区間ごとに「あ」を1つ返す */
private class OneWordEngine(private val log: MutableList<String>) : SpeechEngine {
    private var blocks = 0

    override fun isSpeech(window: FloatArray) = window[0] != 0f

    override fun transcribe(pcm: FloatArray) = listOf(Token("あ", 0))

    override fun punctuate(text: CharArray) = ByteArray(text.size)

    override fun feedSpeakers(pcm: FloatArray) {
        blocks++
    }

    override fun finishSpeakers() = Unit

    override fun nextSpeakers(): ByteArray? = if (blocks > 0) ByteArray(100) { 1 }.also { blocks-- } else null

    override fun close() {
        log += "close"
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class RecordingControllerTest {
    private val fs = FakeFileSystem().apply { emulateUnix() }
    private val store = RecordingStore(fs, "/r".toPath())
    private val config = ModelConfig("model", "transducer", emptyMap(), 80, 2, ChunkConfig(15.0, 0.4, 6.0, 0.4))
    private val microphone = FakeMicrophone()
    private val engines = mutableListOf<String>()
    private var clock = 1000L
    private var free = 10_000 * MB
    private var readFree: () -> Long = { free }
    private var newEngine: () -> SpeechEngine = {
        engines += "open"
        OneWordEngine(engines)
    }

    private fun TestScope.controller() = RecordingController(store, microphone, backgroundScope, { clock }, { readFree() }) {
        TranscriptionWorker(store, it) { SpeechModel(config) { newEngine() } }
    }

    private fun TestScope.advance(ms: Long = 1000) {
        testScheduler.advanceTimeBy(ms)
        runCurrent()
    }

    @Test
    fun `始めてから止めるまでの音声と文字が残る`() = runTest {
        val controller = controller()
        assertEquals(RecordingState(), controller.state.value)
        controller.start()
        advance()
        microphone.speak(2.0)
        advance()
        val id = store.list().single().id
        assertEquals(id, controller.state.value.id)
        assertEquals(32_000, controller.state.value.samples)
        assertEquals(RecordingState(id, samples = 32_000, transcribing = id), controller.state.value)
        controller.stop()
        advance(3000)
        assertEquals(RecordingState(), controller.state.value)
        assertEquals(1, microphone.stops)
        assertEquals("あ", store.load(id).utterances.single().text)
        assertTrue(store.load(id).finished)
        store.openAudio(id).use {
            assertEquals(32_000, it.samples())
            assertTrue(it.read(0, 32_000).all { sample -> sample == 0.25f })
        }
    }

    @Test
    fun `何度押しても録音は1本だけ`() = runTest {
        val controller = controller()
        repeat(3) { controller.start() }
        advance()
        controller.start()
        microphone.speak(1.0)
        advance()
        assertEquals(1, microphone.starts)
        assertEquals(1, store.list().size)
        repeat(3) { controller.stop() }
        advance(3000)
        controller.stop()
        advance(3000)
        assertEquals(1, microphone.stops)
    }

    @Test
    fun `止めたあとにもう一度始めると別の録音になる`() = runTest {
        val controller = controller()
        repeat(2) {
            controller.start()
            advance()
            microphone.speak(1.0)
            controller.stop()
            advance(3000)
        }
        assertEquals(listOf(16_000L, 16_000L), store.list().map { it.samples })
    }

    @Test
    fun `中断した時刻を残して再開後も同じ録音に続ける`() = runTest {
        val controller = controller()
        controller.start()
        advance()
        microphone.speak(1.0)
        clock = 5000
        microphone.interrupt(true)
        advance()
        assertEquals(RecordingStatus.Interrupted, controller.state.value.status)
        assertTrue(controller.state.value.interrupted)
        clock = 9000
        microphone.interrupt(false)
        microphone.speak(1.0)
        advance()
        assertEquals(RecordingStatus.Recording, controller.state.value.status)
        assertEquals(false, controller.state.value.interrupted)
        controller.stop()
        advance(3000)
        val transcript = store.list().single()
        assertEquals(listOf(Gap(16_000, 5000)), transcript.gaps)
        assertEquals(32_000, transcript.samples)
    }

    @Test
    fun `空きが足りなければ始めない`() = runTest {
        val controller = controller()
        free = 500 * MB - 1
        controller.start()
        advance()
        assertEquals(RecordingStatus.Stopped, controller.state.value.status)
        assertTrue(controller.state.value.error.orEmpty().contains("空き容量"))
        assertEquals(0, microphone.starts)
        assertEquals(emptyList(), store.list())
        free = 500 * MB
        controller.start()
        advance()
        assertEquals(RecordingStatus.Recording, controller.state.value.status)
        assertNull(controller.state.value.error)
    }

    @Test
    fun `空き容量を調べられなければ理由を出してまた始められる`() = runTest {
        val controller = controller()
        readFree = { throw IOException("保存先がない") }
        controller.start()
        advance()
        assertTrue(controller.state.value.error.orEmpty().contains("保存先がない"))
        readFree = { free }
        controller.start()
        advance()
        assertEquals(RecordingStatus.Recording, controller.state.value.status)
    }

    @Test
    fun `途中で空きが減ったらそれまでの音声を残して止まる`() = runTest {
        val controller = controller()
        controller.start()
        advance()
        microphone.speak(1.0)
        advance()
        free = 500 * MB
        microphone.speak(0.5)
        advance()
        assertEquals(RecordingStatus.Recording, controller.state.value.status)
        free = 0
        microphone.speak(1.0)
        advance(3000)
        assertEquals(RecordingStatus.Stopped, controller.state.value.status)
        assertTrue(controller.state.value.error.orEmpty().contains("空き容量"))
        assertEquals(1, microphone.stops)
        assertEquals(40_000, store.list().single().samples)
    }

    @Test
    fun `マイクを使えなければ理由を出し空の録音を残さない`() = runTest {
        val controller = controller()
        microphone.failure = IllegalStateException("権限がない")
        controller.start()
        advance()
        assertEquals(RecordingStatus.Stopped, controller.state.value.status)
        assertTrue(controller.state.value.error.orEmpty().contains("権限がない"))
        assertEquals(emptyList(), store.list())
        microphone.failure = null
        controller.start()
        advance()
        assertEquals(RecordingStatus.Recording, controller.state.value.status)
    }

    @Test
    fun `モデルが使えなくても録音は続き次の機会に文字にする`() = runTest {
        val working = newEngine
        newEngine = { throw IllegalArgumentException("model.jsonの誤り") }
        val controller = controller()
        controller.start()
        microphone.speak(0.0)
        advance()
        microphone.speak(1.0)
        advance()
        assertEquals(RecordingStatus.Recording, controller.state.value.status)
        assertTrue(controller.state.value.error.orEmpty().contains("model.jsonの誤り"))
        microphone.speak(1.0)
        controller.stop()
        advance(3000)
        assertEquals(RecordingStatus.Stopped, controller.state.value.status)
        assertEquals(false, store.list().single().finished)
        newEngine = working
        controller.resumePending()
        advance(3000)
        assertTrue(store.list().single().finished)
        assertEquals(32_000, store.list().single().samples)
        assertNull(controller.state.value.error)
    }

    @Test
    fun `前回の残りを古い順に1つずつ処理する`() = runTest {
        for (time in listOf(2000L, 1000L)) {
            val id = store.create(time, "m").id
            WavWriter(fs, store.audio(id)).use { it.append(ShortArray(16_000) { 8192 }, 16_000) }
        }
        val controller = controller()
        controller.resumePending()
        controller.resumePending()
        runCurrent()
        advanceUntilIdle()
        assertEquals(listOf("open", "close", "open", "close"), engines)
        assertTrue(store.list().all { it.finished })
        assertEquals(RecordingState(), controller.state.value)
    }

    @Test
    fun `落ちた録音の見出しを直してから処理する`() = runTest {
        val id = store.create(1000, "m").id
        val bytes = WavWriter(fs, store.audio(id)).use {
            it.append(ShortArray(16_000) { 8192 }, 16_000)
            fs.read(store.audio(id)) { readByteArray() }
        }
        fs.write(store.audio(id)) { write(bytes) }
        controller().resumePending()
        advance(3000)
        assertEquals(32_000, fs.read(store.audio(id)) { skip(40); readIntLe() })
    }

    @Test
    fun `残りを処理している間は文字起こし中と表示する`() = runTest {
        val id = store.create(1000, "m").id
        WavWriter(fs, store.audio(id)).use { it.append(ShortArray(16_000) { 8192 }, 16_000) }
        val seen = mutableListOf<RecordingState>()
        lateinit var controller: RecordingController
        newEngine = {
            seen += controller.state.value
            OneWordEngine(engines)
        }
        controller = controller()
        controller.resumePending()
        advance(3000)
        assertEquals(listOf(RecordingState(transcribing = id)), seen)
        assertEquals(RecordingStatus.Transcribing, seen.single().status)
        assertEquals(RecordingState(), controller.state.value)
    }

    @Test
    fun `同じ録音には同じ編集の窓口を返す`() = runTest {
        val controller = controller()
        controller.start()
        advance()
        val id = store.list().single().id
        assertSame(controller.open(id), controller.open(id))
        microphone.speak(1.0)
        controller.stop()
        advance(3000)
        assertTrue(controller.open(id).transcript.value.finished)
    }

    @Test
    fun `処理中の録音は消さず終わった録音は消す`() = runTest {
        val controller = controller()
        controller.start()
        advance()
        val id = store.list().single().id
        assertEquals(false, controller.delete(id))
        microphone.speak(1.0)
        controller.stop()
        advance(3000)
        assertEquals(true, controller.delete(id))
        assertEquals(emptyList(), store.list())
    }

    @Test
    fun `メモリが足りないときは処理中の推論を閉じる`() = runTest {
        val controller = controller()
        controller.releaseMemory()
        controller.start()
        advance()
        microphone.speak(1.0)
        advance()
        assertEquals(listOf("open"), engines)
        controller.releaseMemory()
        advance()
        assertEquals(listOf("open", "close"), engines)
        assertEquals(RecordingStatus.Recording, controller.state.value.status)
    }

    @Test
    fun `書き込みに失敗したら止めて理由を出す`() = runTest {
        val controller = controller()
        controller.start()
        advance()
        microphone.speak(1.0)
        advance()
        readFree = { throw IOException("保存先がない") }
        microphone.speak(1.0)
        advance(3000)
        assertEquals(1, microphone.stops)
        assertTrue(controller.state.value.error.orEmpty().contains("保存先がない"))
        assertEquals(RecordingStatus.Stopped, controller.state.value.status)
        assertTrue(store.list().single().finished)
    }

    @Test
    fun `残りが続く間は止まった状態を挟まない`() = runTest {
        repeat(3) { index ->
            val id = store.create(1000L + index, "m").id
            WavWriter(fs, store.audio(id)).use { it.append(ShortArray(SAMPLE_RATE) { 8192 }, SAMPLE_RATE) }
        }
        val controller = controller()
        val seen = mutableListOf<RecordingStatus>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { controller.state.collect { seen += it.status } }
        controller.resumePending()
        advance(5000)
        assertTrue(store.list().all { it.finished })
        assertEquals(
            listOf(RecordingStatus.Stopped, RecordingStatus.Transcribing, RecordingStatus.Stopped),
            seen.fold(emptyList<RecordingStatus>()) { all, one -> if (all.lastOrNull() == one) all else all + one },
        )
    }

    @Test
    fun `残りが複数あっても録音中のものを先に文字にする`() = runTest {
        val old = listOf(500L, 600L).map { time ->
            store.create(time, "m").id.also { id ->
                WavWriter(fs, store.audio(id)).use { it.append(ShortArray(SAMPLE_RATE) { 8192 }, SAMPLE_RATE) }
            }
        }
        val controller = RecordingController(store, microphone, backgroundScope, { clock }, { readFree() }) {
            TranscriptionWorker(store, it) {
                delay(1000)
                SpeechModel(config) { newEngine() }
            }
        }
        controller.resumePending()
        advance(500)
        assertEquals(old.first(), controller.state.value.transcribing)
        controller.start()
        advance(100)
        microphone.speak(1.0)
        advance(1000)
        assertEquals("1000", controller.state.value.transcribing)
        controller.stop()
        advance(5000)
        assertTrue(old.all { store.load(it).finished })
    }
}
