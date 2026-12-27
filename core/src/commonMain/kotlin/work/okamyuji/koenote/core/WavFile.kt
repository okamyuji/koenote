package work.okamyuji.koenote.core

import okio.Buffer
import okio.FileHandle
import okio.FileSystem
import okio.Path
import okio.buffer
import okio.use

private const val HEADER_BYTES = 44L
private const val SAMPLE_BYTES = 2
private const val FULL_SCALE = 32_768f

/** 音声を届いた順に追記する。見出しの長さは[close]で書くので、途中で落ちたら[repairWavHeader]で直す */
class WavWriter(fs: FileSystem, path: Path) : AutoCloseable {
    private val file = fs.openReadWrite(path, mustCreate = true)

    var samples = 0L
        private set

    init {
        file.writeHeader(0)
    }

    fun append(pcm: ShortArray, count: Int) {
        val bytes = Buffer()
        for (i in 0 until count) bytes.writeShortLe(pcm[i].toInt())
        file.write(HEADER_BYTES + samples * SAMPLE_BYTES, bytes, bytes.size)
        samples += count
    }

    override fun close() = file.use { it.writeHeader(samples) }
}

/** 書き込み中のファイルも読めるように、長さは見出しではなくファイルの大きさから求める */
class WavReader(fs: FileSystem, path: Path) : AutoCloseable {
    private val file = fs.openReadOnly(path)

    fun samples(): Long = file.samples()

    fun read(start: Long, count: Int): FloatArray {
        val available = (samples() - start).coerceIn(0, count.toLong()).toInt()
        return file.source(HEADER_BYTES + start * SAMPLE_BYTES).buffer().use { source ->
            FloatArray(available) { source.readShortLe() / FULL_SCALE }
        }
    }

    override fun close() = file.close()
}

fun repairWavHeader(fs: FileSystem, path: Path) = fs.openReadWrite(path, mustExist = true).use {
    it.writeHeader(it.samples())
}

private fun FileHandle.samples() = ((size() - HEADER_BYTES) / SAMPLE_BYTES).coerceAtLeast(0)

private fun FileHandle.writeHeader(samples: Long) {
    val dataBytes = (samples * SAMPLE_BYTES).toInt()
    val header = Buffer()
        .writeUtf8("RIFF").writeIntLe(dataBytes + HEADER_BYTES.toInt() - 8)
        .writeUtf8("WAVEfmt ").writeIntLe(16)
        .writeShortLe(1).writeShortLe(1)
        .writeIntLe(SAMPLE_RATE).writeIntLe(SAMPLE_RATE * SAMPLE_BYTES)
        .writeShortLe(SAMPLE_BYTES).writeShortLe(SAMPLE_BYTES * 8)
        .writeUtf8("data").writeIntLe(dataBytes)
    write(0, header, header.size)
}
