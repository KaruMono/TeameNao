package org.tvp.wgpu

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Surface
import android.view.SurfaceHolder
import android.widget.Toast

internal interface FilterSession {
    val input: Surface

    fun changeStrength(value: Float)

    fun start()

    fun resize(w: Int, h: Int)

    fun close()
}

internal fun frameStrength(mode: Any?) =
    when (mode) {
        "soft" -> .45f
        "full" -> 1f
        else -> 0f
    }

/** SDL and NativeActivity own their display surfaces. Only release the intermediate input. */
internal class GameOutput(
    private val context: Context,
    private var strength: Float,
    private val restore: () -> Unit,
    private val factory: (Surface, Int, Int, Float, Runnable) -> FilterSession =
        { surface, w, h, amount, failed ->
            FrameFilter(context.assets, surface, w, h, amount, failed, ownsOutput = false)
        },
) {
    @Volatile private var active: FilterSession? = null
    private var disabled = false
    private val main = Handler(Looper.getMainLooper())
    private var width = 0
    private var height = 0
    val input: Surface?
        get() = active?.input

    fun created(holder: SurfaceHolder): SurfaceHolder {
        destroyed()
        if (strength <= 0 || disabled || !holder.surface.isValid) return holder
        width = holder.surfaceFrame.width()
        height = holder.surfaceFrame.height()
        if (width <= 0 || height <= 0) {
            val metrics = context.resources.displayMetrics
            width = metrics.widthPixels.coerceAtLeast(1)
            height = metrics.heightPixels.coerceAtLeast(1)
        }
        try {
            lateinit var candidate: FilterSession
            val fallback = Runnable {
                main.post {
                    if (!disabled && active === candidate) {
                        disabled = true
                        warn()
                        restore()
                    }
                }
            }
            candidate = factory(holder.surface, width, height, strength, fallback)
            active = candidate
            candidate.start()
            val target = candidate.input
            return object : SurfaceHolder by holder {
                override fun getSurface(): Surface = target
            }
        } catch (e: Exception) {
            Log.w("Anime4K", "Could not create output", e)
            disabled = true
            destroyed()
            warn()
            return holder
        }
    }

    fun changeStrength(value: Float): Boolean {
        if (disabled) return value == 0f
        strength = value
        val filter = active
        if (filter != null) filter.changeStrength(value) else if (value > 0f) restore()
        return value == 0f || active != null
    }

    fun changed(w: Int, h: Int) {
        if (w <= 0 || h <= 0 || (width == w && height == h)) return
        width = w
        height = h
        active?.resize(w, h)
    }

    fun destroyed() {
        val previous = active ?: return
        active = null
        previous.input.release()
        previous.close()
    }

    private fun warn() {
        Toast.makeText(context, "画质增强不可用，已恢复原画", Toast.LENGTH_SHORT).show()
    }
}
