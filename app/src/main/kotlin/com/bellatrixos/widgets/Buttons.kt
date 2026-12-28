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

internal fun lerp(start: Float, end: Float, t: Float): Float = start + (end - start) * t

/** Efek tekan ringan yang dipakai semua tombol kustom. */
internal fun View.applyPressEffect() {
    setOnTouchListener { v, event ->
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { v.animate().scaleX(0.96f).scaleY(0.96f).setDuration(80).start(); false }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { v.animate().scaleX(1f).scaleY(1f).setDuration(80).start(); false }
            else -> false
        }
    }
}

internal fun View.btnTouch(event: MotionEvent): Boolean {
    BtnMouseBehavior.b(this, event)
    return false
}

open class BtnImageButton @JvmOverloads constructor(c: Context, a: AttributeSet? = null) :
    AppCompatImageButton(c, a) {
    init { BtnMouseBehavior.f4849a.a(this) }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        BtnMouseBehavior.b(this, event)
        return super.onTouchEvent(event)
    }
}

open class BtnLinearLayout @JvmOverloads constructor(c: Context, a: AttributeSet? = null) :
    LinearLayout(c, a) {
    init { BtnMouseBehavior.f4849a.a(this) }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        BtnMouseBehavior.b(this, event)
        return super.onTouchEvent(event)
    }
}

open class BtnRelativeLayout @JvmOverloads constructor(c: Context, a: AttributeSet? = null) :
    RelativeLayout(c, a) {
    init { BtnMouseBehavior.f4849a.a(this) }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        BtnMouseBehavior.b(this, event)
        return super.onTouchEvent(event)
    }
}

open class BtnConstraintLayout @JvmOverloads constructor(c: Context, a: AttributeSet? = null) :
    ConstraintLayout(c, a) {
    init { BtnMouseBehavior.f4849a.a(this) }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        BtnMouseBehavior.b(this, event)
        return super.onTouchEvent(event)
    }
}

open class BtnTextView @JvmOverloads constructor(c: Context, a: AttributeSet? = null) :
    AppCompatTextView(c, a) {
    init { BtnMouseBehavior.f4849a.a(this) }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        BtnMouseBehavior.b(this, event)
        return super.onTouchEvent(event)
    }
}

open class BtnRadioButton @JvmOverloads constructor(c: Context, a: AttributeSet? = null) :
    AppCompatRadioButton(c, a) {
    init { BtnMouseBehavior.f4849a.a(this) }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        BtnMouseBehavior.b(this, event)
        return super.onTouchEvent(event)
    }
}

open class BtnSpinner @JvmOverloads constructor(c: Context, a: AttributeSet? = null) :
    AppCompatSpinner(c, a) {
    init { BtnMouseBehavior.f4849a.a(this) }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        BtnMouseBehavior.b(this, event)
        return super.onTouchEvent(event)
    }
}
