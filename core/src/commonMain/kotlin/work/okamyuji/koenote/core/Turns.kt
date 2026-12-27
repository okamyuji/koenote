package work.okamyuji.koenote.core

private const val FRAME_SAMPLES = 160
private const val MAX_SPEAKERS = 8
private const val LOOK_BEHIND_SAMPLES = 3200
private const val LOOK_AHEAD_SAMPLES = 6400
private const val MIN_TURN_SAMPLES = SAMPLE_RATE * 6L / 10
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

/** 単語の並びを、話者が変わる所で分ける */
fun buildTurns(tokens: List<Token>, timeline: SpeakerTimeline): List<Turn> {
    val speakers = tokens.map { timeline.speakerAt(it.start) }
    val first = speakers.firstOrNull { it != null }
    val runs = mutableListOf<Turn>()
    tokens.forEachIndexed { index, token ->
        val last = runs.lastOrNull()
        val current = speakers[index] ?: last?.speaker ?: first
        if (last != null && last.speaker == current) runs.append(token) else runs += Turn(current, listOf(token))
    }
    return absorbShortTurns(runs).let(::moveClosingMarks)
}

private fun absorbShortTurns(runs: List<Turn>): List<Turn> = runs.fold(mutableListOf()) { result, run ->
    val previous = result.lastOrNull()
    val short = run.tokens.last().start - run.tokens.first().start < MIN_TURN_SAMPLES
    if (previous != null && (short || previous.speaker == run.speaker)) run.tokens.forEach(result::append) else result += run
    result
}

private fun moveClosingMarks(turns: List<Turn>): List<Turn> = turns.fold(mutableListOf()) { result, turn ->
    val marks = if (result.isEmpty()) emptyList() else turn.tokens.takeWhile { it.text.all(CLOSING_MARKS::contains) }
    marks.forEach(result::append)
    if (marks.size < turn.tokens.size) result += turn.copy(tokens = turn.tokens.drop(marks.size))
    result
}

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
