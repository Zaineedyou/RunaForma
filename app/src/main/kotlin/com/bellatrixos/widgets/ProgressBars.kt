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

class UIProgressBarLinear @JvmOverloads constructor(c: Context, a: AttributeSet? = null) :
    View(c, a) {
    companion object { const val G: Int = 0 }

    @JvmField val A: Int
    @JvmField var B: Int
    @JvmField var C: Boolean
    @JvmField var D: Float = 0.0f
    @JvmField var E: Float = 0.0f
    @JvmField var F: android.animation.ValueAnimator? = null
    @JvmField val u: Paint = Paint(1)
    @JvmField val v: RectF = RectF()
    @JvmField var w: Int = 0
    @JvmField var x: Int = 0
    @JvmField val y: RectF = RectF()
    @JvmField val z: Path = Path()

    init {
        val array = c.obtainStyledAttributes(a, com.bellatrixos.R.styleable.b, 0, 0)
        A = array.getDimensionPixelSize(
            2,
            (c.resources.displayMetrics.density * 4.0f).toInt()
        )
        B = array.getColor(1, androidx.core.content.ContextCompat.getColor(c, com.bellatrixos.R.color.color_primary_default))
        C = array.getBoolean(0, false)
        array.recycle()
        b()
    }

    fun a() {
        if (F == null) {
            F = android.animation.ValueAnimator.ofFloat(0.0f, 1.0f).apply {
                duration = 2000L
                repeatCount = -1
                interpolator = android.view.animation.AccelerateDecelerateInterpolator()
                addUpdateListener(com.bellatrixos.widgets.ColorFadeAnimator(this@UIProgressBarLinear, 2))
            }
        }
        if (F?.isRunning != true) F?.start()
    }

    fun b() {
        u.color = B
        u.style = Paint.Style.FILL
        u.strokeWidth = A.toFloat()
        u.strokeCap = Paint.Cap.ROUND
    }

    fun getColor(): Int = B

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (C) postDelayed({ a() }, 600L)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        F?.cancel()
        F = null
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val count = canvas.save()
        canvas.clipPath(z)
        canvas.drawRoundRect(v, A / 2.0f, A / 2.0f, u)
        canvas.restoreToCount(count)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        w = measuredWidth
        x = measuredHeight
        setMeasuredDimension(w, x)
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        super.onSizeChanged(width, height, oldWidth, oldHeight)
        y.set(0.0f, 0.0f, width.toFloat(), height.toFloat())
        val radius = x / 2.0f
        z.reset()
        z.addRoundRect(y, radius, radius, Path.Direction.CW)
    }

    fun setAnimating(animating: Boolean) {
        if (C == animating) return
        C = animating
        if (animating) a() else F?.cancel()
    }

    fun setColor(color: Int) {
        B = color
        b()
        invalidate()
    }

    /** Fills the bar to [percent] (0 to 100) and stops the sliding; a negative [percent] goes back to sliding. */
    fun setProgress(percent: Int) {
        if (percent < 0) {
            setAnimating(true)
            return
        }
        C = false
        F?.cancel()
        v.set(0.0f, 0.0f, w * percent.coerceAtMost(100) / 100.0f, x.toFloat())
        invalidate()
    }
}

class UIProgressCircular @JvmOverloads constructor(c: Context, a: AttributeSet? = null) :
    View(c, a) {
    companion object { const val G: Int = 0 }

    @JvmField var A: Int = 0
    @JvmField val B: Int
    @JvmField val C: Int
    @JvmField var D: Float = 0.0f
    @JvmField var E: Float = 0.0f
    @JvmField var F: Float = -90.0f
    @JvmField val u: Paint = Paint(1)
    @JvmField var v: Int = 0
    @JvmField val w: RectF = RectF()
    @JvmField var x: Boolean = true
    @JvmField var y: android.animation.AnimatorSet? = null
    @JvmField var z: Int = 0

    init {
        val array = c.obtainStyledAttributes(a, com.bellatrixos.R.styleable.c, 0, 0)
        z = array.getDimensionPixelSize(1, (c.resources.displayMetrics.density * 4.0f).toInt())
        A = array.getColor(0, androidx.core.content.ContextCompat.getColor(c, com.bellatrixos.R.color.color_primary_default))
        B = 3600
        C = 2
        array.recycle()
        d()
    }

    fun a() {
        x = false
        visibility = View.VISIBLE
        y = android.animation.AnimatorSet()
        val set = y ?: return
        var previous: android.animation.AnimatorSet? = null
        for (i in 0 until C) {
            val f3 = ((C - 1) * 360.0f) / C + 15.0f
            val f4 = lerp(f3, 15.0f, i.toFloat())
            val v1 = android.animation.ValueAnimator.ofFloat(15.0f, f3).apply {
                duration = (B / C / 2).toLong()
                interpolator = android.view.animation.DecelerateInterpolator(1.0f)
                addUpdateListener { D = it.animatedValue as Float; invalidate() }
            }
            val v2 = android.animation.ValueAnimator.ofFloat(
                i * 1440.0f / C, (i + 0.5f) * 1440.0f / C
            ).apply {
                duration = (B / C / 2).toLong()
                interpolator = android.view.animation.LinearInterpolator()
                addUpdateListener { E = it.animatedValue as Float }
            }
            val v3 = android.animation.ValueAnimator.ofFloat(f4, f4 + f3 - 15.0f).apply {
                duration = (B / C / 2).toLong()
                interpolator = android.view.animation.DecelerateInterpolator(1.0f)
                addUpdateListener {
                    val value = it.animatedValue as Float
                    F = value
                    D = f3 - value + f4
                    invalidate()
                }
            }
            val v4 = android.animation.ValueAnimator.ofFloat(
                (i + 0.5f) * 1440.0f / C, (i + 1.0f) * 1440.0f / C
            ).apply {
                duration = (B / C / 2).toLong()
                interpolator = android.view.animation.LinearInterpolator()
                addUpdateListener { E = it.animatedValue as Float }
            }
            val inner = android.animation.AnimatorSet().apply {
                play(v1).with(v2)
                play(v3).with(v4).after(v2)
            }
            val builder = set.play(inner)
            previous?.let { builder.after(it) }
            previous = inner
        }
        set.addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationCancel(animation: android.animation.Animator) { x = true }
            override fun onAnimationEnd(animation: android.animation.Animator) {
                if (!x) a()
            }
        })
        set.start()
    }

    fun b() {
        y?.cancel()
        y = null
        F = -90.0f
        visibility = View.INVISIBLE
    }

    fun c() {
        val left = paddingLeft
        val top = paddingTop
        w.set(
            (left + z).toFloat(), (top + z).toFloat(),
            (v - left - z).toFloat(), (v - top - z).toFloat()
        )
    }

    fun d() {
        u.color = A
        u.style = Paint.Style.STROKE
        u.strokeWidth = z.toFloat()
        u.strokeCap = Paint.Cap.ROUND
    }

    fun getColor(): Int = A
    fun getThickness(): Int = z

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        if (y?.isRunning == true) y?.cancel()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawArc(w, E + F, D, false, u)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        val horizontal = paddingLeft + paddingRight
        val vertical = paddingTop + paddingBottom
        val size = minOf(measuredWidth - horizontal, measuredHeight - vertical)
        v = size
        setMeasuredDimension(horizontal + size, size + vertical)
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        super.onSizeChanged(width, height, oldWidth, oldHeight)
        v = minOf(width, height)
        c()
    }

    fun setColor(color: Int) { A = color; d(); invalidate() }
    fun setThickness(thickness: Int) { z = thickness; d(); c(); invalidate() }

    override fun setVisibility(visibility: Int) {
        val old = getVisibility()
        super.setVisibility(visibility)
        if (visibility != old) {
            if (visibility == View.VISIBLE) a() else if (visibility == View.INVISIBLE || visibility == View.GONE) b()
        }
    }
}
