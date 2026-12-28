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

class NoUnderlineClickableSpan(
    @JvmField val f4853a: Any,
    @JvmField val b: android.content.res.ColorStateList
) : android.text.style.ClickableSpan() {
    companion object {
        @JvmField val f4851d: IntArray = intArrayOf(android.R.attr.state_pressed)
        @JvmField val f4852e: IntArray = IntArray(0)
    }

    @JvmField var c: Boolean = false

    override fun onClick(widget: View) {
        (f4853a as? View.OnClickListener)?.onClick(widget)
    }

    override fun updateDrawState(ds: android.text.TextPaint) {
        super.updateDrawState(ds)
        ds.isUnderlineText = false
        ds.color = if (c) b.getColorForState(f4851d, b.defaultColor) else b.defaultColor
    }
}
