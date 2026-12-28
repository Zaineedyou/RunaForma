package com.bellatrixos.widgets

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.widget.*
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bellatrixos.context_menu.UIContextMenu
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

class UISplashLayout @JvmOverloads constructor(c: Context, a: AttributeSet? = null) :
    FrameLayout(c, a) {
    companion object { const val u: Int = 0 }

    init {
        android.view.LayoutInflater.from(c).inflate(com.bellatrixos.R.layout.ui_splash_layout, this, true)
        a?.let {
            val array = c.obtainStyledAttributes(it, com.bellatrixos.R.styleable.l)
            array.getDrawable(0)?.let { drawable ->
                findViewById<ImageView>(com.bellatrixos.R.id.splash_image)?.setImageDrawable(drawable)
            }
            array.recycle()
        }
    }

    /** Animasi hilang hanya saat tidak ada saved state (`a(Bundle)`). */
    fun a(bundle: Bundle?) {
        if (bundle == null) fadeOut()
    }

    fun fadeOut() {
        animate().alpha(0f).scaleX(0.98f).scaleY(0.98f).setDuration(220L).withEndAction { alpha = 0f }.start()
    }
}
