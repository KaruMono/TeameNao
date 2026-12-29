// Modified 2026-12-29: Moved to org.teamenao.player.
package org.teamenao.player

import android.view.*
import androidx.compose.runtime.*
import kotlin.math.*

internal data class FramePose(
    val x: Float = 1f,
    val y: Float = 1f,
    val dx: Float = 0f,
    val dy: Float = 0f,
) {
    fun change(
        zoom: Float,
        px: Float,
        py: Float,
        focusX: Float = 0f,
        focusY: Float = 0f,
        limit: Float = 3f,
    ): FramePose {
        val factor = zoom.coerceIn(1f / max(x, y), limit / max(x, y))
        val w = (x * factor).coerceIn(1f, limit)
        val h = (y * factor).coerceIn(1f, limit)
        fun axis(offset: Float, focus: Float, pan: Float, size: Float, original: Float): Float {
            val bound = (size - 1) / 2
            return (focus + (offset - focus) * (size / original) + pan).coerceIn(-bound, bound)
        }
        return FramePose(w, h, axis(dx, focusX, px, w, x), axis(dy, focusY, py, h, y))
    }
}

private fun View.findOutput(): SurfaceView? {
    if (this is SurfaceView) return this
    if (this is ViewGroup)
        for (i in 0 until childCount) getChildAt(i).findOutput()?.let {
            return it
        }
    return null
}

internal class GameViewport(private val root: View, engine: String) {
    private val activity = root.context.gameActivity()
    private val surface = root.findOutput()
    // Artemis reads the native input queue directly. Resize the window and its input region
    // together.
    val native =
        engine == "TYR" &&
            activity is android.app.NativeActivity &&
            activity.findViewById<View>(android.R.id.content) === root
    val enabled = surface != null || native
    val pointer = surface != null && engine != "TYR"
    private val original =
        if (native) WindowManager.LayoutParams().apply { copyFrom(activity!!.window.attributes) }
        else null
    private val prefs = root.context.getSharedPreferences("viewport_$engine", 0)
    private val key = activity?.intent?.getStringExtra("entry")?.takeIf { pointer }
    var pose by mutableStateOf(FramePose())
        private set

    val limit = if (native) 1.5f else 3f
    val width
        get() = if (native) baseW else root.width

    val height
        get() = if (native) baseH else root.height

    private var baseW = 0
    private var baseH = 0
    private val listener =
        View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> if (!native) applyPose() }

    init {
        key?.let {
            val v =
                prefs.getString(it, null)?.split(",")?.mapNotNull { n ->
                    n.toFloatOrNull()?.takeIf(Float::isFinite)
                }
            if (v != null && v.size == 4 && v[0] in 1f..limit && v[1] in 1f..limit)
                pose = FramePose(v[0], v[1], v[2], v[3]).change(1f, 0f, 0f)
        }
        surface?.addOnLayoutChangeListener(listener)
        if (surface != null) applyPose()
    }

    fun dispose() {
        surface?.removeOnLayoutChangeListener(listener)
    }

    fun save() {
        key?.let {
            prefs
                .edit()
                .putString(it, listOf(pose.x, pose.y, pose.dx, pose.dy).joinToString(","))
                .apply()
        }
    }

    fun set(value: FramePose) {
        if (!enabled || value == pose) return
        if (native && pose == FramePose()) {
            baseW = root.width
            baseH = root.height
        }
        pose = value
        applyPose()
    }

    private fun applyPose() {
        val v = pose
        if (native) {
            val window = activity!!.window
            val attr = window.attributes
            val reset = v == FramePose()
            val orig = original!!
            attr.width = if (reset) orig.width else (baseW * v.x).roundToInt()
            attr.height = if (reset) orig.height else (baseH * v.y).roundToInt()
            attr.gravity = if (reset) orig.gravity else Gravity.CENTER
            attr.x = if (reset) orig.x else (baseW * v.dx).roundToInt()
            attr.y = if (reset) orig.y else (baseH * v.dy).roundToInt()
            val flag = WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
            attr.flags =
                if (reset) (attr.flags and flag.inv()) or (orig.flags and flag)
                else attr.flags or flag
            window.attributes = attr
            return
        }
        surface?.apply {
            scaleX = v.x
            scaleY = v.y
            translationX = width * v.dx
            translationY = height * v.dy
        }
    }

    fun tap(x: Float, y: Float) {
        val view = surface ?: return
        val pos = IntArray(2)
        view.getLocationOnScreen(pos)
        val time = android.os.SystemClock.uptimeMillis()
        for (action in 0..1) {
            val event =
                MotionEvent.obtain(
                    time,
                    time,
                    action,
                    (x - pos[0]) / view.scaleX,
                    (y - pos[1]) / view.scaleY,
                    0,
                )
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            try {
                view.dispatchTouchEvent(event)
            } finally {
                event.recycle()
            }
        }
    }
}
