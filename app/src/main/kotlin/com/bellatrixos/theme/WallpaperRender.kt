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

internal fun BellatrixWallpaperService.BellatrixEngine.render() {
    if (!ready || width <= 0 || height <= 0) return
    val bg = color("background", Color.BLACK)
    GLES20.glViewport(0, 0, width, height)
    GLES20.glClearColor(Color.red(bg) / 255f, Color.green(bg) / 255f, Color.blue(bg) / 255f, 1f)
    GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
    val picture = still
    when {
        video != null && videoFrame && videoTex != 0 -> drawVideo()
        animated != null && gifTex != 0 && gifUploaded -> drawQuad(program2d, GLES20.GL_TEXTURE_2D, gifTex, FULL, identity)
        picture != null && stillTex != 0 && !picture.isRecycled -> {
            val src = wallpaperCrop(picture.width, picture.height, width, height, xOffset)
            val l = src.left / picture.width.toFloat()
            val r = src.right / picture.width.toFloat()
            val t = src.top / picture.height.toFloat()
            val b = src.bottom / picture.height.toFloat()
            drawQuad(program2d, GLES20.GL_TEXTURE_2D, stillTex, floatArrayOf(l, b, r, b, l, t, r, t), identity)
        }
    }
    if (!EGL14.eglSwapBuffers(display, eglSurface)) Log.w(TAG, "swap failed: 0x" + Integer.toHexString(EGL14.eglGetError()))
}

/** The video fills the screen from its center, like a still one. */
internal fun BellatrixWallpaperService.BellatrixEngine.drawVideo() {
    var u0 = 0f
    var u1 = 1f
    var v0 = 0f
    var v1 = 1f
    if (videoWidth > 0 && videoHeight > 0) {
        val videoRatio = videoWidth.toFloat() / videoHeight
        val screenRatio = width.toFloat() / height
        if (videoRatio > screenRatio) {
            val f = screenRatio / videoRatio
            u0 = (1f - f) / 2f
            u1 = u0 + f
        } else {
            val f = videoRatio / screenRatio
            v0 = (1f - f) / 2f
            v1 = v0 + f
        }
    }
    drawQuad(programOes, GLES11Ext.GL_TEXTURE_EXTERNAL_OES, videoTex, floatArrayOf(u0, v0, u1, v0, u0, v1, u1, v1), videoMatrix)
}

/** Draws the GIF's current frame, covering the screen from its center, into [gifBitmap] and uploads that. */
internal fun BellatrixWallpaperService.BellatrixEngine.drawGifFrame() {
    val gif = animated ?: return
    if (!ready || width <= 0 || height <= 0 || gif.intrinsicWidth <= 0 || gif.intrinsicHeight <= 0) return
    var bmp = gifBitmap
    var canvas = gifCanvas
    if (bmp == null || canvas == null) {
        bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        canvas = Canvas(bmp)
        gifBitmap = bmp
        gifCanvas = canvas
        gifUploaded = false
    }
    bmp.eraseColor(color("background", Color.BLACK))
    val scale = max(width.toFloat() / gif.intrinsicWidth, height.toFloat() / gif.intrinsicHeight)
    val w = (gif.intrinsicWidth * scale).roundToInt()
    val h = (gif.intrinsicHeight * scale).roundToInt()
    val left = (width - w) / 2
    val top = (height - h) / 2
    gif.setBounds(left, top, left + w, top + h)
    gif.draw(canvas)
    if (gifTex == 0) gifTex = newTexture(GLES20.GL_TEXTURE_2D)
    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, gifTex)
    if (gifUploaded) {
        GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, bmp)
    } else {
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
        gifUploaded = true
    }
}

internal fun BellatrixWallpaperService.BellatrixEngine.color(
    key: String,
    fallback: Int,
): Int = colors[key]?.let { runCatching { Color.parseColor(it) }.getOrNull() } ?: fallback
