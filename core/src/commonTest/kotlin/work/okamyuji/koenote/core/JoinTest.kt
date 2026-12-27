package work.okamyuji.koenote.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class JoinTest {
    private fun said(id: Int, start: Double, end: Double, text: String, speaker: Int? = 1) =
        Utterance(id, at(start), at(end), speaker, text, listOf(Token(text, at(start))))

    private fun at(seconds: Double) = (seconds * SAMPLE_RATE).toLong()

    private fun transcript(vararg utterances: Utterance) =
        Transcript("r", 0, "m", speakers = listOf(Speaker(1, "話者1"), Speaker(2, "話者2")), utterances = utterances.toList())

    private fun Transcript.texts() = utterances.map { it.text }

    @Test
    fun `同じ人の続きの発言をつなぐ`() {
        val first = said(1, 0.0, 15.0, "こうえ")
        val second = said(2, 15.0, 18.0, "んに")
        val joined = transcript(first, second, said(3, 18.5, 20.0, "いきます")).joinContinued().utterances.single()
        assertEquals(Triple(1, 0L, at(20.0)), Triple(joined.id, joined.start, joined.end))
        assertEquals("こうえんにいきます", joined.text)
        assertEquals(listOf("こうえ", "んに", "いきます"), joined.tokens.map { it.text })
    }

    @Test
    fun `話者が違うか決まっていなければつながない`() {
        val other = transcript(said(1, 0.0, 2.0, "あ"), said(2, 2.0, 4.0, "い", speaker = 2))
        assertEquals(listOf("あ", "い"), other.joinContinued().texts())
        val unknown = transcript(said(1, 0.0, 2.0, "あ", speaker = null), said(2, 2.0, 4.0, "い", speaker = null))
        assertEquals(listOf("あ", "い"), unknown.joinContinued().texts())
    }

    @Test
    fun `1秒以上あいたらつながない`() {
        assertEquals(listOf("あ", "い"), transcript(said(1, 0.0, 2.0, "あ"), said(2, 3.0, 4.0, "い")).joinContinued().texts())
        assertEquals(listOf("あい"), transcript(said(1, 0.0, 2.0, "あ"), said(2, 2.9, 4.0, "い")).joinContinued().texts())
    }

    @Test
    fun `30秒を超える長さにはしない`() {
        val exact = transcript(said(1, 0.0, 15.0, "あ"), said(2, 15.0, 30.0, "い"), said(3, 30.0, 31.0, "う"))
        assertEquals(listOf("あい", "う"), exact.joinContinued().texts())
        val late = transcript(said(1, 100.0, 115.0, "あ"), said(2, 115.0, 130.0, "い"))
        assertEquals(listOf("あい"), late.joinContinued().texts())
    }

    @Test
    fun `利用者が直した発言はつながない`() {
        val a = said(1, 0.0, 2.0, "あ")
        val b = said(2, 2.0, 4.0, "い")
        assertEquals(2, transcript(a.copy(textEdited = true), b).joinContinued().utterances.size)
        assertEquals(2, transcript(a, b.copy(textEdited = true)).joinContinued().utterances.size)
        assertEquals(2, transcript(a.copy(speakerEdited = true), b).joinContinued().utterances.size)
        assertEquals(2, transcript(a, b.copy(speakerEdited = true)).joinContinued().utterances.size)
    }

    private val a = said(1, 0.0, 2.0, "あ")
    private val b = said(2, 2.0, 4.0, "い")
    private val c = said(3, 4.0, 6.0, "う")

    @Test
    fun `編集中につながった発言は開いた部分だけを直す`() {
        val joined = transcript(a, b, c).joinContinued()
        val saved = joined.editText(b, "かき")
        assertEquals(listOf("あ", "かき", "う"), saved.texts())
        assertEquals(listOf(0L to at(2.0), at(2.0) to at(4.0), at(4.0) to at(6.0)), saved.utterances.map { it.start to it.end })
        assertEquals(listOf(1, 2, 3), saved.utterances.map { it.id })
        assertEquals(listOf("か", "いう"), joined.editText(a, "か").texts())
        assertEquals(listOf("あい", "か"), joined.editText(c, "か").texts())
    }

    @Test
    fun `編集中につながった発言も選んだ位置で分けられる`() {
        val long = b.copy(text = "いえ", tokens = listOf(Token("い", at(2.0)), Token("え", at(3.0))))
        val saved = transcript(a, long, c).joinContinued().splitUtterance(long, "いえ", 1)
        assertEquals(listOf("あ", "い", "え", "う"), saved.texts())
        assertEquals(4, saved.utterances.map { it.id }.toSet().size)
    }

    @Test
    fun `前後の発言と接しているだけなら前後を変えない`() {
        val before = a.copy(speakerId = 2)
        val after = c.copy(speakerId = 2)
        val saved = transcript(before, b, after).editText(b, "か")
        assertEquals(listOf(before, b.copy(text = "か", tokens = emptyList(), textEdited = true), after), saved.utterances)
    }

    @Test
    fun `つながる発言を開いて直さなければつながったまま残る`() {
        val joined = transcript(a, b, c).joinContinued()
        assertSame(joined, joined.editText(b, "い"))
    }
}
