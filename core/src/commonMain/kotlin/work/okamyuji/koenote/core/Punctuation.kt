package work.okamyuji.koenote.core

private const val MARKS = "、。？"
private const val REPLACED = "、。？！?!"
private const val MAX_CHARS = 500

/**
 * 句読点を付け直す。[marksOf]は、文字ごとに後ろへ付く記号を返す（0はなし、1から[MARKS]の順）。
 * [continues]は話の途中で切った区間を表し、その終わりには記号を付けない。
 */
internal fun List<Token>.punctuated(continues: Boolean, marksOf: (CharArray) -> ByteArray): List<Token> {
    val words = map { word -> word.copy(text = word.text.filterNot(REPLACED::contains)) }.filter { it.text.isNotEmpty() }
    val marks = words.joinToString("") { it.text }.chunked(MAX_CHARS).flatMap { marksOf(it.toCharArray()).asList() }
    val ends = words.runningFold(0) { end, word -> end + word.text.length }
    return words.zip(ends.zipWithNext()).flatMap { (word, span) ->
        val mark = marks.subList(span.first, span.second).lastOrNull { it > 0 }
        val open = continues && span.second == marks.size
        if (mark == null || open) listOf(word) else listOf(word, Token(MARKS[mark - 1].toString(), word.start))
    }
}
