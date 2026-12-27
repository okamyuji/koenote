package work.okamyuji.koenote.core

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * 音量で話者を決める偽の推論。0.25は話者0、0.5は話者1、0は無音。
 * 文字起こしは、声の出ている0.5秒ごとに「あ」か「い」を1つ返す。
 */
private class FakeEngine(private val chunkFrames: Int = 100) : SpeechEngine {
    var closed = 0
    var longestText = 0
    var fedSamples = 0L
    var failText = false
    val windows = mutableListOf<Float>()
    private val masks = mutableListOf<Byte>()
    private var emitted = 0
    private var finished = false

    override fun isSpeech(window: FloatArray): Boolean {
        assertEquals(WINDOW_SAMPLES, window.size)
        windows += window.asList()
        return window[0] != 0f
    }

    override fun transcribe(pcm: FloatArray): List<Token> {
        check(!failText) { "推論に失敗" }
        longestText = maxOf(longestText, pcm.size)
        return (0 until pcm.size step 8000).mapNotNull {
            when (pcm[it]) {
                0.25f -> Token("あ", it.toLong())
                0.5f -> Token("い", it.toLong())
                else -> null
            }
        }
    }

    /** 「い」の後ろに句点を付ける */
    override fun punctuate(text: CharArray) = ByteArray(text.size) { if (text[it] == 'い') 2 else 0 }

    override fun feedSpeakers(pcm: FloatArray) {
        fedSamples += pcm.size
        for (i in pcm.indices step 160) masks += if (pcm[i] == 0.25f) 1 else if (pcm[i] == 0.5f) 2 else 0
    }

    override fun finishSpeakers() {
        finished = true
    }

    override fun nextSpeakers(): ByteArray? {
        val size = minOf(chunkFrames, masks.size - emitted)
        if (size == 0 || size < chunkFrames && !finished) return null
        val start = emitted
        emitted += size
        return masks.subList(start, emitted).toByteArray()
    }

    override fun close() {
        closed++
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class TranscriptionWorkerTest {
    private val fs = FakeFileSystem().apply { emulateUnix() }
    private val store = RecordingStore(fs, "/r".toPath())
    private var config = ModelConfig("model", "transducer", emptyMap(), 80, 2, ChunkConfig(15.0, 0.4, 6.0, 0.4))
    private val engines = mutableListOf<FakeEngine>()
    private var newEngine: () -> FakeEngine = { FakeEngine() }
    private val done = MutableStateFlow(false)

    @AfterTest
    fun `開いたままのファイルがない`() = fs.checkNoOpenFiles()

    private fun worker(id: String) = TranscriptionWorker(store, id) {
        SpeechModel(config) { newEngine().also(engines::add) }
    }

    /** 話者0は8192、話者1は16384、nullは無音 */
    private fun pcm(vararg spans: Pair<Int?, Double>) = spans.flatMap { (speaker, seconds) ->
        val level: Short = when (speaker) { null -> 0; 0 -> 8192; else -> 16_384 }
        List((seconds * SAMPLE_RATE).toInt()) { level }
    }.toShortArray()

    private fun record(vararg spans: Pair<Int?, Double>): String {
        val id = store.create(1000, "model").id
        val audio = pcm(*spans)
        WavWriter(fs, store.audio(id)).use { it.append(audio, audio.size) }
        return id
    }

    /** 録音が続いている間の書き手。疑似ファイルシステムは、開き直した書き手の追記を開いたままの読み手に見せない */
    private fun live(vararg spans: Pair<Int?, Double>): Pair<String, WavWriter> {
        val id = store.create(1000, "model").id
        return id to WavWriter(fs, store.audio(id)).also { it.speak(*spans) }
    }

    private fun WavWriter.speak(vararg spans: Pair<Int?, Double>) = pcm(*spans).let { append(it, it.size) }

    private suspend fun finish(id: String): Transcript = worker(id).also { it.run(done) }.transcript.value

    private fun Transcript.lines() = utterances.map { it.speakerId to it.text }

    @Test
    fun `録音の終わりを待たずに最初の発言が出る`() = runTest {
        val id = store.create(1000, "model").id
        val recording = MutableStateFlow(true)
        val worker = worker(id)
        WavWriter(fs, store.audio(id)).use { writer ->
            val job = launch { worker.run(recording) }
            val first = pcm(0 to 2.0, null to 1.0)
            writer.append(first, first.size)
            advance()
            assertEquals("ああああ", worker.transcript.value.utterances.single().text)
            assertEquals(false, worker.transcript.value.finished)
            val second = pcm(1 to 2.0)
            writer.append(second, second.size)
            advance()
            recording.value = false
            job.join()
        }
        assertEquals(listOf<Pair<Int?, String>>(1 to "ああああ", 2 to "いいいい"), worker.transcript.value.lines())
        assertTrue(store.load(id).finished)
    }

    private fun TestScope.advance() {
        testScheduler.advanceTimeBy(2000)
        runCurrent()
    }

    @Test
    fun `話者の結果が届くまで発言者を決めない`() = runTest {
        newEngine = { FakeEngine(chunkFrames = 1000) }
        val id = record(0 to 2.0, null to 1.0, 1 to 2.0, null to 1.0)
        val recording = MutableStateFlow(true)
        val worker = worker(id)
        val job = launch { worker.run(recording) }
        advance()
        assertEquals(listOf<Pair<Int?, String>>(null to "ああああ", null to "いいいい"), worker.transcript.value.lines())
        recording.value = false
        job.join()
        assertEquals(listOf<Pair<Int?, String>>(1 to "ああああ", 2 to "いいいい"), worker.transcript.value.lines())
    }

    @Test
    fun `1つの区間に2人の声があれば発言を分ける`() = runTest {
        val result = finish(record(0 to 3.0, 1 to 3.0))
        assertEquals(listOf<Pair<Int?, String>>(1 to "ああああああ", 2 to "いいいいいい"), result.lines())
        assertEquals(listOf(Speaker(1, "話者1"), Speaker(2, "話者2")), result.speakers)
        assertEquals(result.utterances[0].end, result.utterances[1].start)
        assertEquals(result.utterances.map { it.id }.toSet().size, 2)
    }

    @Test
    fun `句読点を付ける設定なら文字起こしの結果に付ける`() = runTest {
        val id = record(1 to 2.0)
        config = config.copy(addPunctuation = true)
        assertEquals("い。い。い。い。", finish(id).utterances.single().text)
    }

    @Test
    fun `上限で切れた所には句読点を付けない`() = runTest {
        config = config.copy(addPunctuation = true)
        val whole = finish(record(1 to 20.0)).utterances.single()
        val words = whole.text.count { it == 'い' }
        assertEquals(words - 1, whole.text.count { it == '。' })
    }

    @Test
    fun `15秒の上限で切れた同じ人の話は録音が終わるとつながる`() = runTest {
        val result = finish(record(0 to 20.0))
        val whole = result.utterances.single()
        assertEquals(1, whole.speakerId)
        assertEquals("あ".repeat(whole.tokens.size), whole.text)
        assertTrue(whole.end - whole.start > 15 * SAMPLE_RATE)
    }

    @Test
    fun `話者の番号は話し始めた順に付ける`() = runTest {
        assertEquals(listOf<Pair<Int?, String>>(1 to "いいいい", 2 to "ああああ"), finish(record(1 to 2.0, null to 1.0, 0 to 2.0)).lines())
    }

    @Test
    fun `話者の結果より先に直した本文を残す`() = runTest {
        newEngine = { FakeEngine(chunkFrames = 1000) }
        val (id, writer) = live(0 to 3.0, 1 to 3.0)
        val recording = MutableStateFlow(true)
        val worker = worker(id)
        val job = launch { worker.run(recording) }
        writer.speak(null to 1.0)
        advance()
        worker.edit { it.editText(it.utterances.single().id, "直した") }
        writer.close()
        recording.value = false
        job.join()
        assertEquals(listOf<Pair<Int?, String>>(1 to "直した"), worker.transcript.value.lines())
    }

    @Test
    fun `話者の結果より先に分けた発言にもそれぞれ発言者が付く`() = runTest {
        newEngine = { FakeEngine(chunkFrames = 1000) }
        val id = record(0 to 3.0, 1 to 3.0, null to 1.0)
        val recording = MutableStateFlow(true)
        val worker = worker(id)
        val job = launch { worker.run(recording) }
        advance()
        worker.edit { it.splitUtterance(it.utterances.single().id, 6) }
        recording.value = false
        job.join()
        assertEquals(listOf<Pair<Int?, String>>(1 to "ああああああ", 2 to "いいいいいい"), worker.transcript.value.lines())
    }

    @Test
    fun `利用者が付けた発言者を上書きしない`() = runTest {
        newEngine = { FakeEngine(chunkFrames = 1000) }
        val id = record(0 to 2.0, null to 1.0)
        val recording = MutableStateFlow(true)
        val worker = worker(id)
        val job = launch { worker.run(recording) }
        advance()
        worker.edit { it.nameSpeaker(it.utterances.single().id, "話者1").renameSpeaker(1, "母") }
        recording.value = false
        job.join()
        assertEquals(listOf<Pair<Int?, String>>(1 to "ああああ"), worker.transcript.value.lines())
        assertEquals("母", worker.transcript.value.speakers.first().name)
    }

    @Test
    fun `統合した発言者はあとの結果でも統合先になる`() = runTest {
        val (id, writer) = live(0 to 2.0, null to 1.0, 1 to 2.0, null to 1.0)
        val recording = MutableStateFlow(true)
        val worker = worker(id)
        val job = launch { worker.run(recording) }
        advance()
        worker.edit { it.mergeSpeakers(from = 2, into = 1) }
        writer.speak(1 to 2.0)
        advance()
        writer.close()
        recording.value = false
        job.join()
        assertEquals(listOf(1, 1, 1), worker.transcript.value.utterances.map { it.speakerId })
        assertEquals(listOf(1), worker.transcript.value.speakers.map { it.id })
    }

    @Test
    fun `途中から再開しても発言が重ならない`() = runTest {
        val spans = arrayOf<Pair<Int?, Double>>(0 to 2.0, null to 1.0, 1 to 2.0, null to 1.0, 0 to 2.0)
        val expected = finish(record(*spans))
        engines.clear()

        val id = record(*spans)
        val recording = MutableStateFlow(true)
        val job = launch { worker(id).run(recording) }
        advance()
        job.cancel()
        job.join()
        val interrupted = store.load(id)
        assertEquals(false, interrupted.finished)
        assertEquals(2, interrupted.utterances.size)

        val resumed = finish(id)
        assertEquals(expected.lines(), resumed.lines())
        expected.utterances.zip(resumed.utterances) { a, b -> assertTrue(abs(a.start - b.start) < WINDOW_SAMPLES) }
        assertEquals(8L * SAMPLE_RATE, engines.last().fedSamples)
    }

    @Test
    fun `無音と短い録音と空の録音も正常に終わる`() = runTest {
        for (spans in listOf(arrayOf<Pair<Int?, Double>>(null to 5.0), arrayOf(0 to 0.1), arrayOf(0 to 0.0))) {
            val result = finish(record(*spans))
            assertTrue(result.finished)
            assertEquals(result.samples, result.transcribed)
        }
        assertEquals(2, engines.size, "空の録音では推論を作らない")
    }

    @Test
    fun `端数で届く音声を欠けも重なりもなく判定に渡す`() = runTest {
        val (id, writer) = live()
        val recording = MutableStateFlow(true)
        val job = launch { worker(id).run(recording) }
        val audio = ShortArray(20_000) { (it + 1).toShort() }
        audio.asList().chunked(700).forEach {
            writer.append(it.toShortArray(), it.size)
            advance()
        }
        assertEquals(20_000 - 20_000 % WINDOW_SAMPLES, engines.single().windows.size)
        writer.close()
        recording.value = false
        job.join()
        val expected = audio.map { it / 32_768f } + List(WINDOW_SAMPLES - 20_000 % WINDOW_SAMPLES) { 0f }
        assertEquals(expected, engines.single().windows)
        assertEquals(20_000, engines.single().fedSamples)
    }

    @Test
    fun `録音の開始前に消えた音声でも終わる`() = runTest {
        assertTrue(finish(store.create(1000, "model").id).finished)
    }

    @Test
    fun `長い話でも一度に15秒を超えて読まない`() = runTest {
        val result = finish(record(0 to 60.0))
        assertTrue(engines.single().longestText <= 15 * SAMPLE_RATE)
        assertEquals(0, result.utterances.first().start)
        assertEquals(60L * SAMPLE_RATE, result.utterances.last().end)
        result.utterances.zipWithNext { a, b -> assertEquals(a.end, b.start) }
    }

    @Test
    fun `終わったら推論を1回だけ閉じる`() = runTest {
        finish(record(0 to 2.0))
        assertEquals(listOf(1), engines.map { it.closed })
    }

    @Test
    fun `推論に失敗しても閉じて処理済みの位置を進めない`() = runTest {
        newEngine = { FakeEngine().apply { failText = true } }
        val id = record(0 to 2.0)
        assertFailsWith<IllegalStateException> { finish(id) }
        assertEquals(listOf(1), engines.map { it.closed })
        assertEquals(0, store.load(id).transcribed)
        assertEquals(false, store.load(id).finished)
    }

    @Test
    fun `メモリ不足で解放しても続きから処理する`() = runTest {
        val spans = arrayOf<Pair<Int?, Double>>(0 to 2.0, null to 1.0, 1 to 2.0, null to 1.0)
        val (id, writer) = live(*spans)
        val recording = MutableStateFlow(true)
        val worker = worker(id)
        val job = launch { worker.run(recording) }
        advance()
        worker.releaseEngine()
        advance()
        assertEquals(listOf(1), engines.map { it.closed })
        writer.speak(0 to 2.0)
        advance()
        writer.close()
        recording.value = false
        job.join()
        assertEquals(listOf(1, 1), engines.map { it.closed })
        assertEquals(listOf<Pair<Int?, String>>(1 to "ああああ", 2 to "いいいい", 1 to "ああああ"), worker.transcript.value.lines())
    }

    @Test
    fun `処理が終わった録音は推論を作らずに終わる`() = runTest {
        val id = record(0 to 2.0)
        val first = finish(id)
        engines.clear()
        assertEquals(first, finish(id))
        assertEquals(emptyList(), engines)
    }

    @Test
    fun `処理が終わったあとの編集も保存する`() = runTest {
        val id = record(0 to 2.0)
        val worker = worker(id)
        worker.run(done)
        worker.edit { it.editText(1, "直した") }
        assertEquals("直した", store.load(id).utterances.single().text)
    }

    @Test
    fun `使ったモデルの名前を残す`() = runTest {
        val id = record(0 to 2.0)
        store.save(store.load(id).copy(modelId = ""))
        assertEquals("model", finish(id).modelId)
    }
}
