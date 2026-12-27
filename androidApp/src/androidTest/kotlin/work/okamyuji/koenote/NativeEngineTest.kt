package work.okamyuji.koenote

import androidx.test.platform.app.InstrumentationRegistry
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import okio.source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import work.okamyuji.koenote.core.ModelFiles
import work.okamyuji.koenote.core.SAMPLE_RATE
import work.okamyuji.koenote.core.WINDOW_SAMPLES
import work.okamyuji.koenote.core.WavReader
import work.okamyuji.koenote.core.installModels
import work.okamyuji.koenote.core.loadModelFiles

class NativeEngineTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext
    private val root = app.filesDir.toOkioPath() / "models"

    private fun files(): ModelFiles {
        val manifest = app.assets.open("models/manifest.txt").use { it.readBytes().decodeToString() }
        installModels(FileSystem.SYSTEM, root, manifest) { app.assets.open("models/$it").source() }
        return loadModelFiles(FileSystem.SYSTEM, root)
    }

    private fun speech(): FloatArray {
        val copy = app.cacheDir.toOkioPath() / "speech.wav"
        instrumentation.context.assets.open("speech.wav").use { input ->
            FileSystem.SYSTEM.write(copy) { writeAll(input.source()) }
        }
        return WavReader(FileSystem.SYSTEM, copy).use { it.read(0, it.samples().toInt()) }
    }

    @Test
    fun transcribesSpeechWithSpeakers() = NativeEngine(files()).use { engine ->
        val pcm = speech()
        val tokens = engine.transcribe(pcm)
        assertTrue(tokens.joinToString("") { it.text }.contains("絶望的"))
        assertEquals(tokens.map { it.start }.sorted(), tokens.map { it.start })
        assertTrue(tokens.last().start in SAMPLE_RATE..pcm.size)

        assertTrue(pcm.toList().chunked(WINDOW_SAMPLES).dropLast(1).any { engine.isSpeech(it.toFloatArray()) })

        assertEquals(null, engine.nextSpeakers())
        engine.feedSpeakers(pcm)
        engine.finishSpeakers()
        val masks = generateSequence { engine.nextSpeakers() }.toList().flatMap { it.asList() }
        assertEquals(pcm.size / 160, masks.size, 1)
        assertTrue(masks.count { it.toInt() != 0 } > masks.size / 2)

        assertEquals(emptyList<Any>(), engine.transcribe(FloatArray(10)))
    }

    private fun assertEquals(expected: Int, actual: Int, tolerance: Int) =
        assertTrue("$expected と $actual", kotlin.math.abs(expected - actual) <= tolerance)

    @Test
    fun reportsWhyTheModelCannotBeLoaded() {
        val files = files()
        val broken = ModelFiles(files.config.copy(files = files.config.files + ("encoder" to "tokens.txt")), files.diarization, root)
        val error = assertThrows(IllegalStateException::class.java) { NativeEngine(broken) }
        assertTrue(error.message.orEmpty().isNotEmpty())
    }
}
