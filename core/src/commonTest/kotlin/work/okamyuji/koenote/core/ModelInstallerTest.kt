package work.okamyuji.koenote.core

import okio.Buffer
import okio.ByteString.Companion.encodeUtf8
import okio.IOException
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ModelInstallerTest {
    private val fs = FakeFileSystem()
    private val root = "/files/models".toPath()
    private val opened = mutableListOf<String>()
    private var bundle = mapOf("asr/a.onnx" to "モデル", "vad/v.onnx" to "判定")

    @AfterTest
    fun `開いたままのファイルがない`() = fs.checkNoOpenFiles()

    private fun manifest(files: Map<String, String> = bundle) =
        files.entries.joinToString("") { (path, text) -> "${text.encodeUtf8().sha256().hex()}  $path\n" }

    private fun install(manifest: String = manifest()) = installModels(fs, root, manifest) {
        opened += it
        Buffer().writeUtf8(bundle.getValue(it))
    }

    private fun installed(path: String) = fs.read(root / path) { readUtf8() }

    @Test
    fun `同梱したファイルを全部複製する`() {
        install()
        assertEquals("モデル", installed("asr/a.onnx"))
        assertEquals("判定", installed("vad/v.onnx"))
        assertEquals(listOf("a.onnx"), fs.list(root / "asr").map { it.name })
    }

    @Test
    fun `済んでいれば何も読まない`() {
        install()
        opened.clear()
        install()
        assertEquals(emptyList(), opened)
    }

    @Test
    fun `途中で終わっていたら残りだけを複製する`() {
        install()
        fs.delete(root / "manifest.txt")
        fs.write(root / "vad/v.onnx") { writeUtf8("途中") }
        opened.clear()
        install()
        assertEquals(listOf("vad/v.onnx"), opened)
        assertEquals("判定", installed("vad/v.onnx"))
    }

    @Test
    fun `モデルを差し替えると使わないファイルを消す`() {
        install()
        bundle = mapOf("asr/b.onnx" to "新しい", "vad/v.onnx" to "判定")
        install()
        assertEquals(listOf("b.onnx"), fs.list(root / "asr").map { it.name })
        assertEquals("新しい", installed("asr/b.onnx"))
    }

    @Test
    fun `中身が違えば完了にせず次に作り直す`() {
        val expected = manifest()
        bundle = bundle + ("vad/v.onnx" to "壊れた")
        assertContains(assertFailsWith<IOException> { install(expected) }.message.orEmpty(), "vad/v.onnx")
        assertEquals(false, fs.exists(root / "vad/v.onnx"))
        bundle = bundle + ("vad/v.onnx" to "判定")
        install(expected)
        assertEquals("判定", installed("vad/v.onnx"))
    }
}
