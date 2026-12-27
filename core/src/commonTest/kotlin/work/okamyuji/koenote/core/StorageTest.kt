package work.okamyuji.koenote.core

import okio.ForwardingFileSystem
import okio.IOException
import okio.Path
import okio.Path.Companion.toPath
import okio.Source
import okio.fakefilesystem.FakeFileSystem
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class StorageTest {
    private val fs = FakeFileSystem().apply { emulateUnix() }
    private val root = "/data/recordings".toPath()
    private val store = RecordingStore(fs, root)
    private val wav = "/a.wav".toPath()

    @AfterTest
    fun `開いたままのファイルがない`() = fs.checkNoOpenFiles()

    private fun writeWav(vararg pcm: Short) = WavWriter(fs, wav).use { it.append(pcm, pcm.size) }

    private fun littleEndian(at: Int, size: Int): Long {
        val bytes = fs.read(wav) { readByteArray() }
        return (0 until size).sumOf { (bytes[at + it].toLong() and 0xff) shl (8 * it) }
    }

    @Test
    fun `書いた音声をそのまま読める`() {
        writeWav(0, 16_384, -32_768, 32_767)
        WavReader(fs, wav).use {
            assertEquals(4, it.samples())
            assertContentEquals(floatArrayOf(0f, 0.5f, -1f, 32_767 / 32_768f), it.read(0, 4))
            assertContentEquals(floatArrayOf(0.5f, -1f), it.read(1, 2))
        }
    }

    @Test
    fun `終わりを越えて読むとある分だけ返す`() {
        writeWav(1, 2, 3)
        WavReader(fs, wav).use {
            assertEquals(1, it.read(2, 10).size)
            assertEquals(0, it.read(3, 10).size)
            assertEquals(0, it.read(9, 10).size)
        }
    }

    @Test
    fun `見出しは16kHzモノラル16ビットを表す`() {
        writeWav(1, 2, 3)
        val bytes = fs.read(wav) { readByteArray() }
        assertEquals("RIFF", bytes.decodeToString(0, 4))
        assertEquals("WAVEfmt ", bytes.decodeToString(8, 16))
        assertEquals("data", bytes.decodeToString(36, 40))
        assertEquals(listOf(42L, 16L, 1L, 1L, 16_000L, 32_000L, 2L, 16L, 6L), listOf(
            littleEndian(4, 4), littleEndian(16, 4), littleEndian(20, 2), littleEndian(22, 2), littleEndian(24, 4),
            littleEndian(28, 4), littleEndian(32, 2), littleEndian(34, 2), littleEndian(40, 4),
        ))
    }

    @Test
    fun `書きかけの録音も全部読めて見出しを直せる`() {
        val unfinished = WavWriter(fs, wav).use {
            it.append(shortArrayOf(1, 2, 3), 3)
            fs.read(wav) { readByteArray() }
        }
        assertEquals("RIFF", unfinished.decodeToString(0, 4))
        fs.write(wav) { write(unfinished).writeByte(7) }
        assertEquals(0, littleEndian(40, 4))
        WavReader(fs, wav).use { assertEquals(3, it.samples()) }
        repairWavHeader(fs, wav)
        assertEquals(6, littleEndian(40, 4))
        WavReader(fs, wav).use { assertEquals(3, it.samples()) }
    }

    @Test
    fun `見出しより短いファイルは空の録音として扱う`() {
        fs.write(wav) { writeUtf8("RIFF") }
        WavReader(fs, wav).use { assertEquals(0, it.samples()) }
        repairWavHeader(fs, wav)
        assertEquals(44, fs.metadata(wav).size)
        assertEquals(0, littleEndian(40, 4))
    }

    @Test
    fun `渡した数だけを続けて書く`() {
        WavWriter(fs, wav).use {
            it.append(shortArrayOf(1, 2, 3), 2)
            it.append(shortArrayOf(4), 1)
            assertEquals(3, it.samples)
        }
        assertEquals(6, littleEndian(40, 4))
        assertEquals(4, littleEndian(48, 2))
    }

    @Test
    fun `すでにある録音を上書きしない`() {
        writeWav(1, 2, 3)
        assertFails { WavWriter(fs, wav) }
        WavReader(fs, wav).use { assertEquals(3, it.samples()) }
    }

    @Test
    fun `同じ時刻に作っても別の録音になる`() {
        val first = store.create(1000, "m")
        val second = store.create(1000, "m")
        val third = store.create(1000, "m")
        assertEquals(listOf("1000", "1000-2", "1000-3"), listOf(first.id, second.id, third.id))
        assertNotEquals(store.audio(first.id), store.audio(second.id))
        assertEquals(listOf(1000L, 1000L, 1000L), store.list().map { it.createdAt })
    }

    @Test
    fun `保存した文字起こしを読み直せる`() {
        val saved = store.create(1000, "m").copy(
            samples = 5,
            speakers = listOf(Speaker(1, "母")),
            utterances = listOf(Utterance(1, 0, 5, 1, "あ", listOf(Token("あ", 0)))),
            gaps = listOf(Gap(3, 9)),
            slots = mapOf(2 to 1),
        )
        store.save(saved)
        assertEquals(saved, store.load(saved.id))
        assertEquals(listOf(Gap(3, 9)), store.load(saved.id).gaps)
        assertEquals(listOf("transcript.json"), fs.list(store.audio(saved.id).parent!!).map { it.name })
    }

    @Test
    fun `新しい録音から並べる`() {
        listOf(1000L, 3000L, 2000L).forEach { store.create(it, "m") }
        assertEquals(listOf(3000L, 2000L, 1000L), store.list().map { it.createdAt })
    }

    @Test
    fun `録音がまだなければ空の一覧を返す`() {
        assertEquals(emptyList(), store.list())
    }

    @Test
    fun `文字起こしが壊れていても音声から作り直せる形で返す`() {
        val good = store.create(1000, "m")
        val broken = store.create(2000, "m")
        WavWriter(fs, store.audio(broken.id)).use { it.append(shortArrayOf(1, 2), 2) }
        fs.write(store.audio(broken.id).parent!! / "transcript.json") { writeUtf8("{") }
        val listed = store.list()
        assertEquals(listOf(broken.id, good.id), listed.map { it.id })
        assertEquals(Transcript(broken.id, 2000, "", samples = 2), listed.first())
        assertTrue(fs.exists(store.audio(broken.id)))
    }

    @Test
    fun `文字起こしのファイルがなくても音声から作り直せる形で返す`() {
        val id = store.create(1000, "m").id
        fs.delete(root / id / "transcript.json")
        assertEquals(Transcript(id, 1000, ""), store.load(id))
    }

    @Test
    fun `一時的に読めないだけなら空の文字起こしを返さず失敗する`() {
        val id = store.create(1000, "m").id
        val unreadable = object : ForwardingFileSystem(fs) {
            override fun source(file: Path): Source = throw IOException("読めない")
        }
        assertFailsWith<IOException> { RecordingStore(unreadable, root).load(id) }
    }

    @Test
    fun `読めない録音があってもほかの録音は一覧に出る`() {
        val good = store.create(1000, "m").id
        val bad = store.create(2000, "m").id
        val partly = object : ForwardingFileSystem(fs) {
            override fun source(file: Path): Source =
                if (bad in file.segments) throw IOException("読めない") else super.source(file)
        }
        assertEquals(listOf(good), RecordingStore(partly, root).list().map { it.id })
        assertEquals(listOf(bad, good), store.list().map { it.id })
    }

    @Test
    fun `関係のないファイルは一覧に出さない`() {
        store.create(1000, "m")
        fs.write(root / ".DS_Store") { writeUtf8("x") }
        fs.createDirectory(root / "memo")
        assertEquals(1, store.list().size)
    }

    @Test
    fun `消した録音は残らない`() {
        val kept = store.create(1000, "m")
        val deleted = store.create(2000, "m")
        store.delete(deleted.id)
        assertEquals(listOf(kept.id), store.list().map { it.id })
        assertEquals(false, fs.exists(store.audio(deleted.id).parent!!))
    }
}
