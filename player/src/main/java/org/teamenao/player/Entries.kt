// Modified 2026-12-29: Moved to org.teamenao.player and made entry scanning read-only.
package org.teamenao.player

import java.io.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.InflaterInputStream

val ons =
    listOf(
        "nscript.dat",
        "nscr_sec.dat",
        "nscript.___",
        "0.txt",
        "00.txt",
        "0.utf",
        "nscr_sec.nt2",
        "nscr_sec.nt3",
        "onscript.nt2",
        "onscript.nt3",
    )
val chinese =
    Regex(
        "汉化|漢化|中文|简中|簡中|繁中|简体|繁体|簡體|繁體|chinese|(^|[^a-z])(chs|cht|cn|zh[-_]?cn|zh[-_]?tw|sc|tc)([^a-z]|$)"
    )
val patch = Regex("^(patch|update|补丁|補丁)")

fun xp3(file: File, script: String): Boolean = visitXp3Entry(file, script) { _, _, _ -> true }

// Pass the matching File record to the reader while the archive is still open.
internal fun visitXp3Entry(
    file: File,
    script: String,
    read: (RandomAccessFile, ByteBuffer, Int) -> Boolean,
): Boolean =
    runCatching {
            RandomAccessFile(file, "r").use { f ->
                val head =
                    ByteArray(
                        minOf(
                                if (file.extension.equals("exe", true)) 33554432L else 11L,
                                f.length(),
                            )
                            .toInt()
                    )
                f.readFully(head)
                val magic = byteArrayOf(88, 80, 51, 13, 10, 32, 10, 26, -117, 103, 1)
                var base = -1
                for (i in 0..head.size - magic.size) if (
                    head[i] == 88.toByte() && magic.indices.all { head[i + it] == magic[it] }
                ) {
                    base = i
                    break
                }
                if (base < 0) return false
                fun long() = java.lang.Long.reverseBytes(f.readLong())
                f.seek(base + 11L)
                var offset = long()
                var budget = 16L * 1024 * 1024
                repeat(8) {
                    if (offset !in 19..f.length() - base - 9) return false
                    f.seek(base + offset)
                    val flag = f.readUnsignedByte()
                    val size = long()
                    if (size !in 0..budget || (flag and 127) > 1) return false
                    val raw = if (flag and 1 == 1) long() else size
                    if (raw !in 0..budget) return false
                    budget -= raw
                    val packed = ByteArray(size.toInt())
                    f.readFully(packed)
                    val bytes =
                        if (flag and 1 == 1)
                            ByteArray(raw.toInt()).also {
                                DataInputStream(InflaterInputStream(packed.inputStream())).use {
                                    stream ->
                                    stream.readFully(it)
                                }
                            }
                        else packed
                    val view = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                    var p = 0
                    while (p + 12 <= bytes.size) {
                        val num = view.getLong(p + 4)
                        if (num !in 0..(bytes.size - p - 12).toLong()) return false
                        val end = p + 12 + num.toInt()
                        if (view.getInt(p) == 0x656c6946) {
                            var j = p + 12
                            while (j + 12 <= end) {
                                val len = view.getLong(j + 4)
                                if (len !in 0..(end - j - 12).toLong()) return false
                                if (
                                    view.getInt(j) == 0x6f666e69 &&
                                        len >= 22 + script.length * 2 &&
                                        view.getShort(j + 32).toInt() == script.length &&
                                        String(bytes, j + 34, script.length * 2, Charsets.UTF_16LE)
                                            .equals(script, true)
                                )
                                    return read(f, view.apply { position(j) }, end)
                                j += 12 + len.toInt()
                            }
                        }
                        p = end
                    }
                    if (flag and 128 == 0) return false
                    offset = long()
                }
                false
            }
        }
        .getOrDefault(false)

data class Entry(val path: String, val kind: String, val rank: Int)

fun scan(dir: File, expected: String, script: String): List<Entry> {
    val files =
        dir.walkTopDown()
            .onEnter { !java.nio.file.Files.isSymbolicLink(it.toPath()) }
            .filter {
                it.isFile && it.length() > 0 && !java.nio.file.Files.isSymbolicLink(it.toPath())
            }
            .toList()
    // Some TYR uploads contain a Kirikiri distribution instead of an Artemis archive.
    val effective =
        if (
            expected == "TYR" &&
                files.none { it.name.equals("root.pfs", true) } &&
                files.any { it.name.equals("data.xp3", true) && it.length() > 0 }
        )
            "KRKR2"
        else expected
    return files
        .mapNotNull { src ->
            val path = src.relativeTo(dir).path.replace('\\', '/')
            require(
                path.split('/').none { it.isEmpty() || it == ".." || it == "." } &&
                    !path.contains(':')
            ) {
                "文件路径异常"
            }
            // Only inspect files. Leave path normalization to the host application.
            if (src != File(dir, path)) return@mapNotNull null
            val f = src
            val name = f.name.lowercase()
            val kind =
                when {
                    name in ons -> "ONS"
                    name == "root.pfs" -> "TYR"
                    name.endsWith(".apk") -> "Android"
                    name == "startup.tjs" || name.endsWith(".xp3") || name.endsWith(".exe") ->
                        "KRKR2"
                    else -> return@mapNotNull null
                }
            if (effective != "" && kind != effective) return@mapNotNull null
            val rank =
                when {
                    kind == "ONS" -> ons.indexOf(name)
                    kind != "KRKR2" -> 0
                    else -> {
                        val exe = name.endsWith(".exe")
                        val hit = (exe || name.endsWith(".xp3")) && xp3(f, script)
                        when {
                            exe && !hit -> return@mapNotNull null
                            hit && chinese.containsMatchIn(name) -> -4
                            hit && patch.containsMatchIn(name) -> -2
                            Regex(
                                    "启动游戏|游戏启动|开始游戏|点击运行|点我|运行游戏|啟動遊戲|點我|^(启动|startgame|launch|clickme|launcher)[.]"
                                )
                                .containsMatchIn(name) -> 0
                            exe -> 1
                            hit && name != "data.xp3" -> 1
                            name == "data.xp3" -> 2
                            name == "startup.tjs" -> 3
                            Regex("^(start|main|game|startup)[.]").containsMatchIn(name) -> 4
                            Regex(
                                    "^(patch|update|voice|bgimage|fgimage|bgm|sound|movie|video|scenario|system|music|plugin|se|audio)"
                                )
                                .containsMatchIn(name) -> 10
                            else -> 10
                        }
                    }
                }
            Entry(path, kind, rank)
        }
        .sortedWith(
            compareBy<Entry> { if (it.kind == "KRKR2") 1 else 0 }
                .thenBy { it.rank }
                .thenBy { it.path }
        )
}
