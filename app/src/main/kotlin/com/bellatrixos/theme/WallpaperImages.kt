package com.bellatrixos.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.media.MediaMetadataRetriever
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import com.bellatrixos.theme.WallpaperShaders.MAX_TEXTURE
import com.bellatrixos.theme.WallpaperShaders.TAG
import com.bellatrixos.ui.decodeAnimated
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Decodes the wallpaper's picture files: stills, animated drawables and a video's poster frame. */
internal class WallpaperImages(
    private val context: Context,
) {
    /** The first frame of a video, scaled like [decodeStill], or null when this phone can't read one. */
    fun posterFrame(file: File): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.path)
            val frame = retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return null
            val screen = context.resources.displayMetrics
            val side = max(screen.widthPixels, screen.heightPixels) * 3 / 4
            val scale = min(min(1f, side.toFloat() / min(frame.width, frame.height)), MAX_TEXTURE.toFloat() / max(frame.width, frame.height))
            val sized =
                if (scale < 1f) {
                    Bitmap.createScaledBitmap(frame, (frame.width * scale).roundToInt().coerceAtLeast(1), (frame.height * scale).roundToInt().coerceAtLeast(1), true)
                } else {
                    frame
                }
            if (sized.config == Bitmap.Config.HARDWARE) sized.copy(Bitmap.Config.ARGB_8888, false) else sized
        } catch (e: Exception) {
            Log.w(TAG, "no first frame for the video", e)
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    /** Animated decode stays behind the version guard, so the engine never carries an API-28 field type. */
    @RequiresApi(Build.VERSION_CODES.P)
    fun decodeAnimatedDrawable(file: File): Drawable? = decodeAnimated(file, context)

    /** Only called with the same API-28 guard as [decodeAnimatedDrawable]. */
    @RequiresApi(Build.VERSION_CODES.P)
    fun setAnimatedRepeat(drawable: Drawable) {
        if (drawable is AnimatedImageDrawable) drawable.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
    }

    /** A still image as a software bitmap (GL can't read a hardware one), covering the screen with room to slide. */
    fun decodeStill(file: File): Bitmap? {
        val screen = context.resources.displayMetrics
        val side = max(screen.widthPixels, screen.heightPixels) * 3 / 4
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val decoded = decodeStillApi28(file, side)
            if (decoded != null) return decoded
        }
        // API 23-27, or a format ImageDecoder couldn't read: BitmapFactory with the same target size.
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w <= 0 || h <= 0) return null
        val scale = min(min(1f, side.toFloat() / min(w, h)), MAX_TEXTURE.toFloat() / max(w, h))
        val options =
            BitmapFactory.Options().apply {
                inSampleSize = max(1, (1f / scale).toInt())
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
        val decoded = BitmapFactory.decodeFile(file.path, options) ?: return null
        val targetW = (w * scale).roundToInt().coerceAtLeast(1)
        val targetH = (h * scale).roundToInt().coerceAtLeast(1)
        return if (decoded.width > targetW || decoded.height > targetH) {
            val sized = Bitmap.createScaledBitmap(decoded, targetW, targetH, true)
            if (sized !== decoded) decoded.recycle()
            sized
        } else {
            decoded
        }
    }

    /** API-28-only still decoder, called only with a version guard. */
    @RequiresApi(Build.VERSION_CODES.P)
    private fun decodeStillApi28(
        file: File,
        side: Int,
    ): Bitmap? =
        runCatching {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
                val (w, h) = info.size.width to info.size.height
                val scale = min(min(1f, side.toFloat() / min(w, h)), MAX_TEXTURE.toFloat() / max(w, h))
                if (scale < 1f) decoder.setTargetSize((w * scale).roundToInt().coerceAtLeast(1), (h * scale).roundToInt().coerceAtLeast(1))
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }.getOrNull()

}
