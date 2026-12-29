// Modified 2026-12-29: Moved to org.teamenao.player.
package org.teamenao.player

import java.io.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.security.MessageDigest
import java.util.zip.Adler32
import java.util.zip.InflaterInputStream

private fun ByteArray.matchesDigest(hex: String) =
    MessageDigest.getInstance("SHA-256")
        .digest(this)
        .contentEquals(hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray())

private fun isMenuPatch(dir: File): Boolean {
    val file = File(dir, "patch.tjs")
    return file.isFile &&
        file.length() == 595660L &&
        !Files.isSymbolicLink(file.toPath()) &&
        file
            .readBytes()
            .matchesDigest("a3d5e477b9cac640982ac32fd8d727dadb8b758cb3a050c7656f3292b0e08073")
}

// Build a fresh, private view for each launch. Never walk through directory
// links when cleaning up, even when the previous process was killed.
internal fun clearKrView(root: File) {
    if (!Files.exists(root.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)) return
    Files.walk(root.toPath()).use { files ->
        files.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
    }
}

internal fun kr139View(root: File, entry: File, saves: File): File {
    val source = requireNotNull(entry.canonicalFile.parentFile)
    require(saves.mkdirs() || saves.isDirectory)
    require(!Files.isSymbolicLink(saves.toPath()))
    require(root.canonicalFile == root && !source.toPath().startsWith(root.toPath()))
    clearKrView(root)
    check(root.mkdirs())
    val menu = isMenuPatch(source)
    fun alias(to: File, original: File) {
        if (!Files.exists(to.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS))
            Files.createSymbolicLink(to.toPath(), original.toPath())
    }
    fun project(folder: File, output: File, top: Boolean) {
        val children =
            requireNotNull(folder.listFiles()).filterNot {
                Files.isSymbolicLink(it.toPath()) ||
                    it.name.startsWith(".") ||
                    (top && it.name.equals("savedata", true))
            }
        val exact = children.associateBy { it.name }
        for (src in children) {
            val target = File(output, src.name)
            val folded = src.name.lowercase()
            // The menu probes mixed-case filenames in the instructions directory.
            if (top && src.isDirectory && src.name == "游戏注意事项" && menu) {
                check(target.mkdir())
                project(src, target, false)
            } else alias(target, src)
            if (folded !in exact) alias(File(output, folded), src)
        }
    }
    alias(File(root, "savedata"), saves)
    project(source, root, true)
    if (menu && entry.name.equals("data.xp3", true) && !File(root, "patch2.xp3").exists()) {
        menuScript(entry)?.let { writeMenuArchive(File(root, "patch2.xp3"), it) }
    }
    return File(root, entry.name)
}

// Only read one small, unprotected script with a single zlib segment.
// Both it and the external patch must match before creating any overlay.
private fun menuScript(data: File): ByteArray? {
    val raw = ByteArray(1398)
    val found =
        visitXp3Entry(data, "sysscn\\first.ks") { file, view, end ->
            val pos = view.position()
            if (view.getInt(pos + 12) != 0 || view.getLong(pos + 16) != raw.size.toLong())
                return@visitXp3Entry false
            val segment = pos + 12 + view.getLong(pos + 4).toInt()
            if (
                segment + 40 > end ||
                    view.getInt(segment) != 0x6d676573 ||
                    view.getLong(segment + 4) != 28L ||
                    view.getInt(segment + 12) != 1 ||
                    view.getLong(segment + 24) != raw.size.toLong()
            )
                return@visitXp3Entry false
            val offset = view.getLong(segment + 16)
            val packedSize = view.getLong(segment + 32)
            if (packedSize !in 1L..4096L || offset !in 19..file.length() - packedSize)
                return@visitXp3Entry false
            file.seek(offset)
            val packed = ByteArray(packedSize.toInt())
            file.readFully(packed)
            DataInputStream(InflaterInputStream(packed.inputStream())).use {
                it.readFully(raw)
                it.read() == -1
            }
        }
    if (!found) return null
    if (!raw.matchesDigest("b05e2571b9fbbb2d10dd36ceac76c5a6504fe4b955d71a24bdcd1b25cbe4069e"))
        return null
    var script = raw.decodeToString()
    for (name in listOf("macro.ks", "custom.ks")) {
        script =
            script.replace(
                """[emb escape=false exp="createCallConfigFile('$name')"]""",
                """[call storage="$name"]""",
            )
    }
    return script.toByteArray()
}

private fun writeMenuArchive(file: File, payload: ByteArray) {
    fun le(size: Int) = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
    fun chunk(tag: String, bytes: ByteArray) =
        tag.toByteArray() + le(8).putLong(bytes.size.toLong()).array() + bytes
    val length = payload.size.toLong()
    val name = "first.ks"
    val info =
        le(22).putInt(0).putLong(length).putLong(length).putShort(name.length.toShort()).array() +
            name.toByteArray(Charsets.UTF_16LE)
    val segment = le(28).putInt(0).putLong(19L).putLong(length).putLong(length).array()
    val checksum = le(4).putInt(Adler32().apply { update(payload) }.value.toInt()).array()
    val index =
        chunk("File", chunk("info", info) + chunk("segm", segment) + chunk("adlr", checksum))
    check(file.createNewFile())
    file.outputStream().use {
        it.write(byteArrayOf(88, 80, 51, 13, 10, 32, 10, 26, -117, 103, 1))
        it.write(le(8).putLong(19L + length).array())
        it.write(payload)
        it.write(0)
        it.write(le(8).putLong(index.size.toLong()).array())
        it.write(index)
    }
}

internal fun android.content.Context.prepareClassic(
    entry: File,
    options: Map<String, String>,
): File {
    val folder = File(filesDir, "library").canonicalFile
    val game = entry.canonicalFile
    require(game.toPath().startsWith(folder.toPath()) && game.isFile)
    val id = game.relativeTo(folder).path.substringBefore(File.separator)
    require(id.isNotEmpty() && id.all(Char::isDigit))
    val originalSaves = File(game.parentFile, "savedata")
    val saves =
        if (options["savedirMode"] == "private") File(filesDir.canonicalFile, "game-saves/$id")
        else if (originalSaves.exists()) originalSaves
        else
            game.parentFile?.listFiles()?.firstOrNull {
                it.isDirectory && it.name.equals("savedata", true)
            } ?: originalSaves
    require(saves.canonicalFile == saves)
    val root = File(cacheDir.canonicalFile, "kr139-session")
    return kr139View(root, game, saves)
}
