package org.tvp.wgpu

import android.content.res.AssetManager
import android.graphics.SurfaceTexture
import android.opengl.EGL14.*
import android.opengl.EGLConfig
import android.opengl.GLES11Ext.GL_TEXTURE_EXTERNAL_OES
import android.opengl.GLES30.*
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** One GL context per output generation. The engine owns input once attached. */
internal class FrameFilter
@JvmOverloads
constructor(
    private val assets: AssetManager,
    private val output: Surface,
    private var width: Int,
    private var height: Int,
    private var strength: Float,
    private val fallback: Runnable,
    private val ownsOutput: Boolean = true,
) : FilterSession {
    private val stream = SurfaceTexture(false).apply { setDefaultBufferSize(width, height) }
    override val input = Surface(stream)
    private val thread = HandlerThread("Anime4K-FrameFilter").apply { start() }
    private val queue = Handler(thread.looper)
    private var display = EGL_NO_DISPLAY
    private var context = EGL_NO_CONTEXT
    private var window = EGL_NO_SURFACE
    private val textures = IntArray(4)
    private val targets = IntArray(3)
    private val programs = IntArray(5)
    private val matrix = FloatArray(16)
    @Volatile private var closed = false
    @Volatile private var failed = false
    private var released = false

    override fun start() {
        queue.post { guarded { initialize() } }
        stream.setOnFrameAvailableListener({ guarded { draw() } }, queue)
    }

    private inline fun guarded(action: () -> Unit) {
        if (closed || failed) return
        try {
            action()
        } catch (e: Exception) {
            failed = true
            Log.w("Anime4K", "Frame processing unavailable", e)
            if (!ownsOutput) releaseGl()
            fallback.run()
        }
    }

    private fun source(name: String) =
        assets.open("anime4k/$name").bufferedReader().use { it.readText() }

    private fun shader(type: Int, file: String): Int {
        val id = glCreateShader(type)
        glShaderSource(id, source(file))
        glCompileShader(id)
        val ok = IntArray(1)
        glGetShaderiv(id, GL_COMPILE_STATUS, ok, 0)
        check(ok[0] != 0) { file + " " + glGetShaderInfoLog(id) }
        return id
    }

    private fun program(vertex: Int, file: String): Int {
        val id = glCreateProgram()
        val fragment = shader(GL_FRAGMENT_SHADER, file)
        glAttachShader(id, vertex)
        glAttachShader(id, fragment)
        glLinkProgram(id)
        glDeleteShader(fragment)
        val ok = IntArray(1)
        glGetProgramiv(id, GL_LINK_STATUS, ok, 0)
        check(ok[0] != 0) { glGetProgramInfoLog(id) }
        glUseProgram(id)
        glUniform1i(glGetUniformLocation(id, "original"), 1)
        glUniform1f(glGetUniformLocation(id, "strength"), strength)
        return id
    }

    private fun initialize() {
        display = eglGetDisplay(EGL_DEFAULT_DISPLAY)
        check(eglInitialize(display, IntArray(2), 0, IntArray(2), 0))
        val cfg = arrayOfNulls<EGLConfig>(1)
        val attrs =
            intArrayOf(
                EGL_SURFACE_TYPE,
                EGL_WINDOW_BIT,
                EGL_RENDERABLE_TYPE,
                0x40,
                EGL_RED_SIZE,
                8,
                EGL_GREEN_SIZE,
                8,
                EGL_BLUE_SIZE,
                8,
                EGL_ALPHA_SIZE,
                8,
                EGL_NONE,
            )
        check(eglChooseConfig(display, attrs, 0, cfg, 0, 1, IntArray(1), 0) && cfg[0] != null)
        context =
            eglCreateContext(
                display,
                cfg[0],
                EGL_NO_CONTEXT,
                intArrayOf(EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE),
                0,
            )
        check(context != EGL_NO_CONTEXT)
        window = eglCreateWindowSurface(display, cfg[0], output, intArrayOf(EGL_NONE), 0)
        check(window != EGL_NO_SURFACE && eglMakeCurrent(display, window, window, context))
        val vertex = shader(GL_VERTEX_SHADER, "screen.vert")
        programs[0] = program(vertex, "input.frag")
        for (i in 1..4) programs[i] = program(vertex, "restore${i-1}.frag")
        glDeleteShader(vertex)
        glGenTextures(4, textures, 0)
        stream.attachToGLContext(textures[0])
        allocateTargets()
    }

    // Keep the native window stable during an orientation or multi-window resize.
    override fun resize(w: Int, h: Int) {
        if (closed || failed || w <= 0 || h <= 0) return
        stream.setDefaultBufferSize(w, h)
        queue.post {
            guarded {
                if (width != w || height != h) {
                    width = w
                    height = h
                    glDeleteFramebuffers(3, targets, 0)
                    glDeleteTextures(3, textures, 1)
                    glGenTextures(3, textures, 1)
                    allocateTargets()
                }
            }
        }
    }

    private fun allocateTargets() {
        glActiveTexture(GL_TEXTURE0)
        glGenFramebuffers(3, targets, 0)
        for (i in 0..2) {
            glBindTexture(GL_TEXTURE_2D, textures[i + 1])
            glTexStorage2D(GL_TEXTURE_2D, 1, if (i == 0) GL_RGBA8 else GL_RGBA16F, width, height)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
            glBindFramebuffer(GL_FRAMEBUFFER, targets[i])
            glFramebufferTexture2D(
                GL_FRAMEBUFFER,
                GL_COLOR_ATTACHMENT0,
                GL_TEXTURE_2D,
                textures[i + 1],
                0,
            )
            check(glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE) {
                "unsupported framebuffer $i"
            }
        }
        glViewport(0, 0, width, height)
        check(glGetError() == GL_NO_ERROR)
    }

    private var hasFrame = false

    override fun changeStrength(value: Float) {
        queue.post {
            guarded {
                strength = value
                for (id in programs) {
                    glUseProgram(id)
                    glUniform1f(glGetUniformLocation(id, "strength"), value)
                }
                // Visual novels often keep a still frame until the next tap.
                if (hasFrame) present()
            }
        }
    }

    private fun draw() {
        glActiveTexture(GL_TEXTURE0)
        stream.updateTexImage()
        stream.getTransformMatrix(matrix)
        hasFrame = true
        present()
    }

    private fun present() {
        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_EXTERNAL_OES, textures[0])
        glBindFramebuffer(GL_FRAMEBUFFER, if (strength == 0f) 0 else targets[0])
        glUseProgram(programs[0])
        glUniformMatrix4fv(glGetUniformLocation(programs[0], "transform"), 1, false, matrix, 0)
        glDrawArrays(GL_TRIANGLES, 0, 3)
        if (strength == 0f) {
            check(glGetError() == GL_NO_ERROR && eglSwapBuffers(display, window))
            return
        }
        glActiveTexture(GL_TEXTURE1)
        glBindTexture(GL_TEXTURE_2D, textures[1])
        glActiveTexture(GL_TEXTURE0)
        var read = 0
        for (i in 1..4) {
            val write = if (i % 2 == 1) 1 else 2
            glBindFramebuffer(GL_FRAMEBUFFER, if (i == 4) 0 else targets[write])
            glUseProgram(programs[i])
            glBindTexture(GL_TEXTURE_2D, textures[read + 1])
            glDrawArrays(GL_TRIANGLES, 0, 3)
            read = write
        }
        check(glGetError() == GL_NO_ERROR && eglSwapBuffers(display, window)) {
            "frame presentation failed"
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        val detached = CountDownLatch(1)
        queue.post {
            try {
                releaseGl()
            } finally {
                detached.countDown()
                thread.quitSafely()
            }
        }
        // Finish presenting before returning the borrowed window to Android.
        if (!ownsOutput)
            try {
                if (!detached.await(500, TimeUnit.MILLISECONDS))
                    Log.w("Anime4K", "Surface detach timed out")
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
    }

    private fun releaseGl() {
        if (released) return
        released = true
        stream.setOnFrameAvailableListener(null)
        stream.release()
        if (display != EGL_NO_DISPLAY) {
            eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT)
            if (window != EGL_NO_SURFACE) eglDestroySurface(display, window)
            if (context != EGL_NO_CONTEXT) eglDestroyContext(display, context)
            eglTerminate(display)
            eglReleaseThread()
        }
        if (ownsOutput) output.release()
    }
}
