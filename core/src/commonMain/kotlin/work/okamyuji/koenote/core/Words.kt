package work.okamyuji.koenote.core

import okio.FileSystem
import okio.Path

/** 文字起こしで優先する人名や用語。1行に1つ書く */
class WordStore(private val fs: FileSystem, private val path: Path) {
    fun read(): List<String> = if (fs.exists(path)) wordsOf(fs.read(path) { readUtf8() }) else emptyList()

    fun write(text: String) = fs.writeSafely(path, wordsOf(text).joinToString("\n"))
}

private fun wordsOf(text: String): List<String> = text.lines().map { it.trim() }.filter { it.isNotEmpty() }.distinct()

/**
 * モデルに渡せる言葉だけを選ぶ。推論エンジンは、語彙にない文字が1つでもあると全部の言葉を捨て、
 * 英数字や記号は区切りや重みの指定として読む。
 */
fun usableWords(words: List<String>, vocabulary: Set<String>): List<String> =
    words.filter { word -> word.all { it.code > ASCII_END && it.toString() in vocabulary } }

private const val ASCII_END = 0x7F

/** 1行に「単語 番号」が並ぶファイルから単語を読む */
fun readVocabulary(fs: FileSystem, tokens: Path): Set<String> =
    fs.read(tokens) { readUtf8() }.lines().map { it.substringBeforeLast(' ') }.filter { it.isNotEmpty() }.toSet()
