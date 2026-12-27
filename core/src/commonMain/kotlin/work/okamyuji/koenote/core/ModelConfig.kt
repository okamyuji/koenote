package work.okamyuji.koenote.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class ChunkConfig(
    val maxSeconds: Double,
    val silenceSeconds: Double,
    val searchSeconds: Double,
    val speechThreshold: Double,
)

@Serializable
data class ModelConfig(
    val id: String,
    val type: String,
    val files: Map<String, String>,
    val featureDim: Int,
    val threads: Int,
    val chunk: ChunkConfig,
    /** 句読点をあまり出さないモデルで使う */
    val addPunctuation: Boolean = false,
    /** 登録した言葉を優先する強さ。`transducer`だけで使う */
    val wordScore: Double = 3.0,
)

@Serializable
data class DiarizationConfig(val file: String, val chunkMs: Int, val threads: Int)

private val FILE_KEYS = mapOf(
    "transducer" to listOf("encoder", "decoder", "joiner", "tokens"),
    "nemo_transducer" to listOf("encoder", "decoder", "joiner", "tokens"),
    "sense_voice" to listOf("model", "tokens"),
)

/** 話者分離のモデルが受け付ける刻みの長さ */
private val DIARIZATION_CHUNKS = setOf(240, 480, 720, 27_200)

fun parseModelConfig(json: String, exists: (String) -> Boolean): Result<ModelConfig> = parse("model.json", json) {
    val config = Json.decodeFromString<ModelConfig>(json)
    require(config.id.isNotBlank()) { "idが空です" }
    val keys = requireNotNull(FILE_KEYS[config.type]) { "typeの「${config.type}」には対応していません" }
    keys.forEach { key ->
        checkFile(requireNotNull(config.files[key]) { "filesに「$key」がありません" }, exists)
    }
    checkRange("featureDim", config.featureDim, 1..512)
    checkRange("threads", config.threads, THREADS)
    checkRange("maxSeconds", config.chunk.maxSeconds, 1.0..60.0)
    checkRange("silenceSeconds", config.chunk.silenceSeconds, 0.1..5.0)
    checkRange("searchSeconds", config.chunk.searchSeconds, 0.5..config.chunk.maxSeconds)
    checkRange("wordScore", config.wordScore, 0.5..10.0)
    checkRange("speechThreshold", config.chunk.speechThreshold, 0.05..0.95)
    config
}

fun parseDiarizationConfig(json: String, exists: (String) -> Boolean): Result<DiarizationConfig> =
    parse("diarization.json", json) {
        val config = Json.decodeFromString<DiarizationConfig>(json)
        checkFile(config.file, exists)
        require(config.chunkMs in DIARIZATION_CHUNKS) { "chunkMsは${DIARIZATION_CHUNKS}のどれかにします: ${config.chunkMs}" }
        checkRange("threads", config.threads, THREADS)
        config
    }

private val THREADS = 1..8

/** 失敗の理由を、利用者に見せられる1文にまとめる */
private fun <T> parse(name: String, json: String, read: (String) -> T): Result<T> =
    runCatching { read(json) }.recoverCatching { throw IllegalArgumentException("${name}の誤り: ${it.message}", it) }

private fun <T : Comparable<T>> checkRange(name: String, value: T, range: ClosedRange<T>) =
    require(value in range) { "${name}は${range.start}〜${range.endInclusive}にします: $value" }

private fun checkFile(name: String, exists: (String) -> Boolean) {
    require(name.isNotEmpty() && name != ".." && name.none { it == '/' || it == '\\' }) { "ファイル名が正しくありません: $name" }
    require(exists(name)) { "ファイルがありません: $name" }
}
