package com.bellatrixos.theme

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/** GL constants and buffers of [BellatrixWallpaperService]. */
internal object WallpaperShaders {
    const val TAG = "RunaFormaWallpaper"

    /** Every GPU can hold a texture this big. */
    const val MAX_TEXTURE = 4096

    /** The whole texture, corners in the order bottom left, bottom right, top left, top right (image top is v = 0). */
    val FULL = floatArrayOf(0f, 1f, 1f, 1f, 0f, 0f, 1f, 0f)

    const val VERTEX =
        "attribute vec4 aPos;\n" +
            "attribute vec2 aTex;\n" +
            "uniform mat4 uTex;\n" +
            "varying vec2 vTex;\n" +
            "void main() {\n" +
            "  gl_Position = aPos;\n" +
            "  vTex = (uTex * vec4(aTex, 0.0, 1.0)).xy;\n" +
            "}\n"

    const val FRAGMENT_2D =
        "precision mediump float;\n" +
            "varying vec2 vTex;\n" +
            "uniform sampler2D uSampler;\n" +
            "void main() {\n" +
            "  gl_FragColor = texture2D(uSampler, vTex);\n" +
            "}\n"

    const val FRAGMENT_OES =
        "#extension GL_OES_EGL_image_external : require\n" +
            "precision mediump float;\n" +
            "varying vec2 vTex;\n" +
            "uniform samplerExternalOES uSampler;\n" +
            "void main() {\n" +
            "  gl_FragColor = texture2D(uSampler, vTex);\n" +
            "}\n"

    fun floatBuffer(values: FloatArray): FloatBuffer =
        ByteBuffer
            .allocateDirect(values.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(values)
                position(0)
            }
}
