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

class MaxWidthHorizontalScrollView @JvmOverloads constructor(c: Context, a: AttributeSet? = null) :
    HorizontalScrollView(c, a) {
    var maxWidthPx: Int = -1
    fun getMaxWidth(): Int = maxWidthPx
    fun setMaxWidth(value: Int) {
        maxWidthPx = value
        requestLayout()
    }
    override fun onMeasure(w: Int, h: Int) {
        var width = w
        if (maxWidthPx > 0) {
            val mode = View.MeasureSpec.getMode(width)
            val size = View.MeasureSpec.getSize(width)
            if (size > maxWidthPx) width = View.MeasureSpec.makeMeasureSpec(maxWidthPx, mode)
        }
        super.onMeasure(width, h)
    }
}
