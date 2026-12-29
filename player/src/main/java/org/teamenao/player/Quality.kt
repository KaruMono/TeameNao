// Modified 2026-12-29: Moved to org.teamenao.player.
package org.teamenao.player

import android.content.Context
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

internal const val qualityLabel = "Anime4K 画质增强"
internal val qualityModes = listOf("关闭", "柔和", "标准")

internal interface QualityHost {
    val qualityEngine: String

    fun applyQuality(strength: Float): Boolean
}

// Games run in separate processes. Leave the main process as the only writer of miuix preferences.
internal fun Context.pendingQuality(engine: String) = File(filesDir, "quality-$engine.txt")

internal fun Context.saveQuality(engine: String, mode: String) {
    pendingQuality(engine).replaceTextAtomically(mode)
}

internal fun File.replaceTextAtomically(mode: String) {
    val target = toPath()
    val temp = Files.createTempFile(target.parent, ".teacup-", ".tmp")
    try {
        temp.toFile().outputStream().use {
            it.write(mode.toByteArray())
            it.fd.sync()
        }
        Files.move(
            temp,
            target,
            StandardCopyOption.ATOMIC_MOVE,
            StandardCopyOption.REPLACE_EXISTING,
        )
    } finally {
        Files.deleteIfExists(temp)
    }
}

internal fun MainActivity.syncQuality() {
    for (file in filesDir.listFiles().orEmpty()) {
        val match =
            Regex("""quality-(KR2|ONS|TYR)(?:-([0-9]+))?[.]txt""").matchEntire(file.name)
                ?: continue
        val engine = match.groupValues[1]
        val prefix = match.groupValues[2].let { if (it.isBlank()) "" else "game.$it." }
        if (!file.isFile) continue
        val value = runCatching { file.readText() }.getOrNull() ?: continue
        if (value in qualityModes) {
            val key = prefix + engine + qualityLabel
            settings[key] = value
            if (prefs.edit().putString(key, value).commit()) file.delete()
        }
    }
}
