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

class FilesRecyclerView @JvmOverloads constructor(c: Context, a: AttributeSet? = null) :
    RecyclerView(c, a) {
    fun interface OnEmptyLongPressListener {
        fun e(iArr: IntArray)
    }

    fun interface OnEmptyPressListener {
        fun a()
    }

    companion object { const val F1: Int = 0 }

    @JvmField val A1: Int = ViewConfiguration.get(c).scaledTouchSlop
    @JvmField var B1: Boolean = false
    @JvmField var C1: Boolean = false
    @JvmField val D1: com.bellatrixos.desktop.ScrollTask = com.bellatrixos.desktop.ScrollTask(this, 1)
    @JvmField val E1: Runnable = object : Runnable {
        override fun run() {
            if (!o1) {
                k1 = 0.0f
                return
            }
            val position = n1
            val speed = if (position >= 150.0f) {
                if (position > height - 150.0f) {
                    80.0f * ((position - (height - 150.0f)) / 150.0f)
                } else {
                    0.0f
                }
            } else {
                -80.0f * ((150.0f - position) / 150.0f)
            }
            k1 = lerp(speed, k1, 0.2f)
            if (abs(k1) > 0.5f) {
                l1 = false
                k1 = 0.0f
                removeCallbacks(E1)
                return
            }
            scrollBy(0, k1.toInt())
            r1?.let { overlay ->
                overlay.x = m1
                overlay.y = n1
                if (overlay.visibility != View.VISIBLE) overlay.visibility = View.VISIBLE
                overlay.invalidate()
                p0(overlay.getSelectionRect())
            }
            postOnAnimation(this)
        }
    }
    @JvmField val e1: GestureDetector = GestureDetector(c, object : GestureDetector.SimpleOnGestureListener() {
        override fun onLongPress(event: MotionEvent) { o0(event, true) }
        override fun onSingleTapUp(event: MotionEvent): Boolean = o0(event, false)
    })
    @JvmField var f1: OnEmptyPressListener? = null
    @JvmField var g1: OnEmptyLongPressListener? = null
    @JvmField var h1: com.bellatrixos.app_explorer.files.interfaces.OnContextMenuListener<Any>? = null
    @JvmField val i1: IntArray = intArrayOf(10, 10)
    @JvmField var j1: Float = 0.0f
    @JvmField var k1: Float = 0.0f
    @JvmField var l1: Boolean = false
    @JvmField var m1: Float = 0.0f
    @JvmField var n1: Float = 0.0f
    @JvmField var o1: Boolean = false
    @JvmField var p1: Boolean = false
    @JvmField var q1: Boolean = false
    @JvmField var r1: SelectionOverlayView? = null
    @JvmField var s1: Int = 0
    @JvmField val t1: HashSet<Int> = HashSet()
    @JvmField val u1: HashSet<Int> = HashSet()
    @JvmField val v1: Rect = Rect()
    @JvmField var w1: Boolean = false
    @JvmField var x1: Float = 0.0f
    @JvmField var y1: Float = 0.0f
    @JvmField val z1: IntArray = IntArray(2)

    fun n0(overlay: SelectionOverlayView) {
        r1 = overlay
        j1 = resources.getDimension(com.bellatrixos.R.dimen.ui_2_4dp)
        addOnScrollListener(object : OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                s1 = Integer.compare(dy, 0)
            }
        })
    }

    fun o0(event: MotionEvent, longPress: Boolean): Boolean {
        if (layoutManager == null) return false
        val rawX = event.rawX.toInt()
        val rawY = event.rawY.toInt()
        getLocationOnScreen(z1)
        if (findChildViewUnder((rawX - z1[0]).toFloat(), (rawY - z1[1]).toFloat()) != null && !p1) {
            return false
        }
        val adapter = adapter
        val fileAdapter = adapter as? com.bellatrixos.app_explorer.files.FileAdapter
        val hasItems = fileAdapter?.I?.any { fileAdapter.G(it) != -1 } == true
        if (!longPress) {
            f1?.let { it.a(); return true }
        }
        i1[0] = rawX
        i1[1] = rawY
        if (hasItems) {
            if (longPress && fileAdapter != null) {
                val file = fileAdapter.I.firstOrNull()
                if (file != null) {
                    h1?.d(i1, com.bellatrixos.windows.files.FileMeta(file))
                    return true
                }
            }
        } else if (longPress) {
            g1?.let { it.e(i1); return true }
        }
        return false
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.buttonState == 2) return o0(event, true)
        if (event.buttonState == 1) return o0(event, false)
        super.onGenericMotionEvent(event)
        return false
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (r1 == null) return super.onInterceptTouchEvent(event)
        getLocationOnScreen(z1)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                x1 = event.rawX - z1[0]
                y1 = event.rawY - z1[1]
                w1 = false
                o1 = false
                B1 = event.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE
                C1 = false
                if (!B1) postDelayed(D1, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_UP -> removeCallbacks(D1)
            MotionEvent.ACTION_MOVE -> {
                val dx = (event.rawX - z1[0]) - x1
                val dy = (event.rawY - z1[1]) - y1
                val distance = kotlin.math.sqrt(dy * dy + dx * dx).toFloat()
                if (!B1 && !C1 && distance > A1) {
                    removeCallbacks(D1)
                } else if ((B1 && distance > j1) || (C1 && distance > j1)) {
                    return true
                }
            }
            MotionEvent.ACTION_CANCEL -> removeCallbacks(D1)
        }
        return super.onInterceptTouchEvent(event)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        e1.onTouchEvent(event)
        if (r1 == null) return super.onTouchEvent(event)
        getLocationOnScreen(z1)
        val rawX = event.rawX - z1[0]
        val rawY = event.rawY - z1[1]
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                x1 = rawX
                y1 = rawY
                w1 = false
                o1 = false
                B1 = event.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE
                C1 = false
                if (!B1) postDelayed(D1, ViewConfiguration.getLongPressTimeout().toLong())
                return true
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(D1)
                l1 = false
                k1 = 0.0f
                removeCallbacks(E1)
                if (o1) {
                    r1?.let {
                        it.z = false
                        it.visibility = View.INVISIBLE
                        it.invalidate()
                    }
                    o1 = false
                    w1 = false
                    C1 = false
                    return true
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = rawX - x1
                val dy = rawY - y1
                val distance = kotlin.math.sqrt(dy * dy + dx * dx).toFloat()
                m1 = rawX
                n1 = rawY
                if (B1 || C1 || distance <= A1) {
                    if ((B1 && distance > j1) || (C1 && distance > j1)) {
                        o1 = true
                        p1 = true
                        w1 = true
                        removeCallbacks(D1)
                        r1?.let {
                            it.x = x1
                            it.v = x1
                            it.y = y1
                            it.w = y1
                            it.z = true
                            it.invalidate()
                        }
                    }
                    if (o1 && w1) {
                        UIContextMenu.f4743f?.takeIf { it.isShowing }?.let {
                            it.dismiss()
                            UIContextMenu.f4743f = null
                        }
                        r1?.let {
                            it.x = rawX
                            it.y = rawY
                            if (it.visibility != View.VISIBLE) it.visibility = View.VISIBLE
                            it.invalidate()
                            p0(it.getSelectionRect())
                        }
                        if (!l1) {
                            l1 = true
                            postOnAnimation(E1)
                        }
                        return true
                    }
                } else {
                    removeCallbacks(D1)
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(D1)
                l1 = false
                k1 = 0.0f
                removeCallbacks(E1)
                if (o1) {
                    r1?.let {
                        it.z = false
                        it.visibility = View.INVISIBLE
                        it.invalidate()
                    }
                    o1 = false
                    w1 = false
                    C1 = false
                    return true
                }
            }
        }
        return super.onTouchEvent(event)
    }

    fun p0(rect: Rect) {
        val adapter = adapter as? com.bellatrixos.app_explorer.files.FileAdapter ?: return
        t1.clear()
        findChildViewUnder(x1, y1)?.let { view ->
            getChildViewHolder(view)?.bindingAdapterPosition?.let { position ->
                if (position != RecyclerView.NO_POSITION) {
                    adapter.J(position, true)
                    t1.add(position)
                }
            }
        }
        for (i in 0 until childCount) {
            val child = getChildAt(i) ?: continue
            child.getHitRect(v1)
            if (Rect.intersects(rect, v1)) {
                getChildViewHolder(child)?.bindingAdapterPosition?.let { position ->
                    if (position != RecyclerView.NO_POSITION) t1.add(position)
                }
            }
        }
        if (s1 == 0 || !l1) {
            for (position in u1) if (!t1.contains(position)) adapter.J(position, false)
            for (position in t1) if (!u1.contains(position)) adapter.J(position, true)
            u1.clear()
        } else {
            for (position in t1) if (!u1.contains(position)) adapter.J(position, true)
        }
        u1.addAll(t1)
        if (!q1 || t1.isEmpty()) return
        val min = t1.minOrNull() ?: return
        var anchor = -1
        for (i in 0 until adapter.itemCount) {
            val item = adapter.currentList.getOrNull(i)
            if (item is com.bellatrixos.windows.files.FileMeta && adapter.I.contains(item.file)) {
                anchor = i
                break
            }
        }
        if (anchor == -1) return
        val from = minOf(anchor, min)
        val to = maxOf(anchor, min)
        for (i in from..to) {
            val item = adapter.currentList.getOrNull(i)
            if (item is com.bellatrixos.windows.files.FileMeta) adapter.I.add(item.file)
        }
        adapter.notifyItemRangeChanged(
            from, to - from + 1,
            com.bellatrixos.app_explorer.files.FileAdapter.L
        )
    }

    fun setContextMenuListener(listener: com.bellatrixos.app_explorer.files.interfaces.OnContextMenuListener<Any>?) {
        h1 = listener
    }

    fun setOnEmptyLongPressListener(listener: OnEmptyLongPressListener?) { g1 = listener }

    fun setOnEmptyPressListener(listener: OnEmptyPressListener?) {
        f1 = listener
        p1 = false
    }

    fun setShiftPressed(value: Boolean) { q1 = value }
}
