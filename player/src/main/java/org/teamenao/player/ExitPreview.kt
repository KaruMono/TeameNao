// Modified 2026-12-29: Moved to org.teamenao.player.
package org.teamenao.player

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.Surface
import android.view.SurfaceHolder
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.math.roundToInt
import kotlinx.coroutines.*

// The installation directory (not the download record or title) identifies a game.
internal fun Context.previewFile(dir: File): File? {
    if (dir.parentFile != File(filesDir, "library") || !dir.name.matches(Regex("[0-9]+")))
        return null
    return File(cacheDir, "exit-previews/" + dir.name + ".jpg")
}

internal fun previewSize(width: Int, height: Int): Pair<Int, Int>? {
    if (width <= 0 || height <= 0) return null
    val scale = minOf(1.0, 960.0 / maxOf(width, height))
    return maxOf(1, (width * scale).roundToInt()) to maxOf(1, (height * scale).roundToInt())
}

internal fun writePreview(file: File, frame: Bitmap): Boolean {
    // Ignore blank surfaces returned while a renderer is shutting down.
    val color = frame.getPixel(0, 0)
    if (
        (1..24).all { x ->
            (1..16).all { y ->
                frame.getPixel(x * (frame.width - 1) / 25, y * (frame.height - 1) / 17) == color
            }
        }
    )
        return false
    val folder = requireNotNull(file.parentFile)
    folder.mkdirs()
    val temp = File.createTempFile(".frame-", ".tmp", folder)
    try {
        temp.outputStream().use { check(frame.compress(Bitmap.CompressFormat.JPEG, 84, it)) }
        Files.move(
            temp.toPath(),
            file.toPath(),
            StandardCopyOption.REPLACE_EXISTING,
            StandardCopyOption.ATOMIC_MOVE,
        )
        return true
    } finally {
        temp.delete()
    }
}

// The engines have separate processes that stop in onDestroy. Allow a bounded
// interval for PixelCopy and encoding before delegating to Activity.finish().
class ExitPreview(private val activity: Activity) {
    private val main = Handler(Looper.getMainLooper())
    private var requested = false

    fun finish(holder: SurfaceHolder?, display: Surface?, done: Runnable) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { finish(holder, display, done) }
            return
        }
        if (requested) return
        requested = true
        val surface = display ?: holder?.surface
        val rect = holder?.surfaceFrame
        val size = rect?.let { previewSize(it.width(), it.height()) }
        val entry = activity.intent?.getStringExtra("entry")
        if (size == null || entry == null || surface?.isValid != true || activity.isDestroyed) {
            done.run()
            return
        }
        var finished = false
        val complete = Runnable {
            if (!finished) {
                finished = true
                done.run()
            }
        }
        main.postDelayed(complete, 450L)
        fun finishNow() {
            main.removeCallbacks(complete)
            complete.run()
        }
        CoroutineScope(Dispatchers.IO).launch {
            runCatching {
                    val root = File(activity.filesDir, "library").canonicalFile
                    val id =
                        File(entry)
                            .canonicalFile
                            .relativeTo(root)
                            .path
                            .substringBefore(File.separator)
                    val file =
                        requireNotNull(activity.previewFile(File(activity.filesDir, "library/$id")))
                    val frame =
                        Bitmap.createBitmap(size.first, size.second, Bitmap.Config.ARGB_8888)
                    PixelCopy.request(
                        surface,
                        frame,
                        { status ->
                            if (status != PixelCopy.SUCCESS || finished) {
                                frame.recycle()
                                finishNow()
                            } else {
                                CoroutineScope(Dispatchers.IO).launch {
                                    runCatching { writePreview(file, frame) }
                                        .onFailure {
                                            activity.trace(
                                                "游戏预览",
                                                "保存失败 " + it.javaClass.simpleName,
                                            )
                                        }
                                    frame.recycle()
                                    main.post { finishNow() }
                                }
                            }
                        },
                        main,
                    )
                }
                .onFailure { main.post { finishNow() } }
        }
    }
}
