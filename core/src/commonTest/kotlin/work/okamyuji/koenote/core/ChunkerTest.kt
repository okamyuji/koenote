package work.okamyuji.koenote.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChunkerTest {
    private val config = ChunkConfig(maxSeconds = 15.0, silenceSeconds = 0.4, searchSeconds = 6.0, speechThreshold = 0.4)
    private val loud = FloatArray(WINDOW_SAMPLES) { 0.5f }
    private val quiet = FloatArray(WINDOW_SAMPLES) { 0.01f }

    private fun Chunker.speak(windows: Int, window: FloatArray = loud) = (1..windows).mapNotNull { accept(window, true) }

    private fun Chunker.pause(windows: Int) = (1..windows).mapNotNull { accept(quiet, false) }

    @Test
    fun `無音だけなら何も切り出さない`() {
        val chunker = Chunker(config, 0)
        assertEquals(emptyList(), chunker.pause(1000))
        assertNull(chunker.finish())
    }

    @Test
    fun `無音が0点4秒を超えたら前後に余白を付けて切る`() {
        val chunker = Chunker(config, 0)
        chunker.pause(20)
        chunker.speak(30)
        assertEquals(emptyList(), chunker.pause(12))
        val chunk = chunker.pause(1).single()
        assertEquals(20L * WINDOW_SAMPLES - 4800, chunk.start)
        assertEquals(50L * WINDOW_SAMPLES + 1600, chunk.end)
    }

    @Test
    fun `短い間では切らない`() {
        val chunker = Chunker(config, 0)
        chunker.speak(30)
        assertEquals(emptyList(), chunker.pause(12))
        assertEquals(emptyList(), chunker.speak(30))
        assertEquals(SampleRange(0, 72L * WINDOW_SAMPLES), chunker.finish())
    }

    @Test
    fun `次の区間は前の区間と重ならない`() {
        val chunker = Chunker(config, 0)
        chunker.speak(30)
        val first = chunker.pause(13).single()
        chunker.speak(5)
        val second = assertNotNull(chunker.finish())
        assertTrue(second.start >= first.end)
        assertEquals(43L * WINDOW_SAMPLES - 4800, second.start)
    }

    @Test
    fun `前の区間の直後に話し始めたら前の終わりから始める`() {
        val short = Chunker(config.copy(silenceSeconds = 0.1), 0)
        short.speak(10)
        val first = short.pause(4).single()
        short.speak(5)
        assertEquals(first.end, assertNotNull(short.finish()).start)
    }

    @Test
    fun `切れ目のない124秒の話を15秒以下に途切れなく分ける`() {
        val chunker = Chunker(config, 0)
        val total = 124 * SAMPLE_RATE / WINDOW_SAMPLES
        val chunks = chunker.speak(total) + assertNotNull(chunker.finish())
        assertEquals(0, chunks.first().start)
        assertEquals(total.toLong() * WINDOW_SAMPLES, chunks.last().end)
        chunks.zipWithNext { a, b -> assertEquals(a.end, b.start) }
        assertTrue(chunks.all { it.end - it.start in 1..15L * SAMPLE_RATE })
    }

    @Test
    fun `上限では後ろ6秒のいちばん静かな所で切る`() {
        val chunker = Chunker(config, 0)
        chunker.speak(100)
        chunker.speak(3, quiet)
        chunker.speak(247)
        chunker.speak(3, FloatArray(WINDOW_SAMPLES) { 0.2f })
        val chunk = chunker.speak(200).first()
        assertEquals(351L * WINDOW_SAMPLES + WINDOW_SAMPLES / 2, chunk.end)
    }

    /** 上限は32窓、切る位置を探すのは後ろ16窓 */
    private val small = ChunkConfig(maxSeconds = 1.024, silenceSeconds = 0.32, searchSeconds = 0.512, speechThreshold = 0.4)

    private fun Chunker.speakLevels(vararg levels: Float) =
        levels.toList().mapNotNull { level -> accept(FloatArray(WINDOW_SAMPLES) { level }, true) }

    @Test
    fun `ちょうど上限に達した窓で切る`() {
        val chunker = Chunker(small, 32_000)
        assertEquals(emptyList(), chunker.speak(31))
        assertEquals(32_000, chunker.speak(1).single().start)
    }

    @Test
    fun `無音がちょうど決めた長さならまだ切らない`() {
        val chunker = Chunker(small, 0)
        chunker.speak(5)
        assertEquals(emptyList(), chunker.pause(10))
        assertEquals(1, chunker.pause(1).size)
    }

    @Test
    fun `探す範囲の先頭にある静かな所も選ぶ`() {
        val levels = FloatArray(32) { if (it in 16..18) 0.01f else 0.5f }
        assertEquals(17L * WINDOW_SAMPLES + 256, Chunker(small, 0).speakLevels(*levels).single().end)
    }

    @Test
    fun `一瞬の静けさより長く静かな所を選ぶ`() {
        val levels = FloatArray(32) { 0.5f }
        listOf(18, 20, 22, 23).forEach { levels[it] = 0.1f }
        listOf(27, 28, 29).forEach { levels[it] = 0.2f }
        assertEquals(28L * WINDOW_SAMPLES + 256, Chunker(small, 0).speakLevels(*levels).single().end)
    }

    @Test
    fun `途中の位置から再開できる`() {
        val chunker = Chunker(config, 32_000)
        chunker.speak(5)
        assertEquals(SampleRange(32_000, 32_000L + 5 * WINDOW_SAMPLES), chunker.finish())
    }
}
