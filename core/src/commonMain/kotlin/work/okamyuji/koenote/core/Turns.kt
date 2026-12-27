package work.okamyuji.koenote.core

import kotlin.math.abs

private const val FRAME_SAMPLES = 160
private const val MAX_SPEAKERS = 8
private const val LOOK_BEHIND_SAMPLES = 3200
private const val LOOK_AHEAD_SAMPLES = 6400
private const val MIN_TURN_SAMPLES = SAMPLE_RATE * 6L / 10
private const val MIN_PART_SAMPLES = SAMPLE_RATE * 3L / 2
private const val LAST_WORD_SAMPLES = SAMPLE_RATE * 6L / 10
private const val SENTENCE_ENDS = "。？！?!"
private const val SNAP_SAMPLES = SAMPLE_RATE * 8L / 10
private const val CLOSING_MARKS = "。、！？!?…」』）)"

/** 10ミリ秒ごとに、誰が話しているかをビットで持つ */
class SpeakerTimeline {
    private val frames = mutableListOf<Byte>()

    val coveredSamples: Long get() = frames.size.toLong() * FRAME_SAMPLES

    fun append(masks: ByteArray) {
        frames += masks.asList()
    }

    /** [sample]の前後で最も長く話している人 */
    fun speakerAt(sample: Long): Int? = speakerIn(sample - LOOK_BEHIND_SAMPLES, sample + LOOK_AHEAD_SAMPLES)

    /** 区間の中で最も長く話している人 */
    fun speakerIn(start: Long, end: Long): Int? {
        val range = maxOf(0, start / FRAME_SAMPLES).toInt() until minOf(frames.size, (end / FRAME_SAMPLES).toInt())
        val counts = IntArray(MAX_SPEAKERS) { speaker -> range.count { frames[it].toInt() shr speaker and 1 == 1 } }
        val best = counts.indices.maxBy { counts[it] }
        return best.takeIf { counts[it] > 0 }
    }
}

data class Turn(val speaker: Int?, val tokens: List<Token>)

/**
 * 単語の並びを、話者が変わる所で分ける。話者は文ごとに決める。
 * 文の途中の交代は、どの人も[MIN_PART_SAMPLES]以上続けて話しているときだけ認める。
 */
fun buildTurns(tokens: List<Token>, timeline: SpeakerTimeline): List<Turn> {
    val first = tokens.firstNotNullOfOrNull { timeline.speakerAt(it.start) }
    return tokens.sentences().fold(mutableListOf()) { result, sentence ->
        val fallback = if (result.isEmpty()) first else result.last().speaker
        sentence.bySpeaker(timeline, fallback).forEach { turn ->
            if (result.lastOrNull()?.speaker == turn.speaker && result.isNotEmpty()) turn.tokens.forEach(result::append) else result += turn
        }
        result
    }
}

private fun List<Token>.sentences(): List<List<Token>> = fold(mutableListOf<MutableList<Token>>()) { result, token ->
    val ended = result.lastOrNull()?.last()?.text?.last()?.let(SENTENCE_ENDS::contains) ?: true
    if (ended && (result.isEmpty() || !token.isClosingMark())) result += mutableListOf(token) else result.last() += token
    result
}

private fun List<Token>.bySpeaker(timeline: SpeakerTimeline, fallback: Int?): List<Turn> {
    val end = last().start + LAST_WORD_SAMPLES
    val parts = splitAtSpeakers(timeline, fallback)
    val starts = parts.map { it.tokens.first().start } + end
    if (starts.zipWithNext().all { (from, to) -> to - from >= MIN_PART_SAMPLES }) return parts
    return listOf(Turn(timeline.speakerIn(first().start, end) ?: fallback, this))
}

private fun List<Token>.splitAtSpeakers(timeline: SpeakerTimeline, fallback: Int?): List<Turn> {
    val speakers = map { timeline.speakerAt(it.start) }
    val runs = mutableListOf<Turn>()
    forEachIndexed { index, token ->
        val last = runs.lastOrNull()
        val current = speakers[index] ?: last?.speaker ?: fallback
        if (last != null && last.speaker == current) runs.append(token) else runs += Turn(current, listOf(token))
    }
    return absorbShortTurns(runs).let(::settleBoundaries)
}

private fun absorbShortTurns(runs: List<Turn>): List<Turn> = runs.fold(mutableListOf()) { result, run ->
    val previous = result.lastOrNull()
    val short = run.tokens.last().start - run.tokens.first().start < MIN_TURN_SAMPLES
    if (previous != null && (short || previous.speaker == run.speaker)) run.tokens.forEach(result::append) else result += run
    result
}

/** 話者分離の境目は1〜2文字ずれるので、近くの句読点か間のある所へ寄せる */
private fun settleBoundaries(turns: List<Turn>): List<Turn> = turns.fold(mutableListOf()) { result, turn ->
    val previous = result.lastOrNull()
    val tokens = previous?.tokens.orEmpty() + turn.tokens
    val cut = if (previous == null) 0 else boundaryNear(previous.tokens.size, tokens)
    if (previous != null) result[result.lastIndex] = previous.copy(tokens = tokens.take(cut ?: tokens.size))
    if (cut != null) result += turn.copy(tokens = tokens.drop(cut))
    result
}

/** 句読点から始まる位置は選ばない。記号しか残っていなければnull */
private fun boundaryNear(index: Int, tokens: List<Token>): Int? {
    val starts = tokens.indices.filter { it > 0 && !tokens[it].isClosingMark() }
    val origin = tokens[starts.firstOrNull { it >= index } ?: return null].start
    return starts.filter { abs(tokens[it].start - origin) <= SNAP_SAMPLES }.maxBy { preference(it, origin, tokens) }
}

private fun preference(at: Int, origin: Long, tokens: List<Token>): Long {
    val pause = tokens[at].start - tokens[at - 1].start
    val afterMark = if (tokens[at - 1].isClosingMark()) SAMPLE_RATE else 0
    return pause + afterMark - abs(tokens[at].start - origin) * 15 / 100
}

private fun Token.isClosingMark() = text.all(CLOSING_MARKS::contains)

private fun MutableList<Turn>.append(token: Token) {
    this[lastIndex] = last().copy(tokens = last().tokens + token)
}

/** 1バイトずつの記号（`<0xE5>`など）を文字に戻し、語の区切りの記号を取り除く */
fun decodeTokens(tokens: List<Token>): List<Token> {
    val result = mutableListOf<Token>()
    var index = 0
    while (index < tokens.size) {
        val bytes = tokens.drop(index).map { it.byteOrNull() }.takeWhile { it != null }.filterNotNull()
        val text = if (bytes.isEmpty()) tokens[index].text.replace("▁", "") else bytes.toByteArray().decodeToString()
        if (text.isNotEmpty()) result += Token(text, tokens[index].start)
        index += maxOf(1, bytes.size)
    }
    return result
}

private fun Token.byteOrNull(): Byte? =
    BYTE_TOKEN.matchEntire(text)?.groupValues?.get(1)?.toInt(16)?.toByte()

private val BYTE_TOKEN = Regex("<0x([0-9A-Fa-f]{2})>")
