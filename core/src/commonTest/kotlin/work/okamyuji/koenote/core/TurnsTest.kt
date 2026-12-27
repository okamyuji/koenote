package work.okamyuji.koenote.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TurnsTest {
    /** 話者の番号と秒数の並びから時間軸を作る。nullは誰も話していない */
    private fun timeline(vararg spans: Pair<Int?, Double>) = SpeakerTimeline().apply {
        val masks = spans.flatMap { (speaker, seconds) ->
            List((seconds * 100).toInt()) { if (speaker == null) 0 else (1 shl speaker).toByte() }
        }
        append(masks.toByteArray())
    }

    private fun token(text: String, seconds: Double) = Token(text, (seconds * SAMPLE_RATE).toLong())

    private fun List<Turn>.summary() = map { turn -> turn.speaker to turn.tokens.joinToString("") { it.text } }

    @Test
    fun `話者が変わる所で分ける`() {
        val tokens = listOf(token("お", 0.2), token("はよう", 1.0), token("やあ", 3.2), token("元気", 4.3))
        assertEquals(listOf(0 to "おはよう", 1 to "やあ元気"), buildTurns(tokens, timeline(0 to 3.0, 1 to 3.0)).summary())
    }

    @Test
    fun `短い入れ替わりは前の話者に含める`() {
        val tokens = listOf(token("あ", 0.2), token("い", 2.2), token("う", 2.7), token("え", 4.0), token("お", 5.0))
        val turns = buildTurns(tokens, timeline(0 to 2.0, 1 to 1.0, 0 to 3.0))
        assertEquals(listOf(0 to "あいうえお"), turns.summary())
    }

    @Test
    fun `0点6秒続いた返事は別の話者として分ける`() {
        val tokens = listOf(token("あ", 0.2), token("い", 2.2), token("う", 2.8), token("え", 5.0), token("お", 6.0))
        val turns = buildTurns(tokens, timeline(0 to 2.0, 1 to 2.0, 0 to 4.0))
        assertEquals(listOf(0 to "あ", 1 to "いう", 0 to "えお"), turns.summary())
    }

    @Test
    fun `次の人の先頭の文字が前の人に付いていたら間のある所へ戻す`() {
        val tokens = listOf(
            token("あお", 0.3), token("い", 1.2), token("つ", 2.0), token("き", 2.2), token("は", 2.4), token("でる", 3.4),
        )
        assertEquals(listOf(0 to "あおい", 1 to "つきはでる"), buildTurns(tokens, timeline(0 to 2.1, 1 to 3.0)).summary())
    }

    @Test
    fun `前の人の末尾の文字が次の人に付いていたら間のある所へ進める`() {
        val tokens = listOf(
            token("あ", 0.2), token("の", 0.5), token("ね", 0.8), token("さ", 1.1), token("く", 1.4), token("ら", 1.6), token("ふ", 2.2), token("ゆ", 2.4), token("だ", 3.4),
        )
        assertEquals(listOf(0 to "あのねさくら", 1 to "ふゆだ"), buildTurns(tokens, timeline(0 to 1.4, 1 to 3.0)).summary())
    }

    @Test
    fun `句読点があれば間の長さより優先する`() {
        val tokens = listOf(
            token("はい", 0.0), token("、", 1.6), token("そ", 1.7), token("う", 2.2), token("です", 3.4),
        )
        assertEquals(listOf(0 to "はい、", 1 to "そうです"), buildTurns(tokens, timeline(0 to 1.9, 1 to 3.0)).summary())
    }

    @Test
    fun `次に句読点が来る単語は優先しない`() {
        val tokens = listOf(
            token("あ", 0.0), token("ん", 1.0), token("い", 1.6), token("う", 2.0), token("、", 2.2), token("え", 3.0),
        )
        assertEquals(listOf(0 to "あん", 1 to "いう、え"), buildTurns(tokens, timeline(0 to 1.9, 1 to 3.0)).summary())
    }

    @Test
    fun `間の長さがほぼ同じなら元の境目に近い方を選ぶ`() {
        val tokens = listOf(
            token("ね", 0.0), token("と", 0.7), token("あ", 1.0), token("い", 1.32), token("う", 1.62), token("え", 1.92), token("お", 2.2), token("か", 3.2),
        )
        assertEquals(listOf(0 to "ねとあい", 1 to "うえおか"), buildTurns(tokens, timeline(0 to 1.6, 1 to 3.0)).summary())
    }

    @Test
    fun `話者は文ごとに長く話した人にする`() {
        val tokens = listOf(
            token("そう", 0.2), token("です", 0.8), token("。", 0.8), token("いい", 2.2), token("ね", 2.6), token("？", 2.6), token("はい", 4.0),
        )
        val turns = buildTurns(tokens, timeline(0 to 0.7, 1 to 1.3, 0 to 1.8, 1 to 2.0))
        assertEquals(listOf(1 to "そうです。", 0 to "いいね？", 1 to "はい"), turns.summary())
    }

    @Test
    fun `同じ人の文が続いたら1つの発言にする`() {
        val tokens = listOf(token("はい", 0.2), token("。", 0.2), token("では", 1.0), token("。", 1.0), token("」", 1.0), token("次", 2.0))
        assertEquals(listOf(0 to "はい。では。」次"), buildTurns(tokens, timeline(0 to 4.0)).summary())
    }

    @Test
    fun `文の途中の交代は両側が1点5秒以上のときだけ認める`() {
        fun turns(change: Double, last: Double) = buildTurns(
            listOf(token("あ", 0.0), token("い", change), token("う", last)), timeline(0 to change, 1 to 5.0),
        ).summary()
        assertEquals(listOf(0 to "あ", 1 to "いう"), turns(1.5, 2.4))
        assertEquals(listOf(1 to "あいう"), turns(1.4, 2.4))
        assertEquals(listOf(0 to "あいう"), turns(1.5, 2.3))
    }

    @Test
    fun `先頭の文に話者がいなければ次に話した人に付ける`() {
        val tokens = listOf(token("あ", 0.2), token("。", 0.2), token("い", 3.0))
        assertEquals(listOf(1 to "あ。い"), buildTurns(tokens, timeline(null to 2.5, 1 to 2.0)).summary())
    }

    @Test
    fun `話者のいない文は前の文の人に付ける`() {
        val tokens = listOf(token("あ", 0.2), token("。", 0.2), token("い", 3.0), token("。", 3.0), token("う", 5.0))
        assertEquals(listOf(0 to "あ。い。", 1 to "う"), buildTurns(tokens, timeline(0 to 1.0, null to 3.8, 1 to 2.0)).summary())
    }

    @Test
    fun `先頭の近くで交代しても先頭の単語を残す`() {
        val tokens = listOf(token("あ", 0.0), token("い", 0.65), token("う", 0.75), token("え", 3.0))
        assertEquals(listOf(1 to "あいうえ"), buildTurns(tokens, timeline(0 to 0.7, 1 to 4.0)).summary())
    }

    @Test
    fun `離れた間には寄せない`() {
        val tokens = listOf(
            token("あ", 0.0), token("い", 1.5), token("う", 1.7), token("え", 2.35), token("お", 2.55), token("か", 3.6),
        )
        assertEquals(listOf(0 to "あいう", 1 to "えおか"), buildTurns(tokens, timeline(0 to 2.3, 1 to 3.0)).summary())
    }

    @Test
    fun `文頭の句読点は前の発言に付ける`() {
        val tokens = listOf(token("はい", 0.5), token("。", 3.2), token("、", 3.3), token("いいえ", 3.5), token("です", 4.5))
        assertEquals(listOf(0 to "はい。、", 1 to "いいえです"), buildTurns(tokens, timeline(0 to 3.0, 1 to 3.0)).summary())
    }

    @Test
    fun `話者のいない単語は前の話者に含める`() {
        val tokens = listOf(token("あ", 0.2), token("い", 2.5), token("う", 4.0))
        assertEquals(listOf(0 to "あいう"), buildTurns(tokens, timeline(0 to 1.0, null to 4.0)).summary())
    }

    @Test
    fun `先頭に話者がいなければ次の話者に含める`() {
        val tokens = listOf(token("あ", 0.2), token("い", 2.5), token("う", 3.5))
        assertEquals(listOf(1 to "あいう"), buildTurns(tokens, timeline(null to 2.0, 1 to 2.0)).summary())
    }

    @Test
    fun `誰も見つからなければ話者なしの1つの発言にする`() {
        val tokens = listOf(token("あ", 0.2), token("い", 1.0))
        assertEquals(listOf(null to "あい"), buildTurns(tokens, timeline(null to 2.0)).summary())
        assertEquals(emptyList(), buildTurns(emptyList(), timeline(0 to 1.0)))
    }

    @Test
    fun `声が重なる所では長く話している人を選ぶ`() {
        val overlap = SpeakerTimeline()
        overlap.append(ByteArray(20) { 1 } + ByteArray(30) { 3 } + ByteArray(50) { 2 })
        assertEquals(1, overlap.speakerAt(4800))
        assertEquals(0, overlap.speakerAt(0))
    }

    @Test
    fun `話し終えた直後の単語も直前の人に付ける`() {
        val timeline = timeline(0 to 1.0, null to 2.0)
        assertEquals(0, timeline.speakerAt(SAMPLE_RATE + 1600L))
        assertNull(timeline.speakerAt(SAMPLE_RATE + 3200L))
    }

    @Test
    fun `結果が届いた長さと最後の話者を返す`() {
        val timeline = timeline(0 to 1.0)
        assertEquals(16_000, timeline.coveredSamples)
        timeline.append(ByteArray(100) { 0x80.toByte() })
        assertEquals(32_000, timeline.coveredSamples)
        assertEquals(7, timeline.speakerAt(24_000))
        assertNull(timeline.speakerAt(64_000))
    }

    @Test
    fun `大量の結果を順に足しても位置がずれない`() {
        val timeline = SpeakerTimeline()
        repeat(300) { timeline.append(ByteArray(100) { _ -> (1 shl (it % 3)).toByte() }) }
        assertEquals(300 * 16_000L, timeline.coveredSamples)
        assertEquals(299 % 3, timeline.speakerAt(299 * 16_000L + 6400))
    }

    @Test
    fun `記号で表された文字を元に戻す`() {
        val tokens = listOf("▁もう", "<0xE5>", "<0xB7>", "<0xB7>", "の", "<0x41>").mapIndexed { i, s -> Token(s, i * 10L) }
        val expected = listOf(Token("もう", 0), Token("巷", 10), Token("の", 40), Token("A", 50))
        assertEquals(expected, decodeTokens(tokens))
    }

    @Test
    fun `空になった単語は捨てる`() {
        assertEquals(listOf(Token("あ", 5)), decodeTokens(listOf(Token("▁", 0), Token("あ", 5), Token("", 6))))
    }

    @Test
    fun `記号だけの区間は前の発言に含めて空の区間を残さない`() {
        val tokens = listOf(token("あ", 0.0), token("い", 1.0), token("…", 3.0), token("…", 4.2))
        assertEquals(listOf(0 to "あい……"), buildTurns(tokens, timeline(0 to 2.5, 1 to 2.5)).summary())
    }
}
