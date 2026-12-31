package com.bellatrixos.theme

import com.bellatrixos.theme.WallpaperShaders.TAG
import com.bellatrixos.theme.WallpaperShaders.MAX_TEXTURE
import com.bellatrixos.theme.WallpaperShaders.FULL
import com.bellatrixos.theme.WallpaperShaders.VERTEX
import com.bellatrixos.theme.WallpaperShaders.FRAGMENT_2D
import com.bellatrixos.theme.WallpaperShaders.FRAGMENT_OES
import com.bellatrixos.theme.WallpaperShaders.floatBuffer
import android.app.WallpaperColors
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.SurfaceTexture
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import android.opengl.Matrix
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.service.wallpaper.WallpaperService
import android.util.Log
import android.view.Surface
import android.view.SurfaceHolder
import androidx.annotation.RequiresApi
import com.bellatrixos.ui.decodeAnimated
import com.bellatrixos.ui.wallpaperCrop
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** GLES helpers for the wallpaper engine: shaders, textures and the quad draw. */
private fun compile(
    type: Int,
    source: String,
): Int {
    val shader = GLES20.glCreateShader(type)
    GLES20.glShaderSource(shader, source)
    GLES20.glCompileShader(shader)
    return shader
}

internal fun buildProgram(fragment: String): Int {
    val program = GLES20.glCreateProgram()
    GLES20.glAttachShader(program, compile(GLES20.GL_VERTEX_SHADER, VERTEX))
    GLES20.glAttachShader(program, compile(GLES20.GL_FRAGMENT_SHADER, fragment))
    GLES20.glLinkProgram(program)
    val linked = IntArray(1)
    GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linked, 0)
    if (linked[0] == 0) {
        Log.w(TAG, "shader link failed: " + GLES20.glGetProgramInfoLog(program))
        GLES20.glDeleteProgram(program)
        return 0
    }
    return program
}

internal fun deleteTexture(id: Int) {
    if (id != 0) GLES20.glDeleteTextures(1, intArrayOf(id), 0)
}

internal fun newTexture(target: Int): Int {
    val id = IntArray(1)
    GLES20.glGenTextures(1, id, 0)
    GLES20.glBindTexture(target, id[0])
    GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
    GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
    GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
    GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
    return id[0]
}

/** [uv] holds the texture position of the quad's corners: bottom left, bottom right, top left, top right. */
internal fun BellatrixWallpaperService.BellatrixEngine.drawQuad(
    program: Int,
    target: Int,
    texture: Int,
    uv: FloatArray,
    matrix: FloatArray,
) {
    if (program == 0) return
    GLES20.glUseProgram(program)
    val aPos = GLES20.glGetAttribLocation(program, "aPos")
    val aTex = GLES20.glGetAttribLocation(program, "aTex")
    quadTex.clear()
    quadTex.put(uv)
    quadTex.position(0)
    quadPos.position(0)
    GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 0, quadPos)
    GLES20.glEnableVertexAttribArray(aPos)
    GLES20.glVertexAttribPointer(aTex, 2, GLES20.GL_FLOAT, false, 0, quadTex)
    GLES20.glEnableVertexAttribArray(aTex)
    GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "uTex"), 1, false, matrix, 0)
    GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
    GLES20.glBindTexture(target, texture)
    GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uSampler"), 0)
    GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    GLES20.glDisableVertexAttribArray(aPos)
    GLES20.glDisableVertexAttribArray(aTex)
}

/** Lets go of the player, the textures and EGL, so the surface is free; the background itself is kept to start again. */
internal fun BellatrixWallpaperService.BellatrixEngine.releaseGl() {
    releasePlayer()
    animated?.let { if (it is Animatable) it.stop() }
    if (ready && display != EGL14.EGL_NO_DISPLAY) {
        deleteTexture(stillTex)
        deleteTexture(gifTex)
        if (program2d != 0) GLES20.glDeleteProgram(program2d)
        if (programOes != 0) GLES20.glDeleteProgram(programOes)
    }
    stillTex = 0
    gifTex = 0
    program2d = 0
    programOes = 0
    gifBitmap = null
    gifCanvas = null
    gifUploaded = false
    if (display != EGL14.EGL_NO_DISPLAY) {
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, eglSurface)
        if (eglContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, eglContext)
        EGL14.eglTerminate(display)
    }
    display = EGL14.EGL_NO_DISPLAY
    eglContext = EGL14.EGL_NO_CONTEXT
    eglSurface = EGL14.EGL_NO_SURFACE
    boundSurface = null
    ready = false
}

internal fun BellatrixWallpaperService.BellatrixEngine.createEgl(surface: Surface): Boolean {
    val d = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    if (d == EGL14.EGL_NO_DISPLAY) return false
    val version = IntArray(2)
    if (!EGL14.eglInitialize(d, version, 0, version, 1)) return false
    display = d
    val wanted =
        intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_NONE,
        )
    val configs = arrayOfNulls<EGLConfig>(1)
    val count = IntArray(1)
    if (!EGL14.eglChooseConfig(d, wanted, 0, configs, 0, 1, count, 0) || count[0] < 1) return false
    val config = configs[0] ?: return false
    eglContext = EGL14.eglCreateContext(d, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
    if (eglContext == EGL14.EGL_NO_CONTEXT) return false
    eglSurface = EGL14.eglCreateWindowSurface(d, config, surface, intArrayOf(EGL14.EGL_NONE), 0)
    if (eglSurface == EGL14.EGL_NO_SURFACE) return false
    return EGL14.eglMakeCurrent(d, eglSurface, eglSurface, eglContext)
}
