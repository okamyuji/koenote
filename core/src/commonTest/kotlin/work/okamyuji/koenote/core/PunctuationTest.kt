package work.okamyuji.koenote.core

import kotlin.test.Test
import kotlin.test.assertEquals

class PunctuationTest {
    private val asked = mutableListOf<String>()

    /** [marks]は文字ごとの記号の番号。足りない分は記号なし */
    private fun List<Token>.punctuate(marks: String, continues: Boolean = false) = punctuated(continues) { text ->
        val from = asked.sumOf { it.length }
        asked += text.concatToString()
        ByteArray(text.size) { ((marks.getOrNull(from + it) ?: '0') - '0').toByte() }
    }

    private fun tokens(vararg texts: String) = texts.mapIndexed { index, text -> Token(text, index * 100L) }

    @Test
    fun `単語の後ろに記号を足す`() {
        val result = tokens("何時", "ですか", "では", "また").punctuate("000030100".take(5) + "0102")
        assertEquals("何時ですか？では、また。", result.joinToString("") { it.text })
        assertEquals(listOf("何時ですかではまた"), asked)
        assertEquals(listOf(0L, 100L, 100L, 200L, 200L, 300L, 300L), result.map { it.start })
    }

    @Test
    fun `単語の途中の記号は単語の後ろに置く`() {
        assertEquals("ました。はい", tokens("ました", "はい").punctuate("02000").joinToString("") { it.text })
    }

    @Test
    fun `もとの記号は付け直す`() {
        val result = tokens("はい。", "？", "え、！", "と").punctuate("0100")
        assertEquals("はい、えと", result.joinToString("") { it.text })
        assertEquals(listOf("はいえと"), asked)
    }

    @Test
    fun `話の途中で切れた区間の終わりには記号を付けない`() {
        assertEquals("はい。でも", tokens("はい", "でも").punctuate("0202", continues = true).joinToString("") { it.text })
        assertEquals("はい。でも。", tokens("はい", "でも").also { asked.clear() }.punctuate("0202").joinToString("") { it.text })
    }

    @Test
    fun `長い文は500字ずつ調べる`() {
        val result = List(501) { Token("あ", it.toLong()) }.punctuate("0".repeat(500) + "2")
        assertEquals(listOf(500, 1), asked.map { it.length })
        assertEquals("。", result.last().text)
        assertEquals(502, result.size)
    }

    @Test
    fun `文字がなければ何も調べない`() {
        assertEquals(emptyList(), tokens("。").punctuate(""))
        assertEquals(emptyList(), asked)
    }
}
