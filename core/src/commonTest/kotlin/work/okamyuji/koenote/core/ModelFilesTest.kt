package work.okamyuji.koenote.core

import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ModelFilesTest {
    private val fs = FakeFileSystem()
    private val root = "/models".toPath()

    private fun put(path: String, text: String = "x") {
        fs.createDirectories((root / path).parent!!)
        fs.write(root / path) { writeUtf8(text) }
    }

    init {
        put("vad/silero_vad.onnx")
        put("punctuation/punctuation.onnx")
        put("punctuation/vocab.txt")
        put("diarization/d.onnx")
        put("diarization/diarization.json", """{"file":"d.onnx","chunkMs":27200,"threads":2}""")
        put("asr/m.onnx")
        put("asr/t.txt")
        put(
            "asr/model.json",
            """{"id":"s","type":"sense_voice","files":{"model":"m.onnx","tokens":"t.txt"},"featureDim":80,"threads":2,
            "chunk":{"maxSeconds":15,"silenceSeconds":0.4,"searchSeconds":6,"speechThreshold":0.4}}""",
        )
    }

    private fun reasonWithout(path: String): String {
        fs.delete(root / path)
        return assertFailsWith<IllegalArgumentException> { loadModelFiles(fs, root) }.message.orEmpty()
    }

    @Test
    fun `設定とファイルの場所を読む`() {
        val files = loadModelFiles(fs, root)
        assertEquals("s", files.config.id)
        assertEquals("/models/asr/m.onnx", files.asr("model"))
        assertEquals("", files.asr("encoder"))
        assertEquals("/models/diarization/d.onnx", files.diarizationModel)
        assertEquals(27_200, files.diarization.chunkMs)
        assertEquals("/models/vad/silero_vad.onnx", files.vadModel)
    }

    @Test
    fun `句読点を付ける設定のときだけ句読点のモデルを使う`() {
        assertEquals("" to "", loadModelFiles(fs, root).let { it.punctuationModel to it.punctuationVocab })
        val json = fs.read(root / "asr/model.json") { readUtf8() }
        put("asr/model.json", json.replace("\"threads\":2", "\"threads\":2,\"addPunctuation\":true"))
        val files = loadModelFiles(fs, root)
        assertEquals("/models/punctuation/punctuation.onnx", files.punctuationModel)
        assertEquals("/models/punctuation/vocab.txt", files.punctuationVocab)
    }

    @Test
    fun `句読点のファイルが足りなければ名前を伝える`() =
        assertContains(reasonWithout("punctuation/vocab.txt"), "punctuation/vocab.txt")

    @Test
    fun `文字起こしのファイルが足りなければ名前を伝える`() = assertContains(reasonWithout("asr/m.onnx"), "m.onnx")

    @Test
    fun `話者分離のファイルが足りなければ名前を伝える`() = assertContains(reasonWithout("diarization/d.onnx"), "d.onnx")

    @Test
    fun `発話判定のファイルが足りなければ名前を伝える`() =
        assertContains(reasonWithout("vad/silero_vad.onnx"), "silero_vad.onnx")

    @Test
    fun `設定がなければ名前を伝える`() = assertContains(reasonWithout("asr/model.json"), "model.json")
}
