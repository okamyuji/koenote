package work.okamyuji.koenote.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okio.FileMetadata
import okio.FileSystem
import okio.IOException
import okio.Path

private val json = Json { ignoreUnknownKeys = true }

/** 録音ごとに1つのフォルダーを作り、音声と文字起こしを置く。フォルダー名は作った時刻（ミリ秒）で始まる */
class RecordingStore(private val fs: FileSystem, private val root: Path) {
    fun create(now: Long, modelId: String): Transcript {
        val id = generateSequence(1) { it + 1 }
            .map { if (it == 1) "$now" else "$now-$it" }
            .first { !fs.exists(root / it) }
        fs.createDirectories(root / id)
        return Transcript(id, createdAt = now, modelId = modelId).also(::save)
    }

    private class Listed(val file: FileMetadata?, val transcript: Transcript)

    private val listed = MutableStateFlow(emptyMap<String, Listed>())

    /**
     * 録音が増えてもメモリに収まるよう、単語を抜いて返す。編集には[load]を使う。
     * 一時的に読めない録音は、その回だけ一覧から外す
     */
    fun list(): List<Transcript> {
        val previous = listed.value
        val current = fs.listOrNull(root).orEmpty()
            .filter { createdAt(it.name) != null && fs.metadataOrNull(it)?.isDirectory == true }
            .mapNotNull { path -> listedOrNull(path.name, previous[path.name])?.let { path.name to it } }
            .toMap()
        listed.value = current
        return current.values.map { it.transcript }.sortedByDescending { it.createdAt }
    }

    /** 文字起こしが壊れているか、なければ、音声から作り直せるように未処理の録音として返す */
    fun load(id: String): Transcript = decode(id) ?: run {
        val samples = if (hasAudio(id)) openAudio(id).use(WavReader::samples) else 0
        Transcript(id, createdAt = createdAt(id) ?: 0, modelId = "", samples = samples)
    }

    fun save(transcript: Transcript) = fs.writeSafely(transcript(transcript.id), json.encodeToString(transcript))

    fun delete(id: String) = fs.deleteRecursively(root / id)

    fun hasAudio(id: String): Boolean = fs.exists(audio(id))

    fun createAudio(id: String): WavWriter = WavWriter(fs, audio(id))

    fun repairAudio(id: String) = repairWavHeader(fs, audio(id))

    fun openAudio(id: String): WavReader = WavReader(fs, audio(id))

    fun audio(id: String): Path = root / id / "audio.wav"

    private fun listedOrNull(id: String, previous: Listed?): Listed? = try {
        val file = fs.metadataOrNull(transcript(id))
        if (previous != null && file != null && previous.file.sameAs(file)) {
            previous
        } else {
            val loaded = load(id)
            Listed(file, loaded.copy(utterances = loaded.utterances.map { it.copy(tokens = emptyList()) }))
        }
    } catch (_: IOException) {
        null
    }

    private fun FileMetadata?.sameAs(other: FileMetadata) =
        this?.size == other.size && this?.lastModifiedAtMillis == other.lastModifiedAtMillis

    private fun decode(id: String): Transcript? {
        if (!fs.exists(transcript(id))) return null
        val text = fs.read(transcript(id)) { readUtf8() }
        return try {
            json.decodeFromString<Transcript>(text)
        } catch (_: SerializationException) {
            null
        }
    }

    private fun transcript(id: String) = root / id / "transcript.json"

    private fun createdAt(id: String) = id.substringBefore('-').toLongOrNull()
}

/** 別名で書いてから置き換えるので、途中で落ちても前の内容が残る */
internal fun FileSystem.writeSafely(target: Path, text: String) {
    val temporary = target.parent!! / "${target.name}.tmp"
    write(temporary) { writeUtf8(text) }
    atomicMove(temporary, target)
}
