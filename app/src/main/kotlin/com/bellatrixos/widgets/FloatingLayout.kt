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

class FloatingLayout @JvmOverloads constructor(c: Context, a: AttributeSet? = null) :
    FrameLayout(c, a) {
    fun interface OnAppFocusListener { fun a() }
    fun interface OnWindowTapListener { fun c() }

    companion object { const val M: Int = 0 }

    @JvmField val A: Float
    @JvmField var B: Boolean = true
    @JvmField var C: OnAppFocusListener? = null
    @JvmField var D: OnWindowTapListener? = null
    @JvmField val E: Int
    private var borderColor: Int
    @JvmField val F: Int
    @JvmField val G: Int
    @JvmField val H: android.graphics.drawable.GradientDrawable
    @JvmField val I: android.graphics.drawable.GradientDrawable
    @JvmField var J: View? = null
    @JvmField var K: Runnable? = null
    @JvmField var L: Boolean = false
    @JvmField val u: Paint = Paint(2)
    @JvmField var v: Float = 0f
    @JvmField var w: Float = 0f
    @JvmField var x: Float = 0f
    @JvmField var y: Float = 0f
    @JvmField var z: Float = 0f

    init {
        if (com.bellatrixos.variables.Global.b) setWillNotDraw(false)
        u.alpha = if (com.bellatrixos.variables.Global.f4839f) 11 else 18
        A = c.resources.getDimension(com.bellatrixos.R.dimen.ui_38dp)
        isClickable = true
        val border = androidx.core.content.ContextCompat.getDrawable(c, com.bellatrixos.R.drawable.app_dialog_border)
        I = (border as? android.graphics.drawable.GradientDrawable)?.mutate() as? android.graphics.drawable.GradientDrawable
            ?: android.graphics.drawable.GradientDrawable().also { it.setColor(0) }
        H = (background?.mutate() as? android.graphics.drawable.GradientDrawable)
            ?: (androidx.core.content.ContextCompat.getDrawable(c, com.bellatrixos.R.drawable.app_dialog_bg)?.mutate()
                as? android.graphics.drawable.GradientDrawable
                ?: android.graphics.drawable.GradientDrawable()).also { background = it }
        background = H
        foreground = I
        E = androidx.core.content.ContextCompat.getColor(c, com.bellatrixos.R.color.app_dialog_border_app)
        borderColor = E
        F = c.resources.getDimensionPixelSize(com.bellatrixos.R.dimen.ui_10dp)
        G = c.resources.getDimensionPixelSize(com.bellatrixos.R.dimen.ui_1dp)
        com.bellatrixos.theme.AccentTheme.applyWindow(this)
    }

    fun applyThemeColors(fill: Int, border: Int) {
        H.setColor(fill)
        borderColor = border
        if (I.strokeWidthIsActive(this)) {
            I.setStroke(G, borderColor)
        }
        invalidate()
    }

    private fun android.graphics.drawable.GradientDrawable.strokeWidthIsActive(view: View): Boolean =
        !(view.resources.configuration.orientation == 1 && H.cornerRadius > 0f)

    fun a() {
        val bitmap = com.bellatrixos.windows.blur.UIBlurImage.f4886a ?: return
        v = maxOf(
            com.bellatrixos.windows.WindowSize.f4871a.toFloat() / bitmap.width,
            com.bellatrixos.windows.WindowSize.b.toFloat() / bitmap.height
        )
        w = bitmap.width * v
        x = bitmap.height * v
    }

    override fun dispatchDraw(canvas: Canvas) {
        val bitmap = com.bellatrixos.windows.blur.UIBlurImage.f4886a
        if (bitmap != null) {
            canvas.save()
            canvas.translate(
                (com.bellatrixos.windows.WindowSize.f4871a - w) * 0.5f - y,
                (com.bellatrixos.windows.WindowSize.m - x) * 0.5f - z
            )
            canvas.scale(v, v)
            canvas.drawBitmap(bitmap, 0f, 0f, u)
            canvas.restore()
        }
        super.dispatchDraw(canvas)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        // Any press restores focus, including the titlebar band. Limiting this to
        // the content area left an unfocused window unable to be dragged or resized.
        if (!B && event.action == MotionEvent.ACTION_DOWN) C?.a()
        if (event.action == MotionEvent.ACTION_DOWN) D?.c()
        return super.dispatchTouchEvent(event)
    }

    fun getDragHandle(): View? = J

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        super.onGenericMotionEvent(event)
        return true
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        a()
    }

    fun setBgStyle(style: Int) {
        if (style == 0 && com.bellatrixos.variables.Global.f4836a == 1) {
            H.cornerRadius = F.toFloat()
            I.setStroke(G, 0)
        } else {
            H.cornerRadius = 0f
            I.setStroke(G, borderColor)
        }
        invalidate()
    }

    fun setBlurEnabled(enabled: Boolean) {
        setWillNotDraw(!enabled)
        if (enabled) a()
        invalidate()
    }

    fun setFocusState(focused: Boolean) { B = focused }
    fun setOnFocusListener(listener: OnAppFocusListener?) { C = listener }
    fun setOnWindowTapListener(listener: OnWindowTapListener?) { D = listener }
}
