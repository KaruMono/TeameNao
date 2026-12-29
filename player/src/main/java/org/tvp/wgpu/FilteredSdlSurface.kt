package org.tvp.wgpu

import android.content.Context
import android.view.Surface
import android.view.SurfaceHolder
import org.libsdl.app.SDLSurface

/** SDL asks getNativeSurface() from its native thread at window creation. */
internal class FilteredSdlSurface(context: Context, mode: String?) : SDLSurface(context) {
    private val output = GameOutput(context, frameStrength(mode), ::restore)

    fun changeStrength(value: Float) = output.changeStrength(value)

    private var format = 0
    private var lastWidth = 0
    private var lastHeight = 0

    override fun getNativeSurface(): Surface = output.input ?: super.getNativeSurface()

    override fun surfaceCreated(holder: SurfaceHolder) {
        output.created(holder)
        super.surfaceCreated(holder)
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        this.format = format
        lastWidth = width
        lastHeight = height
        output.changed(width, height)
        super.surfaceChanged(holder, format, width, height)
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        try {
            super.surfaceDestroyed(holder)
        } finally {
            output.destroyed()
        }
    }

    private fun restore() {
        if (!holder.surface.isValid || !isAttachedToWindow) return
        surfaceDestroyed(holder)
        surfaceCreated(holder)
        if (lastWidth > 0 && lastHeight > 0)
            super.surfaceChanged(holder, format, lastWidth, lastHeight)
    }
}
