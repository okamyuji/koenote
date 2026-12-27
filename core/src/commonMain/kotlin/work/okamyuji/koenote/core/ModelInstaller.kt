package work.okamyuji.koenote.core

import okio.FileSystem
import okio.HashingSink
import okio.IOException
import okio.Path
import okio.Sink
import okio.Source
import okio.blackholeSink
import okio.buffer
import okio.use

private const val MANIFEST = "manifest.txt"

/**
 * アプリに同梱したモデルを、推論エンジンが開ける場所へ複製する。
 * [manifest]は1行に1つの「SHA-256、空白2つ、パス」。最後に書くので、あれば複製は済んでいる。
 */
fun installModels(fs: FileSystem, root: Path, manifest: String, open: (String) -> Source) {
    val marker = root / MANIFEST
    if (fs.exists(marker) && fs.read(marker) { readUtf8() } == manifest) return
    fs.createDirectories(root)
    val expected = manifest.lines().filter { it.isNotEmpty() }.associate { (root / it.substring(66)) to it.take(64) }
    fs.listRecursively(root).filter { it !in expected && !fs.metadata(it).isDirectory }.toList().forEach(fs::delete)
    expected.forEach { (path, sha256) ->
        if (!fs.exists(path) || fs.source(path).copyAndHash(blackholeSink()) != sha256) {
            fs.createDirectories(path.parent!!)
            val relative = path.relativeTo(root).toString()
            val actual = open(relative).copyAndHash(fs.sink(path))
            if (actual != sha256) {
                fs.delete(path)
                throw IOException("モデルを正しく複製できませんでした: $relative")
            }
        }
    }
    fs.write(marker) { writeUtf8(manifest) }
}

private fun Source.copyAndHash(sink: Sink): String {
    val hashing = HashingSink.sha256(sink)
    hashing.buffer().use { output -> use { output.writeAll(it) } }
    return hashing.hash.hex()
}
