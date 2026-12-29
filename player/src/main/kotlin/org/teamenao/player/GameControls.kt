// Modified 2026-12-29: Moved to org.teamenao.player.
package org.teamenao.player

import android.animation.ValueAnimator
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.PopupWindow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Local child windows keep native video surfaces beneath the controls and do not take keyboard
 * focus from the game.
 */
internal class GameControls
@JvmOverloads
constructor(
    private val root: FrameLayout,
    private val dark: Boolean,
    private val guard: Boolean,
    private val escape: () -> Unit,
    private val exit: () -> Unit,
    private val floating: Boolean = false,
    private val host: QualityHost? = root.context.gameActivity() as? QualityHost,
    private val ctrl: ((Boolean) -> Unit)? = null,
) {
    private val ctx = root.context
    private val prefs = ctx.getSharedPreferences("game_controls", 0)
    private val activity = ctx.gameActivity()
    private val engine = host?.qualityEngine ?: "KR2"
    @Suppress("DEPRECATION")
    private val options = activity?.intent?.getSerializableExtra("options") as? Map<*, *>

    private fun selectedMode() =
        activity
            ?.intent
            ?.getIntExtra(
                "qualityMode",
                when (options?.get("frameFilter")) {
                    "soft" -> 1
                    "full" -> 2
                    else -> 0
                },
            ) ?: 0

    private var mode by mutableStateOf(selectedMode())

    private fun quality(index: Int) {
        if (host == null || closing || disposed || confirming) return
        val applied =
            host.applyQuality(org.tvp.wgpu.frameStrength(listOf("off", "soft", "full")[index]))
        mode = index
        activity?.intent?.putExtra("qualityMode", index)
        val message =
            try {
                val scope = options?.get("qualityScope") as? String
                ctx.saveQuality(
                    if (scope != null && scope.matches(Regex("[0-9]+"))) "$engine-$scope"
                    else engine,
                    qualityModes[index],
                )
                when {
                    applied -> null
                    engine == "KR2" && options?.get("render") == "software" ->
                        "已保存，请切换到 GPU 渲染并重启游戏"
                    else -> "已保存，请重启游戏后再试"
                }
            } catch (_: java.io.IOException) {
                "无法保存画质设置"
            }
        if (message != null)
            android.widget.Toast.makeText(ctx, message, android.widget.Toast.LENGTH_SHORT).show()
    }

    private fun dp(value: Int) = (value * ctx.resources.displayMetrics.density).roundToInt()

    private val delayMode = activity?.intent?.getStringExtra("bubbleDelay")
    private val opacity =
        if (delayMode == "淡至轮廓") .14f
        else
            when (activity?.intent?.getStringExtra("bubbleOpacity")) {
                "20%" -> .8f
                "70%" -> .3f
                "0%" -> 1f
                else -> .53f
            }
    private val size =
        dp(
            when (activity?.intent?.getStringExtra("bubbleSize")) {
                "小" -> 42
                "大" -> 62
                else -> 50
            }
        )
    private val ctrlHeight = if (ctrl != null) dp(44) else 0
    private val totalHeight = size + ctrlHeight
    private var ctrlPointer = -1
    private var ctrlHeld by mutableStateOf(false)
    private var right = prefs.getBoolean("right", true)
    private var heightFraction = prefs.getFloat("height", .32f).coerceIn(0f, 1f)
    private var dragging = false
    private var startX = 0f
    private var startY = 0f
    private var x0 = 0f
    private var y0 = 0f
    private var px = 0f
    private var py = 0f
    private var disposed = false
    private var closing = false
    private var confirming by mutableStateOf(false)
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private var snap: ValueAnimator? = null
    private val button =
        object : ControlSurface(ctx) {
            override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                if (handleCtrl(event)) return true
                val wasDragging = dragging
                track(event)
                if (!wasDragging && dragging) {
                    val cancel = MotionEvent.obtain(event)
                    cancel.action = MotionEvent.ACTION_CANCEL
                    super.dispatchTouchEvent(cancel)
                    cancel.recycle()
                } else if (!wasDragging && !dragging) super.dispatchTouchEvent(event)
                return true
            }
        }
    private val viewport = GameViewport(root, engine)
    private var reveal by androidx.compose.runtime.mutableFloatStateOf(0f)
    private var opened by mutableStateOf(false)
    private var page by mutableStateOf(0)
    private val shade =
        object : ControlSurface(ctx) {
            override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                if (!closing) super.dispatchTouchEvent(event)
                return true
            }
        }

    private fun screenSize(horizontal: Boolean): Int {
        val base = if (horizontal) root.width else root.height
        if (!viewport.native || viewport.pose == FramePose()) return base
        return if (horizontal) viewport.width else viewport.height
    }

    private val focus =
        android.view.ViewTreeObserver.OnWindowFocusChangeListener { focused ->
            if (!focused) {
                releaseCtrl()
                dragging = false
                snap?.cancel()
            } else if (!disposed && !opened) {
                button.animate().cancel()
                button.visibility = View.VISIBLE
                button.scaleX = 1f
                button.scaleY = 1f
                button.alpha = 1f
                position(false)
                rest()
            }
        }
    private val fade = Runnable { button.animate().alpha(opacity).setDuration(260).start() }
    private val bubble = if (floating) PopupWindow(button, size, totalHeight, false) else null
    private val menu = if (floating) PopupWindow(shade, -1, -1, false) else null
    private val layout =
        View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> if (!dragging) position(false) }
    private val attach =
        object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                v.post { position(false) }
            }

            override fun onViewDetachedFromWindow(v: View) {
                hideWindows()
            }
        }

    init {
        if (viewport.native) {
            bubble?.setIsLaidOutInScreen(true)
            menu?.setIsLaidOutInScreen(true)
        }
        button.render(dark) {
            ControlBubble(ctrl != null, ctrlHeld, ::show)
        }
        opened = false
        shade.visibility = View.GONE
        if (!floating) {
            root.addView(button, FrameLayout.LayoutParams(size, totalHeight))
            root.addView(shade, FrameLayout.LayoutParams(-1, -1))
        }
        root.viewTreeObserver.addOnWindowFocusChangeListener(focus)
        root.addOnLayoutChangeListener(layout)
        root.addOnAttachStateChangeListener(attach)
        root.post {
            if (!disposed) {
                position(false)
                rest()
            }
        }
    }

    private fun rest() {
        button.removeCallbacks(fade)
        if (delayMode != "关闭") button.postDelayed(fade, if (delayMode == "5 秒") 5000L else 1800L)
    }

    private fun hideWindows() {
        releaseCtrl()
        snap?.cancel()
        button.removeCallbacks(fade)
        button.animate().cancel()
        shade.animate().cancel()
        menu?.dismiss()
        bubble?.dismiss()
        opened = false
        shade.visibility = View.GONE
        button.visibility = View.VISIBLE
        closing = false
        dragging = false
        confirming = false
    }

    fun dispose() {
        viewport.dispose()
        disposed = true
        root.viewTreeObserver.removeOnWindowFocusChangeListener(focus)
        root.removeOnLayoutChangeListener(layout)
        root.removeOnAttachStateChangeListener(attach)
        hideWindows()
        if (!floating) {
            root.removeView(shade)
            root.removeView(button)
        }
    }

    private fun move(x: Float, y: Float) {
        px = x
        py = y
        if (bubble == null) {
            button.x = x
            button.y = y
        } else if (
            !disposed &&
                root.isAttachedToWindow &&
                root.windowToken != null &&
                root.width > 0 &&
                root.height > 0
        ) {
            val left = x.roundToInt()
            val top = y.roundToInt()
            if (bubble.isShowing) bubble.update(left, top, size, totalHeight)
            else bubble.showAtLocation(root, Gravity.TOP or Gravity.LEFT, left, top)
        }
    }

    // Use the same safe rectangle while dragging, snapping and restoring after rotation.
    private fun bounds(): android.graphics.Rect {
        val bars =
            androidx.core.view.WindowInsetsCompat.Type.systemBars() or
                androidx.core.view.WindowInsetsCompat.Type.displayCutout() or
                androidx.core.view.WindowInsetsCompat.Type.mandatorySystemGestures()
        val safe =
            androidx.core.view.ViewCompat.getRootWindowInsets(root)
                ?.getInsetsIgnoringVisibility(bars) ?: androidx.core.graphics.Insets.NONE
        val w = (screenSize(true) - size).coerceAtLeast(0)
        val h = (screenSize(false) - totalHeight).coerceAtLeast(0)
        val left = (safe.left + 20).coerceAtMost(w)
        val top = maxOf(dp(32), safe.top + 20).coerceAtMost(h)
        return android.graphics.Rect(
            left,
            top,
            (w - safe.right - 20).coerceAtLeast(left),
            (h - maxOf(dp(32), safe.bottom + 20)).coerceAtLeast(top),
        )
    }

    private fun position(animated: Boolean) {
        if (disposed) return
        snap?.cancel()
        val rect = bounds()
        val x = (if (right) rect.right else rect.left).toFloat()
        val y = rect.top + rect.height() * heightFraction
        if (!animated) {
            move(x, y)
            return
        }
        val start = px
        val top = py
        snap =
            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 250
                interpolator = DecelerateInterpolator(2f)
                addUpdateListener {
                    val v = it.animatedFraction
                    move(start + (x - start) * v, top + (y - top) * v)
                }
                start()
            }
    }

    // Route the entire gesture to the original target, even after leaving the pill.
    // A second finger must never turn a cancelled hold into a menu drag.
    private fun handleCtrl(e: MotionEvent): Boolean {
        if (ctrl == null) return false
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            releaseCtrl()
            ctrlPointer = if (e.y >= size) e.getPointerId(0) else -1
            if (ctrlPointer == -1) return false
            if (!disposed && !opened && !closing) {
                if (snap?.isRunning == true) position(false)
                button.removeCallbacks(fade)
                button.animate().cancel()
                button.scaleX = 1f
                button.scaleY = 1f
                button.alpha = 1f
                ctrlHeld = true
                ctrl(true)
            }
        }
        if (ctrlPointer == -1) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                ctrlPointer = -1
                releaseCtrl()
            }
            MotionEvent.ACTION_POINTER_UP ->
                if (e.getPointerId(e.actionIndex) == ctrlPointer) releaseCtrl()
            MotionEvent.ACTION_MOVE -> {
                val i = e.findPointerIndex(ctrlPointer)
                if (i < 0 || e.getX(i) !in -slop.toFloat()..(size + slop).toFloat() ||
                    e.getY(i) !in (size - slop).toFloat()..(totalHeight + slop).toFloat()
                ) releaseCtrl()
            }
        }
        return true
    }

    fun releaseCtrl() {
        if (!ctrlHeld) return
        ctrlHeld = false
        ctrl?.invoke(false)
        if (!disposed) rest()
    }

    private fun track(e: MotionEvent) {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                snap?.cancel()
                button.removeCallbacks(fade)
                button.animate().cancel()
                button.animate().scaleX(.88f).scaleY(.88f).alpha(1f).setDuration(95).start()
                dragging = false
                startX = e.rawX
                startY = e.rawY
                x0 = px
                y0 = py
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.rawX - startX
                val dy = e.rawY - startY
                if (hypot(dx, dy) > slop) dragging = true
                if (dragging) {
                    val rect = bounds()
                    move(
                        (x0 + dx).coerceIn(rect.left.toFloat(), rect.right.toFloat()),
                        (y0 + dy).coerceIn(rect.top.toFloat(), rect.bottom.toFloat()),
                    )
                }
            }
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> {
                if (dragging && e.actionMasked == MotionEvent.ACTION_UP) {
                    right = px + size / 2 >= screenSize(true) / 2
                    val rect = bounds()
                    if (rect.height() > 0)
                        heightFraction = ((py - rect.top) / rect.height()).coerceIn(0f, 1f)
                    prefs
                        .edit()
                        .putBoolean("right", right)
                        .putFloat("height", heightFraction)
                        .apply()
                }
                if (dragging) position(true)
                dragging = false
                button.animate().scaleX(1f).scaleY(1f).setDuration(160).start()
                rest()
            }
        }
    }

    fun back() {
        releaseCtrl()
        if (disposed || closing) return
        when {
            confirming -> confirming = false
            page != 0 && shade.visibility == View.VISIBLE -> {
                viewport.save()
                page = 0
            }
            shade.visibility == View.VISIBLE -> close()
            guard -> show()
            else -> escape()
        }
    }

    private fun close() {
        if (closing || disposed) return
        viewport.save()
        closing = true
        shade.animate().cancel()
        shade
            .animate()
            .alpha(0f)
            .setUpdateListener { reveal = shade.alpha }
            .setInterpolator(android.view.animation.AccelerateInterpolator(1.3f))
            .setDuration(195)
            .withEndAction {
                if (!disposed) {
                    menu?.dismiss()
                    opened = false
                    shade.visibility = View.GONE
                    position(false)
                    button.visibility = View.VISIBLE
                    button.alpha = 1f
                    button.scaleX = 1f
                    button.scaleY = 1f
                    closing = false
                    confirming = false
                    rest()
                }
            }
            .start()
    }

    private fun show() {
        releaseCtrl()
        if (disposed || closing || !root.isAttachedToWindow || shade.visibility == View.VISIBLE)
            return
        button.removeCallbacks(fade)
        button.animate().cancel()
        button.visibility = View.INVISIBLE
        confirming = false
        page = 0
        mode = selectedMode()
        if (shade.childCount == 0) {
            shade.render(dark) {
                if (opened)
                    ControlMenu(
                        engine,
                        confirming,
                        ::close,
                        view = viewport,
                        reveal = { reveal },
                        page = page,
                        go = { page = it },
                        key = { code ->
                            if (!closing) {
                                close()
                                for (action in 0..1) activity?.dispatchKeyEvent(
                                    android.view.KeyEvent(action, code)
                                )
                            }
                        },
                        mode = mode,
                        nativeBar =
                            if (activity is Kirikiroid139Activity)
                                ({
                                    if (!closing) {
                                        close()
                                        activity.toggleNativeToolbar()
                                    }
                                })
                            else null,
                        barShown =
                            (activity as? Kirikiroid139Activity)?.nativeToolbarEnabled() == true,
                        quality = if (activity is Kirikiroid139Activity) null else ::quality,
                        ask = { if (!closing) confirming = true },
                        escape = {
                            if (!closing && !confirming) {
                                close()
                                escape()
                            }
                        },
                        exit = {
                            if (!disposed && confirming && !closing) {
                                closing = true
                                exit()
                            }
                        },
                    )
            }
        }
        reveal = 0f
        shade.alpha = 0f
        opened = true
        shade.visibility = View.VISIBLE
        if (menu != null && !menu.isShowing)
            menu.showAtLocation(root, Gravity.TOP or Gravity.LEFT, 0, 0)
        shade
            .animate()
            .alpha(1f)
            .setUpdateListener { reveal = shade.alpha }
            .withEndAction { reveal = 1f }
            .setInterpolator(DecelerateInterpolator(2f))
            .setDuration(255)
            .start()
    }
}
