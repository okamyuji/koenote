package work.okamyuji.koenote.core

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okio.FileSystem
import okio.IOException
import okio.Path

/** 録音ごとに1つのフォルダーを作り、音声と文字起こしを置く。フォルダー名は作った時刻（ミリ秒）で始まる */
class RecordingStore(private val fs: FileSystem, private val root: Path) {
    fun create(now: Long, modelId: String): Transcript {
        val id = generateSequence(1) { it + 1 }
            .map { if (it == 1) "$now" else "$now-$it" }
            .first { !fs.exists(root / it) }
        fs.createDirectories(root / id)
        return Transcript(id, createdAt = now, modelId = modelId).also(::save)
    }

    /** 一時的に読めない録音は、その回だけ一覧から外す */
    fun list(): List<Transcript> = fs.listOrNull(root).orEmpty()
        .filter { createdAt(it.name) != null && fs.metadata(it).isDirectory }
        .mapNotNull { loadOrNull(it.name) }
        .sortedByDescending { it.createdAt }

    /** 文字起こしが壊れているか、なければ、音声から作り直せるように未処理の録音として返す */
    fun load(id: String): Transcript = decode(id) ?: run {
        val samples = if (hasAudio(id)) openAudio(id).use(WavReader::samples) else 0
        Transcript(id, createdAt = createdAt(id) ?: 0, modelId = "", samples = samples)
    }

    /** 別名で書いてから置き換えるので、途中で落ちても前の内容が残る */
    fun save(transcript: Transcript) {
        val target = transcript(transcript.id)
        val temporary = root / transcript.id / "transcript.json.tmp"
        fs.write(temporary) { writeUtf8(Json.encodeToString(transcript)) }
        fs.atomicMove(temporary, target)
    }

    fun delete(id: String) = fs.deleteRecursively(root / id)

    fun hasAudio(id: String): Boolean = fs.exists(audio(id))

    fun createAudio(id: String): WavWriter = WavWriter(fs, audio(id))

    fun repairAudio(id: String) = repairWavHeader(fs, audio(id))

    fun openAudio(id: String): WavReader = WavReader(fs, audio(id))

    fun audio(id: String): Path = root / id / "audio.wav"

    private fun loadOrNull(id: String): Transcript? = try {
        load(id)
    } catch (_: IOException) {
        null
    }

    private fun decode(id: String): Transcript? {
        if (!fs.exists(transcript(id))) return null
        val json = fs.read(transcript(id)) { readUtf8() }
        return try {
            Json.decodeFromString<Transcript>(json)
        } catch (_: SerializationException) {
            null
        }
    }

    private fun transcript(id: String) = root / id / "transcript.json"

    private fun createdAt(id: String) = id.substringBefore('-').toLongOrNull()
}
