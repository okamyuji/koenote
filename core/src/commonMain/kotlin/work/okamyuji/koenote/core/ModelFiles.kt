package work.okamyuji.koenote.core

import okio.FileSystem
import okio.Path

/** 同梱したモデルの設定と、ファイルの場所 */
class ModelFiles(val config: ModelConfig, val diarization: DiarizationConfig, private val root: Path) {
    /** 種類によって使わないファイルは空文字になる */
    fun asr(key: String): String = config.files[key]?.let { "${root / "asr" / it}" }.orEmpty()

    val diarizationModel: String = "${root / "diarization" / diarization.file}"

    val vadModel: String = "${root / VAD}"
}

private const val VAD = "vad/silero_vad.onnx"

/** 設定に誤りがあれば、理由つきの[IllegalArgumentException]を投げる */
fun loadModelFiles(fs: FileSystem, root: Path): ModelFiles {
    require(fs.exists(root / VAD)) { "ファイルがありません: $VAD" }
    val asr = root / "asr"
    val diarization = root / "diarization"
    return ModelFiles(
        config = parseModelConfig(fs.readText(asr / "model.json")) { fs.exists(asr / it) }.getOrThrow(),
        diarization = parseDiarizationConfig(fs.readText(diarization / "diarization.json")) {
            fs.exists(diarization / it)
        }.getOrThrow(),
        root = root,
    )
}

private fun FileSystem.readText(path: Path): String {
    require(exists(path)) { "ファイルがありません: ${path.name}" }
    return read(path) { readUtf8() }
}
