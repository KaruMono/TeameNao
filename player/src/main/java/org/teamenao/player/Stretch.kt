// Modified 2026-12-29: Moved to org.teamenao.player.
package org.teamenao.player

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*

@Composable
internal fun rememberHeaderPull(): HeaderPull {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    return remember(density, scope) { HeaderPull(scope, with(density) { 180.dp.toPx() }) }
}

internal class HeaderPull(private val scope: CoroutineScope, private val limit: Float) :
    NestedScrollConnection {
    var distance by mutableFloatStateOf(0f)
        private set

    private var release: Job? = null
    val extra: Dp
        @Composable get() = with(LocalDensity.current) { distance.toDp() }

    val container = Modifier.nestedScroll(this)
    val zoom =
        Modifier.graphicsLayer {
            val factor = 1f + distance / limit * .42f
            scaleX = factor
            scaleY = factor
        }

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput || distance <= 0 || available.y >= 0)
            return Offset.Zero
        release?.cancel()
        val taken = maxOf(available.y, -distance)
        distance += taken
        return Offset(0f, taken)
    }

    override fun onPostScroll(
        consumed: Offset,
        available: Offset,
        source: NestedScrollSource,
    ): Offset {
        if (source != NestedScrollSource.UserInput || available.y <= 0) return Offset.Zero
        release?.cancel()
        distance = minOf(limit, distance + available.y * .52f * (1f - distance / limit))
        return Offset(0f, available.y)
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (distance <= 0) return Velocity.Zero
        release?.cancel()
        release =
            scope.launch {
                animate(
                    distance,
                    0f,
                    animationSpec = spring(dampingRatio = 1f, stiffness = 280f),
                ) { v, _ ->
                    distance = v.coerceAtLeast(0f)
                }
            }
        return Velocity(0f, available.y)
    }
}
