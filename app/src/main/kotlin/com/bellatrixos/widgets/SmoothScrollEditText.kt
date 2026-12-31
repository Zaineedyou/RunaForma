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

/** EditText dengan geser vertikal halus untuk teks panjang. */
class SmoothScrollEditText @JvmOverloads constructor(c: Context, a: AttributeSet? = null) :
    AppCompatEditText(c, a) {
    @JvmField val A: Int = ViewConfiguration.get(c).scaledTouchSlop
    @JvmField val B: android.widget.OverScroller = android.widget.OverScroller(c)
    @JvmField var C: VelocityTracker? = null
    @JvmField var D: Boolean = false
    @JvmField var E: Boolean = false
    @JvmField var F: Float = 0.0f
    @JvmField var G: Float = 0.0f
    @JvmField var H: Float = 0.0f
    @JvmField var I: Int = 0

    private fun maxScrollY(): Int {
        val layout = layout ?: return 0
        return maxOf(0, totalPaddingBottom + (totalPaddingTop + layout.height) - height)
    }

    fun b() {
        if (layout != null) I = maxScrollY()
    }

    override fun computeScroll() {
        super.computeScroll()
        if (B.computeScrollOffset()) {
            val currY = B.currY
            if (currY != scrollY) scrollTo(scrollX, currY)
            postInvalidateOnAnimation()
        }
    }

    override fun getText(): android.text.Editable =
        super.getText() ?: android.text.Editable.Factory.getInstance().newEditable("")

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        I = maxScrollY()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        I = maxScrollY()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE) return super.onTouchEvent(event)
        if (selectionStart != selectionEnd) return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                F = event.x
                G = event.y
                H = event.y
                D = false
                if (B.isFinished) {
                    E = false
                } else {
                    B.abortAnimation()
                    E = true
                }
                C?.let { it.clear() } ?: VelocityTracker.obtain().also { C = it }
                C?.addMovement(event)
                if (E) return true
            }
            MotionEvent.ACTION_MOVE -> {
                C?.addMovement(event)
                val dx = abs(event.x - F)
                val dy = abs(event.y - G)
                if (!D && (E || (dy > A && dy > dx))) {
                    D = true
                    E = true
                    H = event.y
                    if (selectionStart != selectionEnd) setSelection(selectionEnd)
                }
                if (D) {
                    val delta = H - event.y
                    H = event.y
                    if (abs(delta) >= 1.0f) {
                        val target = maxOf(0, minOf(scrollY + delta.toInt(), I))
                        if (target != scrollY) scrollTo(0, target)
                    }
                    return true
                }
            }
            MotionEvent.ACTION_UP -> {
                if (D) {
                    flingWithVelocity(event)
                    D = false
                    E = false
                    return true
                }
                C?.recycle()
                C = null
                E = false
            }
            MotionEvent.ACTION_CANCEL -> {
                D = false
                E = false
                C?.recycle()
                C = null
            }
        }
        return super.onTouchEvent(event)
    }

    private fun flingWithVelocity(event: MotionEvent) {
        C?.let { tracker ->
            tracker.addMovement(event)
            tracker.computeCurrentVelocity(1000)
            B.fling(0, scrollY, 0, (-tracker.yVelocity).toInt(), 0, 0, 0, I)
            postInvalidateOnAnimation()
            tracker.recycle()
            C = null
        }
    }
}
