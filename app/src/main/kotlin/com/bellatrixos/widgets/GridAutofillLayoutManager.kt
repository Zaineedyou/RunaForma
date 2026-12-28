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

/** GridLayoutManager yang menyesuaikan jumlah kolom dengan lebar item. */
class GridAutofillLayoutManager(context: Context) : GridLayoutManager(context, 1) {
    @JvmField var M: Context = context
    @JvmField var N: Float = 0.0f
    @JvmField var O: Float = -1.0f
    @JvmField var P: Int = -1
    @JvmField var Q: Int = -1

    /** Home's icon grid fills the screen; it must stay still instead of scrolling under a finger. */
    @JvmField var fixed: Boolean = false

    /**
     * Home's icons fill a column from the top down, then continue at the top of the next column to its right.
     * The manager is horizontal and each span is a row, so the span count is how many rows fit.
     */
    @JvmField var columnFlow: Boolean = false

    companion object {
        /** A row's height as a multiple of an icon's width, for [columnFlow]. */
        const val ROW_RATIO: Float = 1.25f
    }

    init { r1(-1) }

    override fun canScrollVertically(): Boolean = !fixed && super.canScrollVertically()

    override fun canScrollHorizontally(): Boolean = !fixed && super.canScrollHorizontally()

    override fun onLayoutChildren(recycler: RecyclerView.Recycler, state: RecyclerView.State) {
        val widthSize = width
        val heightSize = height
        if (widthSize > 0 && heightSize > 0 && N > 0.0f &&
            (widthSize != P || heightSize != Q || N != O)
        ) {
            val available = if (columnFlow || orientation != RecyclerView.VERTICAL) {
                heightSize - paddingTop - paddingBottom
            } else {
                widthSize - paddingLeft - paddingRight
            }
            val cell = if (columnFlow) N * ROW_RATIO else N
            spanCount = maxOf(1, kotlin.math.floor(available / cell).toInt())
            O = N
            P = widthSize
            Q = heightSize
        }
        super.onLayoutChildren(recycler, state)
    }

    fun r1(i2: Int) {
        N = if (i2 >= 0) {
            M.resources.getDimension(i2)
        } else {
            M.resources.getDimension(com.bellatrixos.R.dimen.explorer_file_width)
        }
    }
}
