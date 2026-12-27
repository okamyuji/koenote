@file:OptIn(ExperimentalForeignApi::class)

package work.okamyuji.koenote

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.toKString
import okio.FileSystem
import okio.Path.Companion.toPath
import okio.use
import platform.posix.getenv
import work.okamyuji.koenote.core.ModelFiles
import work.okamyuji.koenote.core.SAMPLE_RATE
import work.okamyuji.koenote.core.WINDOW_SAMPLES
import work.okamyuji.koenote.core.WavReader
import work.okamyuji.koenote.core.loadModelFiles
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NativeEngineTest {
    private val root = getenv("KOENOTE_ROOT")!!.toKString().toPath()
    private val models = root / "build/bundle/models"
    private val files = loadModelFiles(FileSystem.SYSTEM, models)
    private val pcm = WavReader(FileSystem.SYSTEM, root / "native/deps/audio/speech.wav").use {
        it.read(0, it.samples().toInt())
    }

    @Test
    fun transcribesSpeechWithSpeakers() = NativeEngine(files).use { engine ->
        val tokens = engine.transcribe(pcm)
        assertTrue("絶望的" in tokens.joinToString("") { it.text })
        assertEquals(tokens.map { it.start }.sorted(), tokens.map { it.start })
        assertTrue(tokens.last().start in SAMPLE_RATE..pcm.size)
        assertTrue(pcm.toList().chunked(WINDOW_SAMPLES).dropLast(1).any { engine.isSpeech(it.toFloatArray()) })

        assertNull(engine.nextSpeakers())
        engine.feedSpeakers(pcm)
        engine.finishSpeakers()
        val masks = generateSequence { engine.nextSpeakers() }.toList().flatMap { it.asList() }
        assertTrue(abs(pcm.size / 160 - masks.size) <= 1)
        assertTrue(masks.count { it.toInt() != 0 } > masks.size / 2)
        assertEquals(emptyList(), engine.transcribe(FloatArray(10)))
    }

    @Test
    fun reportsWhyTheModelCannotBeLoaded() {
        val broken = files.config.copy(files = files.config.files + ("encoder" to "tokens.txt"))
        val error = assertFailsWith<IllegalStateException> { NativeEngine(ModelFiles(broken, files.diarization, models)) }
        assertTrue(error.message.orEmpty().isNotEmpty())
    }
}
