package work.okamyuji.koenote.core

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

class ModelConfigTest {
    private fun json(
        type: String = "transducer",
        files: String = """"encoder":"e.onnx","decoder":"d.onnx","joiner":"j.onnx","tokens":"t.txt"""",
        featureDim: Int = 80,
        threads: Int = 2,
        max: Double = 15.0,
        silence: Double = 0.4,
        search: Double = 6.0,
        threshold: Double = 0.4,
        id: String = "kanaria",
    ) = """{"id":"$id","type":"$type","files":{$files},"featureDim":$featureDim,"threads":$threads,
        "chunk":{"maxSeconds":$max,"silenceSeconds":$silence,"searchSeconds":$search,"speechThreshold":$threshold}}"""

    private fun reason(json: String, exists: (String) -> Boolean = { true }) =
        parseModelConfig(json, exists).exceptionOrNull()?.message.orEmpty()

    @Test
    fun `正しい設定を読む`() {
        val config = parseModelConfig(json()) { true }.getOrThrow()
        assertEquals("kanaria", config.id)
        assertEquals("e.onnx", config.files["encoder"])
        assertEquals(ChunkConfig(15.0, 0.4, 6.0, 0.4), config.chunk)
    }

    @Test
    fun `種類ごとに必要なファイルが違う`() {
        val sense = json(type = "sense_voice", files = """"model":"m.onnx","tokens":"t.txt"""")
        assertEquals("m.onnx", parseModelConfig(sense) { true }.getOrThrow().files["model"])
        assertContains(reason(json(type = "sense_voice")), "model")
        assertContains(reason(json(type = "nemo_transducer", files = """"tokens":"t.txt"""")), "encoder")
    }

    @Test
    fun `知らない種類を理由つきで断る`() {
        assertContains(reason(json(type = "whisper")), "whisper")
    }

    @Test
    fun `ないファイルの名前を理由に含める`() {
        assertContains(reason(json()) { it != "j.onnx" }, "j.onnx")
    }

    @Test
    fun `フォルダーの外を指すファイル名を断る`() {
        for (name in listOf("../e.onnx", "/etc/passwd", "a/e.onnx", "..", "a\\\\b", "")) {
            val files = """"encoder":"$name","decoder":"d","joiner":"j","tokens":"t""""
            assertContains(reason(json(files = files)), "ファイル名", message = name)
        }
    }

    @Test
    fun `範囲の端までの値を受け付ける`() {
        val lowest = json(featureDim = 1, threads = 1, max = 1.0, silence = 0.1, search = 0.5, threshold = 0.05)
        val highest = json(featureDim = 512, threads = 8, max = 60.0, silence = 5.0, search = 60.0, threshold = 0.95)
        assertEquals("", reason(lowest))
        assertEquals("", reason(highest))
    }

    @Test
    fun `範囲の外の値を項目名つきで断る`() {
        assertContains(reason(json(featureDim = 0)), "featureDim")
        assertContains(reason(json(threads = 0)), "threads")
        assertContains(reason(json(threads = 9)), "threads")
        assertContains(reason(json(max = 0.9)), "maxSeconds")
        assertContains(reason(json(max = 60.1)), "maxSeconds")
        assertContains(reason(json(silence = 0.0)), "silenceSeconds")
        assertContains(reason(json(search = 0.4)), "searchSeconds")
        assertContains(reason(json(search = 15.1)), "searchSeconds")
        assertContains(reason(json(threshold = 0.0)), "speechThreshold")
        assertContains(reason(json(threshold = 1.0)), "speechThreshold")
        assertContains(reason(json(id = " ")), "id")
        listOf(0.4, 10.1).forEach { score ->
            assertContains(reason(json().replace("\"threads\"", "\"wordScore\":$score,\"threads\"")), "wordScore")
        }
    }

    @Test
    fun `壊れたJSONと知らない項目を断る`() {
        assertContains(reason("{"), "model.json")
        assertContains(reason(json().replace("\"threads\"", "\"thread\"")), "model.json")
    }

    @Test
    fun `話者分離の設定を読み誤りを断る`() {
        fun parse(file: String, chunk: Int, threads: Int, exists: Boolean = true) =
            parseDiarizationConfig("""{"file":"$file","chunkMs":$chunk,"threads":$threads}""") { exists }
        assertEquals(DiarizationConfig("d.onnx", 27_200, 2), parse("d.onnx", 27_200, 2).getOrThrow())
        assertContains(parse("d.onnx", 1000, 2).exceptionOrNull()?.message.orEmpty(), "chunkMs")
        assertContains(parse("d.onnx", 27_200, 9).exceptionOrNull()?.message.orEmpty(), "threads")
        assertContains(parse("../d", 27_200, 2).exceptionOrNull()?.message.orEmpty(), "ファイル名")
        assertContains(parse("d.onnx", 27_200, 2, exists = false).exceptionOrNull()?.message.orEmpty(), "d.onnx")
    }
}
