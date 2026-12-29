// Modified 2026-12-29: Moved to org.teamenao.player.
package org.teamenao.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.widget.FrameLayout
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.*
import androidx.savedstate.*
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.*

internal const val CONTROL_TONE = "org.teamenao.player.controlTone"

internal fun Context.gameActivity(): Activity? {
    var host = this
    while (host is ContextWrapper) {
        if (host is Activity) return host
        if (host.baseContext === host) break
        host = host.baseContext
    }
    return null
}

// SDL and NativeActivity do not supply Compose owners. Each popup gets its
// own lifecycle, including when a movie creates a temporary game window.
private class OverlayOwner : SavedStateRegistryOwner {
    override val lifecycle = LifecycleRegistry(this)
    private val state = SavedStateRegistryController.create(this)
    override val savedStateRegistry
        get() = state.savedStateRegistry

    init {
        state.performAttach()
        state.performRestore(null)
        lifecycle.currentState = Lifecycle.State.RESUMED
    }
}

internal open class ControlSurface(ctx: Context) : FrameLayout(ctx) {
    private var owner: OverlayOwner? = null
    private val content = ComposeView(ctx)

    fun render(dark: Boolean, body: @Composable () -> Unit) {
        val tone = ctxTone()
        content.setContent {
            MiuixTheme(
                colors =
                    if (dark) darkColorScheme(primary = tone, primaryVariant = tone)
                    else lightColorScheme(primary = tone, primaryVariant = tone)
            ) {
                body()
            }
        }
        addView(content, LayoutParams(-1, -1))
    }

    private fun ctxTone(): Color {
        val index = context.gameActivity()?.intent?.getIntExtra(CONTROL_TONE, 0) ?: 0
        return palette.getOrElse(index) { palette.first() }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val window = rootView
        if (findViewTreeLifecycleOwner() == null || findViewTreeSavedStateRegistryOwner() == null) {
            val local = OverlayOwner()
            owner = local
            setViewTreeLifecycleOwner(local)
            setViewTreeSavedStateRegistryOwner(local)
            // The window recomposer looks up the lifecycle on the popup decor.
            if (window.findViewTreeLifecycleOwner() == null) window.setViewTreeLifecycleOwner(local)
            if (window.findViewTreeSavedStateRegistryOwner() == null)
                window.setViewTreeSavedStateRegistryOwner(local)
        }
    }

    override fun onDetachedFromWindow() {
        val window = rootView
        super.onDetachedFromWindow()
        owner?.let { local ->
            if (window.findViewTreeLifecycleOwner() === local)
                window.setViewTreeLifecycleOwner(null)
            if (window.findViewTreeSavedStateRegistryOwner() === local)
                window.setViewTreeSavedStateRegistryOwner(null)
            setViewTreeLifecycleOwner(null)
            setViewTreeSavedStateRegistryOwner(null)
            local.lifecycle.currentState = Lifecycle.State.DESTROYED
        }
        owner = null
    }
}

@Composable
internal fun ControlBubble(hasCtrl: Boolean, held: Boolean, open: () -> Unit) {
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        IconButton(
            onClick = open,
            modifier = Modifier.fillMaxWidth().aspectRatio(1f).border(1.dp, Color.White.copy(.4f), CircleShape),
            backgroundColor = accent,
            cornerRadius = 31.dp,
        ) {
            Icon(Icons.Outlined.SportsEsports, "游戏菜单，可拖动", Modifier.size(27.dp), tint = Color.White)
        }
        if (hasCtrl) {
            val tint by animateColorAsState(
                if (held) accent else Color(0xD92A2831), tween(90), label = "CTRL 按压"
            )
            Box(
                Modifier.fillMaxWidth().weight(1f)
                    .semantics { contentDescription = "按住 CTRL 快进，松开停止" }
                    .padding(vertical = 7.dp)
                    .background(tint, CircleShape)
                    .border(1.dp, Color.White.copy(if (held) .9f else .45f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                androidx.compose.foundation.text.BasicText(
                    "CTRL",
                    style = TextStyle(
                        color = Color.White,
                        fontSize = with(LocalDensity.current) { 12.dp.toSp() },
                        fontWeight = FontWeight.Bold,
                    ),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun MenuButton(
    text: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    danger: Boolean = false,
    action: () -> Unit,
) {
    val tint =
        when {
            primary -> Color.White
            danger -> MiuixTheme.colorScheme.error
            else -> ink
        }
    Button(
        onClick = action,
        modifier = modifier,
        minWidth = 0.dp,
        minHeight = 46.dp,
        insideMargin = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
        colors =
            when {
                primary -> ButtonDefaults.buttonColorsPrimary()
                danger -> ButtonDefaults.buttonColors(color = tint.copy(.11f))
                else -> ButtonDefaults.buttonColors()
            },
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = tint)
        Spacer(Modifier.width(5.dp))
        T(text, 15, true, color = tint, center = true)
    }
}

@Composable
private fun ToolRow(
    label: String,
    icon: ImageVector,
    value: String = "",
    danger: Boolean = false,
    click: () -> Unit,
) {
    val color = if (danger) MiuixTheme.colorScheme.error else ink
    Row(
        Modifier.fillMaxWidth()
            .clickable(onClick = click)
            .heightIn(min = 46.dp)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(21.dp), tint = if (danger) color else accent)
        Spacer(Modifier.width(12.dp))
        T(label, 15, true, Modifier.weight(1f), color)
        if (value.isNotEmpty()) T(value, 13, color = hint)
        Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp), tint = hint)
    }
}

@Composable
internal fun ControlMenu(
    engine: String,
    confirm: Boolean,
    close: () -> Unit,
    ask: () -> Unit,
    escape: () -> Unit,
    exit: () -> Unit,
    mode: Int,
    quality: ((Int) -> Unit)?,
    reveal: () -> Float,
    view: GameViewport,
    page: Int,
    go: (Int) -> Unit,
    key: (Int) -> Unit,
    nativeBar: (() -> Unit)? = null,
    barShown: Boolean = false,
) {
    val gap = with(LocalDensity.current) { 20.toDp() }
    AnimatedContent(
        targetState = if (page == 1 || page == 2) page else 0,
        modifier = Modifier.fillMaxSize(),
        transitionSpec = {
            val drawerIn = fadeIn(tween(220)) + slideInHorizontally(tween(260)) { it / 4 }
            val drawerOut = fadeOut(tween(165)) + slideOutHorizontally(tween(210)) { it / 4 }
            val barIn = fadeIn(tween(190, 55)) + slideInVertically(tween(245)) { it / 7 }
            val barOut = fadeOut(tween(145)) + slideOutVertically(tween(180)) { it / 7 }
            if (targetState == 0) drawerIn togetherWith barOut else barIn togetherWith drawerOut
        },
        label = "游戏工具切换",
    ) { tool ->
        if (tool != 0) {
            AdjustGame(view, tool == 2, close)
        } else {
            BoxWithConstraints(
                Modifier.fillMaxSize()
                    .background(Color.Black.copy(.23f))
                    .clickable(interactionSource = null, indication = null, onClick = close)
                    .safeDrawingPadding()
                    .padding(gap),
                contentAlignment = Alignment.CenterEnd,
            ) {
                val w = minOf(322.dp, maxWidth * .86f)
                Box(
                    Modifier.width(w)
                        .fillMaxHeight()
                        .graphicsLayer { translationX = (size.width + 20f) * (1f - reveal()) }
                        .testTag("gameDrawer")
                        .clip(androidx.compose.foundation.shape.RoundedCornerShape(24.dp))
                        .background(if (ink.red < .5f) Color(0xfff5f5f7) else Color(0xff151516))
                        .clickable(interactionSource = null, indication = null) {}
                ) {
                    AnimatedContent(
                        targetState = if (confirm) 4 else if (page == 3) 3 else 0,
                        transitionSpec = {
                            val dir = if (targetState == 0) -1 else 1
                            (slideInHorizontally(tween(250)) { dir * it / 4 } +
                                fadeIn(tween(185, 50))) togetherWith
                                (slideOutHorizontally(tween(210)) { -dir * it / 5 } +
                                    fadeOut(tween(135)))
                        },
                        label = "侧栏页面",
                    ) { screen ->
                        Column(
                            Modifier.fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                Modifier.padding(start = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    Modifier.weight(1f),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    T(
                                        when {
                                            screen == 4 -> "退出游戏？"
                                            screen == 3 -> "快捷按键"
                                            else -> "游戏菜单"
                                        },
                                        19,
                                        true,
                                    )
                                    if (screen == 0) T(engine, 12, color = hint)
                                }
                                I(Icons.Outlined.Close, "关闭菜单", hint, close)
                            }
                            if (screen == 4) {
                                T(
                                    "未保存的进度会丢失，请先在游戏中存档。",
                                    15,
                                    m = Modifier.padding(10.dp),
                                    color = hint,
                                )
                                MenuButton(
                                    "继续游戏",
                                    Icons.Outlined.PlayArrow,
                                    Modifier.fillMaxWidth(),
                                    primary = true,
                                    action = close,
                                )
                                MenuButton(
                                    "确认退出",
                                    Icons.Outlined.PowerSettingsNew,
                                    Modifier.fillMaxWidth(),
                                    danger = true,
                                    action = exit,
                                )
                            } else if (screen == 3) {
                                Card(insideMargin = PaddingValues(0.dp)) {
                                    listOf(
                                            "确认" to 66,
                                            "空格" to 62,
                                            "向上" to 19,
                                            "向下" to 20,
                                            "向左" to 21,
                                            "向右" to 22,
                                        )
                                        .forEach { (name, code) ->
                                            ToolRow(
                                                name,
                                                Icons.Outlined.Keyboard,
                                                android.view.KeyEvent.keyCodeToString(code)
                                                    .removePrefix("KEYCODE_")
                                                    .removePrefix("DPAD_"),
                                            ) {
                                                key(code)
                                            }
                                        }
                                }
                                MenuButton(
                                    "返回菜单",
                                    Icons.AutoMirrored.Outlined.Undo,
                                    Modifier.fillMaxWidth(),
                                ) {
                                    go(0)
                                }
                            } else {
                                Card(insideMargin = PaddingValues(0.dp)) {
                                    if (view.enabled)
                                        ToolRow(
                                            "画面调整",
                                            Icons.Outlined.AspectRatio,
                                            "${(view.pose.x*100).roundToInt()}%",
                                        ) {
                                            go(1)
                                        }
                                    if (view.pointer)
                                        ToolRow("虚拟鼠标", Icons.Outlined.Mouse) { go(2) }
                                    ToolRow("快捷按键", Icons.Outlined.Keyboard) { go(3) }
                                    if (nativeBar != null)
                                        ToolRow(
                                            if (barShown) "隐藏原生底栏" else "显示原生底栏",
                                            Icons.Outlined.Menu,
                                            click = nativeBar,
                                        )
                                }
                                if (quality != null)
                                    Card(
                                        insideMargin =
                                            PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                                    ) {
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            T("画质增强", 14, true, Modifier.weight(1.55f))
                                            qualityModes.forEachIndexed { i, label ->
                                                Button(
                                                    onClick = { quality(i) },
                                                    modifier = Modifier.weight(1f),
                                                    minWidth = 0.dp,
                                                    minHeight = 40.dp,
                                                    insideMargin = PaddingValues(0.dp),
                                                    colors =
                                                        if (mode == i)
                                                            ButtonDefaults.buttonColorsPrimary()
                                                        else ButtonDefaults.buttonColors(),
                                                ) {
                                                    T(
                                                        label,
                                                        14,
                                                        true,
                                                        color = if (mode == i) Color.White else ink,
                                                        center = true,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                Card(insideMargin = PaddingValues(0.dp)) {
                                    ToolRow(
                                        "游戏内返回",
                                        Icons.AutoMirrored.Outlined.Undo,
                                        click = escape,
                                    )
                                    ToolRow(
                                        "退出游戏",
                                        Icons.Outlined.PowerSettingsNew,
                                        danger = true,
                                        click = ask,
                                    )
                                }
                                MenuButton(
                                    "继续游戏",
                                    Icons.Outlined.PlayArrow,
                                    Modifier.fillMaxWidth(),
                                    primary = true,
                                    action = close,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AdjustGame(view: GameViewport, pointer: Boolean, done: () -> Unit) {
    var stretch by remember { mutableStateOf(view.pose.x != view.pose.y) }
    var cursor by remember { mutableStateOf(Offset.Unspecified) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    Box(
        Modifier.fillMaxSize()
            .onGloballyPositioned { origin = it.positionOnScreen() }
            .onSizeChanged { cursor = Offset(it.width / 2f, it.height / 2f) }
            .then(
                if (pointer)
                    Modifier.pointerInput(Unit) {
                            detectDragGestures { change, delta ->
                                change.consume()
                                cursor =
                                    Offset(
                                        (cursor.x + delta.x).coerceIn(0f, size.width - 1f),
                                        (cursor.y + delta.y).coerceIn(0f, size.height - 1f),
                                    )
                            }
                        }
                        .pointerInput(Unit) {
                            detectTapGestures {
                                val p = cursor + origin
                                view.tap(p.x, p.y)
                            }
                        }
                else
                    Modifier.pointerInput(Unit) {
                        detectTransformGestures { center, pan, zoom, _ ->
                            val w = size.width.toFloat()
                            val h = size.height.toFloat()
                            view.set(
                                view.pose.change(
                                    zoom,
                                    pan.x / w,
                                    pan.y / h,
                                    center.x / w - .5f,
                                    center.y / h - .5f,
                                    view.limit,
                                )
                            )
                        }
                    }
            )
    ) {
        if (pointer && cursor.isSpecified)
            Canvas(Modifier.fillMaxSize()) {
                drawCircle(
                    Color.Black,
                    14.dp.toPx(),
                    cursor,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(4.dp.toPx()),
                )
                drawCircle(
                    Color.White,
                    14.dp.toPx(),
                    cursor,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()),
                )
                drawCircle(Color.White, 3.dp.toPx(), cursor)
            }
        Column(
            Modifier.align(Alignment.BottomCenter)
                .safeDrawingPadding()
                .padding(with(LocalDensity.current) { 20.toDp() })
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(20.dp))
                .background(MiuixTheme.colorScheme.background)
                .clickable(interactionSource = null, indication = null) {}
                .padding(horizontal = 10.dp, vertical = 5.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            T(if (pointer) "滑动移动指针，轻触画面点击" else "双指缩放，单指移动", 12, color = hint)
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!pointer) {
                    val pose = view.pose
                    I(Icons.Outlined.Remove, "缩小") {
                        view.set(pose.change(1 / 1.1f, 0f, 0f, limit = view.limit))
                    }
                    T(
                        if (pose.x == pose.y) "${(pose.x*100).roundToInt()}%"
                        else "${(pose.x*100).roundToInt()} × ${(pose.y*100).roundToInt()}%",
                        14,
                        true,
                    )
                    I(Icons.Outlined.Add, "放大") {
                        view.set(pose.change(1.1f, 0f, 0f, limit = view.limit))
                    }
                    if (!view.native) {
                        T(
                            if (stretch) "拉伸" else "裁切",
                            14,
                            true,
                            Modifier.clickable {
                                    stretch = !stretch
                                    val m = maxOf(pose.x, pose.y)
                                    view.set(
                                        when {
                                            !stretch -> FramePose(m, m)
                                            view.width >= view.height -> FramePose(x = m)
                                            else -> FramePose(y = m)
                                        }
                                    )
                                }
                                .padding(10.dp),
                            accent,
                        )
                        listOf("16:9" to 16 / 9f, "4:3" to 4 / 3f).forEach { (label, ratio) ->
                            T(
                                label,
                                14,
                                true,
                                Modifier.clickable {
                                        val aspect =
                                            view.width.toFloat() / view.height.coerceAtLeast(1)
                                        val factor =
                                            maxOf(aspect / ratio, ratio / aspect)
                                                .coerceIn(1f, view.limit)
                                        view.set(
                                            when {
                                                !stretch -> FramePose(factor, factor)
                                                aspect > ratio -> FramePose(x = factor)
                                                else -> FramePose(y = factor)
                                            }
                                        )
                                    }
                                    .padding(10.dp),
                                accent,
                            )
                        }
                    }
                    I(Icons.Outlined.RestartAlt, "重置画面") {
                        stretch = false
                        view.set(FramePose())
                    }
                }
                MenuButton("完成", Icons.Outlined.Check, primary = true, action = done)
            }
        }
    }
}
