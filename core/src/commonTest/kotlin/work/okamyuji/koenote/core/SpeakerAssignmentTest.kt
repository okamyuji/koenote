package work.okamyuji.koenote.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class SpeakerAssignmentTest {
    /** 話者0が2秒、話者1が2秒話した結果 */
    private val timeline = SpeakerTimeline().apply { append(ByteArray(200) { 1 } + ByteArray(200) { 2 }) }

    private fun transcript(vararg utterances: Utterance) =
        Transcript("r", 0, "m", utterances = utterances.toList())

    private fun utterance(id: Int, start: Long, end: Long, vararg tokens: Token) =
        Utterance(id, start, end, null, tokens.joinToString("") { it.text }, tokens.toList())

    private fun Transcript.assign(complete: Boolean = false) = assignSpeakers(timeline, complete)

    @Test
    fun `結果が発言の終わりまで届いたら付ける`() {
        val covered = transcript(utterance(1, 0, 64_000, Token("あ", 0))).assign()
        assertEquals(1, covered.utterances.single().speakerId)
        val waiting = transcript(utterance(1, 0, 64_001, Token("あ", 0)))
        assertEquals(waiting, waiting.assign())
        assertEquals(1, waiting.assign(complete = true).utterances.single().speakerId)
    }

    @Test
    fun `分けた発言の時刻が元の発言を覆う`() {
        val tokens = arrayOf(Token("あ", 0), Token("い", 18_000), Token("う", 31_000), Token("え", 50_000))
        val result = transcript(utterance(1, 0, 64_000, *tokens), utterance(2, 64_000, 72_000, Token("お", 65_000))).assign()
        assertEquals(listOf("あい", "うえ", "お"), result.utterances.map { it.text })
        assertEquals(listOf(0L to 31_000L, 31_000L to 64_000L, 64_000L to 72_000L), result.utterances.map { it.start to it.end })
        assertEquals(listOf(1, 3, 2), result.utterances.map { it.id })
        assertEquals(listOf(1, 2, null), result.utterances.map { it.speakerId })
        assertEquals(tokens.toList(), result.utterances.take(2).flatMap { it.tokens })
    }

    @Test
    fun `いくつ分けても発言の番号が重ならない`() {
        val tokens = arrayOf(Token("あ", 0), Token("い", 18_000), Token("う", 31_000), Token("え", 50_000))
        val result = transcript(
            utterance(1, 0, 64_000, *tokens),
            utterance(5, 0, 64_000, *tokens),
        ).assign()
        assertEquals(listOf(1, 6, 5, 7), result.utterances.map { it.id })
    }

    @Test
    fun `利用者が追加した人と話者分離の番号が混ざらない`() {
        val added = transcript(utterance(1, 0, 32_000, Token("あ", 0)), utterance(2, 32_000, 64_000, Token("い", 40_000)))
            .nameSpeaker(1, "話者1")
        val result = added.assign()
        assertEquals(listOf<Int?>(1, 2), result.utterances.map { it.speakerId })
        assertEquals(mapOf(1 to 2), result.slots)
        assertEquals(listOf("話者1", "話者2"), result.speakers.map { it.name })
    }

    @Test
    fun `誰も話していなければ発言者なしのまま残す`() {
        val silent = SpeakerTimeline().apply { append(ByteArray(400)) }
        val original = transcript(utterance(1, 0, 64_000, Token("あ", 0)))
        assertEquals(original, original.assignSpeakers(silent, complete = true))
    }

    @Test
    fun `付け終わった発言は変えない`() {
        val assigned = transcript(utterance(1, 0, 64_000, Token("あ", 0))).assign()
        assertSame(assigned, assigned.assign(complete = true))
    }

    private val opened = utterance(1, 0, 64_000, Token("あ", 0), Token("い", 18_000), Token("う", 31_000), Token("え", 50_000))
    private val next = utterance(2, 64_000, 72_000, Token("お", 65_000))

    @Test
    fun `編集中に分かれた発言へ保存しても本文が重ならない`() {
        val split = transcript(opened, next).assign()
        assertEquals(listOf("あい", "うえ", "お"), split.utterances.map { it.text })
        val saved = split.editText(opened, "あいうえ。")
        assertEquals(listOf("あいうえ。", "お"), saved.utterances.map { it.text })
        assertEquals(listOf(0L to 64_000L, 64_000L to 72_000L), saved.utterances.map { it.start to it.end })
        assertEquals(1, saved.utterances.first().speakerId)
        assertEquals(saved, saved.assign())
    }

    @Test
    fun `編集中に分かれた発言を直さずに保存しても分かれたまま残る`() {
        val split = transcript(opened, next).assign()
        assertSame(split, split.editText(opened, "あいうえ"))
    }

    @Test
    fun `編集中に分かれた発言は利用者が選んだ位置で分け直す`() {
        val split = transcript(opened, next).assign()
        val saved = split.splitUtterance(opened, "あいうえ", 1)
        assertEquals(listOf("あ", "いうえ", "お"), saved.utterances.map { it.text })
        assertEquals(listOf(0L, 18_000L, 64_000L), saved.utterances.map { it.start })
    }

    @Test
    fun `分ける位置が端なら本文だけを保存する`() {
        val split = transcript(opened, next).assign()
        assertSame(split, split.splitUtterance(opened, "あいうえ", 0))
        assertSame(split, split.splitUtterance(opened, "あいうえ", 4))
        assertEquals(listOf("か", "お"), split.splitUtterance(opened, "か", 1).utterances.map { it.text })
    }

    @Test
    fun `編集中に分かれていない発言はそのまま直す`() {
        val saved = transcript(opened, next).editText(opened, "か")
        assertEquals(listOf("か", "お"), saved.utterances.map { it.text })
        val missing = transcript(next)
        assertSame(missing, missing.editText(opened, "か"))
    }
}
