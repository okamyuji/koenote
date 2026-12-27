package work.okamyuji.koenote.core

import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath

/** 同梱したモデルの設定と、ファイルの場所 */
class ModelFiles(val config: ModelConfig, val diarization: DiarizationConfig, private val root: Path) {
    /** 種類によって使わないファイルは空文字になる */
    fun asr(key: String): String = config.files[key]?.let { "${root / "asr" / it}" }.orEmpty()

    val diarizationModel: String = "${root / "diarization" / diarization.file}"

    /** 登録した言葉のうち、このモデルに渡せるもの */
    fun usableWords(fs: FileSystem, words: List<String>): List<String> =
        if (config.type == "transducer") usableWords(words, readVocabulary(fs, asr("tokens").toPath())) else emptyList()

    /** 使わない設定なら空文字になる */
    val punctuationModel: String = punctuation(PUNCTUATION)

    val punctuationVocab: String = punctuation(PUNCTUATION_VOCAB)

    val vadModel: String = "${root / VAD}"

    private fun punctuation(path: String) = if (config.addPunctuation) "${root / path}" else ""
}

private const val VAD = "vad/silero_vad.onnx"
private const val PUNCTUATION = "punctuation/punctuation.onnx"
private const val PUNCTUATION_VOCAB = "punctuation/vocab.txt"

/** 設定に誤りがあれば、理由つきの[IllegalArgumentException]を投げる */
fun loadModelFiles(fs: FileSystem, root: Path): ModelFiles {
    listOf(VAD, PUNCTUATION, PUNCTUATION_VOCAB).forEach { require(fs.exists(root / it)) { "ファイルがありません: $it" } }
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
