package work.okamyuji.koenote.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class TranscriptEditTest {
    private val transcript = Transcript(
        id = "r",
        createdAt = 0,
        modelId = "m",
        speakers = listOf(Speaker(1, "話者1"), Speaker(2, "話者2")),
        utterances = listOf(
            Utterance(1, 0, 1000, 1, "おはよう", listOf(Token("おは", 100), Token("よう", 600))),
            Utterance(2, 1000, 2000, 2, "こんにちは"),
            Utterance(3, 2000, 3000, 1, "またね"),
        ),
        slots = mapOf(0 to 1, 1 to 2),
    )

    private fun Transcript.texts() = utterances.map { it.text }

    private fun Transcript.speakerIds() = utterances.map { it.speakerId }

    @Test
    fun `発言者の名前を変える`() {
        val renamed = transcript.renameSpeaker(1, " お母さん ")
        assertEquals(listOf(Speaker(1, "お母さん"), Speaker(2, "話者2")), renamed.speakers)
    }

    @Test
    fun `いる人の名前に変えたらその人にまとめる`() {
        assertEquals(transcript.mergeSpeakers(from = 1, into = 2), transcript.renameSpeaker(1, "話者2 "))
        assertEquals(transcript, transcript.renameSpeaker(1, "話者1"))
    }

    @Test
    fun `1つの発言だけに好きな名前を付ける`() {
        val named = transcript.nameSpeaker(3, " 母 ")
        assertEquals(listOf<Int?>(1, 2, 3), named.speakerIds())
        assertEquals("母", named.speakers.last().name)
        assertEquals(transcript.assignSpeaker(3, 2), transcript.nameSpeaker(3, "話者2"))
        assertSame(transcript, transcript.nameSpeaker(3, " "))
        assertSame(transcript, transcript.nameSpeaker(9, "母"))
    }

    @Test
    fun `本文を空にした発言はなくなる`() {
        val ids = transcript.utterances.map { it.id }
        assertEquals(ids - 2, transcript.editText(2, " \n").utterances.map { it.id })
        assertSame(transcript, transcript.editText(9, ""))
    }

    @Test
    fun `前の発言につなぐと前の話者の1つの発言になる`() {
        val (first, second) = transcript.utterances
        val joined = transcript.joinPrevious(second.id)
        assertEquals(transcript.utterances.drop(2), joined.utterances.drop(1))
        val whole = joined.utterances.first()
        assertEquals(first.text + second.text, whole.text)
        assertEquals(listOf(first.id, first.speakerId), listOf(whole.id, whole.speakerId))
        assertEquals(first.start to second.end, whole.start to whole.end)
        assertEquals(true, whole.textEdited)
        assertEquals(emptyList(), whole.tokens)
        val tokens = listOf(Token("こんにちは", 1100))
        val timed = transcript.copy(utterances = listOf(first, second.copy(tokens = tokens)))
        assertEquals(first.tokens + tokens, timed.joinPrevious(second.id).utterances.single().tokens)
        assertSame(transcript, transcript.joinPrevious(first.id))
        assertSame(transcript, transcript.joinPrevious(9))
    }

    @Test
    fun `再生位置にある発言が分かる`() {
        val said = transcript.copy(utterances = transcript.utterances.map { it.copy(start = it.start * 16 + 5) })
        assertEquals(listOf(-1, 0, 0, 1, 2, 2), listOf(-1L, 0L, 999L, 1000L, 2000L, 99_000L).map(said::utteranceAt))
        val exact = transcript.copy(utterances = transcript.utterances.map { it.copy(start = it.start * 16) })
        assertEquals(listOf(0, 1), listOf(999L, 1000L).map(exact::utteranceAt))
    }

    @Test
    fun `空白だけの名前にはしない`() {
        assertSame(transcript, transcript.renameSpeaker(1, " 　\n"))
    }

    @Test
    fun `1つの発言だけを別の発言者に付け替える`() {
        val edited = transcript.assignSpeaker(3, 2)
        assertEquals(listOf<Int?>(1, 2, 2), edited.speakerIds())
        assertEquals(listOf(false, false, true), edited.utterances.map { it.speakerEdited })
    }

    @Test
    fun `いない発言者には付け替えない`() {
        assertSame(transcript, transcript.assignSpeaker(3, 9))
    }

    @Test
    fun `統合すると全部の発言が移り元の発言者が消える`() {
        val merged = transcript.mergeSpeakers(from = 1, into = 2)
        assertEquals(listOf(Speaker(2, "話者2")), merged.speakers)
        assertEquals(listOf<Int?>(2, 2, 2), merged.speakerIds())
        assertEquals(transcript.texts(), merged.texts())
        assertEquals(listOf(true, false, true), merged.utterances.map { it.speakerEdited })
        assertEquals(mapOf(0 to 2, 1 to 2), merged.slots)
    }

    @Test
    fun `同じ人やいない人とは統合しない`() {
        assertSame(transcript, transcript.mergeSpeakers(1, 1))
        assertSame(transcript, transcript.mergeSpeakers(1, 9))
        assertSame(transcript, transcript.mergeSpeakers(9, 1))
    }

    @Test
    fun `単語の時刻を使って発言を2つに分ける`() {
        val split = transcript.splitUtterance(1, 2)
        assertEquals(listOf("おは", "よう", "こんにちは", "またね"), split.texts())
        val (first, second) = split.utterances
        assertEquals(0L to 600L, first.start to first.end)
        assertEquals(600L to 1000L, second.start to second.end)
        assertEquals(listOf(Token("おは", 100)), first.tokens)
        assertEquals(listOf(Token("よう", 600)), second.tokens)
        assertEquals(4, second.id)
        assertEquals(1, second.speakerId)
        assertEquals(listOf(true, true), listOf(first.textEdited, second.textEdited))
    }

    @Test
    fun `単語の途中で分けると文字数の比で時刻を決める`() {
        val split = transcript.splitUtterance(1, 1)
        assertEquals(listOf("お", "はよう"), split.texts().take(2))
        assertEquals(250, split.utterances[1].start)
        assertEquals(1400, transcript.splitUtterance(2, 2).utterances[2].start)
        assertEquals(emptyList(), split.utterances[0].tokens)
        assertEquals(emptyList(), split.utterances[1].tokens)
    }

    @Test
    fun `端では分けない`() {
        assertSame(transcript, transcript.splitUtterance(1, 0))
        assertSame(transcript, transcript.splitUtterance(1, 4))
        assertSame(transcript, transcript.splitUtterance(1, -1))
        assertSame(transcript, transcript.splitUtterance(9, 1))
    }

    @Test
    fun `本文を直すと直した印が付き単語の時刻は捨てる`() {
        val edited = transcript.editText(1, "おはようございます")
        assertEquals("おはようございます", edited.utterances[0].text)
        assertEquals(true, edited.utterances[0].textEdited)
        assertEquals(emptyList(), edited.utterances[0].tokens)
        assertEquals(transcript.utterances.drop(1), edited.utterances.drop(1))
    }

    @Test
    fun `同じ本文なら何も変えない`() {
        assertSame(transcript, transcript.editText(1, "おはよう"))
        assertSame(transcript, transcript.editText(9, "おはよう"))
    }
}
