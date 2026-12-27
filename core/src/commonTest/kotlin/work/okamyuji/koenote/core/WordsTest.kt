package work.okamyuji.koenote.core

import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import kotlin.test.Test
import kotlin.test.assertEquals

class WordsTest {
    private val fs = FakeFileSystem().apply { emulateUnix() }
    private val store = WordStore(fs, "/r/words.txt".toPath())
    private val vocabulary = "川口花コーヒーズ・:/A1\u007F".map { it.toString() }.toSet()

    @Test
    fun `登録した言葉を1行に1つで保存する`() {
        assertEquals(emptyList(), store.read())
        store.write(" 川口花 \n\nコーヒーズ\r\n川口花\n　\n")
        assertEquals(listOf("川口花", "コーヒーズ"), store.read())
        store.write("")
        assertEquals(emptyList(), store.read())
    }

    @Test
    fun `モデルの知らない文字と英数字と記号を含む言葉は使えない`() {
        val words = listOf("川口", "川田", "コー・ヒーズ", "A", "川1", ":川", "川/口", "川 口", "川\u007F", "𠮟")
        assertEquals(listOf("川口", "コー・ヒーズ"), usableWords(words, vocabulary))
    }

    @Test
    fun `モデルのファイルから語彙を読む`() {
        fs.write("/r/tokens.txt".toPath(), mustCreate = true) { writeUtf8("<blk> 0\n▁ 1\n川 2\nです 3\n口 4\n") }
        assertEquals(setOf("<blk>", "▁", "川", "です", "口"), readVocabulary(fs, "/r/tokens.txt".toPath()))
    }

    init {
        fs.createDirectories("/r".toPath())
    }
}
