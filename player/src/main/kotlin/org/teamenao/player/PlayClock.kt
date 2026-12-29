// Modified 2026-12-29: Moved to org.teamenao.player.
package org.teamenao.player

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

// Each engine runs in its own process. Keep independent counters per installation.
class PlayClock(private val activity: Activity) {
    private val handler = Handler(Looper.getMainLooper())
    private var started: Long? = null
    private val file by lazy {
        val root = File(activity.filesDir, "library").canonicalFile
        val entry = File(requireNotNull(activity.intent.getStringExtra("entry"))).canonicalFile
        val id = entry.relativeTo(root).path.substringBefore(File.separator)
        require(id.all { it.isDigit() } && id.isNotEmpty())
        val dir = File(root, id)
        require(dir.isDirectory && dir.canonicalFile.parentFile == root)
        File(dir, ".teacup-playtime")
    }
    private val tick =
        object : Runnable {
            override fun run() {
                save()
                if (started != null) handler.postDelayed(this, 2000)
            }
        }

    fun resume() {
        if (started != null) return
        started = SystemClock.elapsedRealtime()
        handler.postDelayed(tick, 2000)
    }

    fun pause() {
        handler.removeCallbacks(tick)
        save(report = true)
        started = null
    }

    private fun save(report: Boolean = false) {
        val start = started ?: return
        val now = SystemClock.elapsedRealtime()
        runCatching {
                val delta = now - start
                if (delta <= 0) return
                val counter = file
                val total = if (counter.exists()) counter.readText().trim().toLong() else 0L
                val updated = Math.addExact(total, delta)
                val temp = File.createTempFile(".playtime-", ".tmp", counter.parentFile)
                try {
                    temp.outputStream().use {
                        it.write(updated.toString().toByteArray())
                        if (report) it.fd.sync()
                    }
                    Files.move(
                        temp.toPath(),
                        counter.toPath(),
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING,
                    )
                } finally {
                    temp.delete()
                }
                started = now
                if (report) activity.trace("游玩记录", "游戏 ${counter.parentFile?.name}，累计 $updated ms")
            }
            .onFailure {
                activity.trace("游玩记录", "保存失败：${it.javaClass.simpleName}，${it.message?.take(140)}")
            }
    }
}
