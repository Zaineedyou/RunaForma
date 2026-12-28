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

class UINavigationBar @JvmOverloads constructor(c: Context, a: AttributeSet? = null) :
    FrameLayout(c, a) {
    fun interface OnExpandStateChangedListener {
        fun a(z: Boolean)
    }

    companion object { const val C: Int = 0 }

    @JvmField var A: Int = -1
    @JvmField var B: OnExpandStateChangedListener? = null
    @JvmField val u: View
    @JvmField var v: RadioGroup? = null
    @JvmField var w: Boolean = true
    @JvmField var x: Boolean = false
    @JvmField val y: Int
    @JvmField val z: Int

    init {
        View.inflate(c, com.bellatrixos.R.layout.ui_navigation_bar, this)
        u = findViewById(com.bellatrixos.R.id.nav_container)
        v = findViewById(com.bellatrixos.R.id.nav_items)
        y = c.resources.getDimensionPixelSize(com.bellatrixos.R.dimen.ui_220dp)
        z = c.resources.getDimensionPixelSize(com.bellatrixos.R.dimen.ui_60dp)
        // The shipped layout uses an ImageView here; only a click listener is needed, so don't cast to ImageButton.
        findViewById<View>(com.bellatrixos.R.id.nav_toggle).setOnClickListener {
            if (w) c(false) else d()
        }
        post { a(this) }
    }

    private fun a(bar: UINavigationBar) {
        val group = bar.v ?: return
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i)
            if (child is BtnRadioButton && child.tag == null) child.tag = child.text
        }
    }

    fun b(widgetWidth: Int) {
        android.animation.ValueAnimator.ofInt(u.layoutParams.width, widgetWidth).apply {
            duration = 200L
            addUpdateListener(com.bellatrixos.widgets.ColorFadeAnimator(this@UINavigationBar, 0))
            start()
        }
    }

    fun c(collapsed: Boolean) {
        w = false
        x = collapsed
        b(z)
        e(true)
        B?.a(w)
    }

    fun d() {
        w = true
        b(y)
        e(false)
        B?.a(w)
    }

    fun e(fadeText: Boolean) {
        val group = v ?: return
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i)
            if (child !is BtnRadioButton) continue
            val target = if (fadeText) android.R.color.transparent else com.bellatrixos.R.color.text_default
            android.animation.ValueAnimator.ofArgb(
                child.currentTextColor,
                androidx.core.content.ContextCompat.getColor(context, target)
            ).apply {
                duration = 150L
                addUpdateListener(com.bellatrixos.widgets.ColorFadeAnimator(child, 1))
                start()
            }
        }
    }

    override fun onFinishInflate() {
        super.onFinishInflate()
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child is RadioGroup) {
                v = child
                break
            }
        }
        v?.let {
            removeView(it)
            (u as ViewGroup).addView(it)
        }
        post { a(this) }
    }

    fun setExpanded(expanded: Boolean) {
        if (expanded) d() else c(false)
    }

    fun setNavigationItem(id: Int) { v?.check(id) }
    fun setOnExpandStateChangedListener(listener: OnExpandStateChangedListener?) { B = listener }

    fun setOnItemSelectedListener(listener: RadioGroup.OnCheckedChangeListener?) {
        v?.setOnCheckedChangeListener { group, id ->
            if (id == -1) return@setOnCheckedChangeListener
            if (id == A) return@setOnCheckedChangeListener
            A = id
            listener?.onCheckedChanged(group, id)
        }
    }
}
