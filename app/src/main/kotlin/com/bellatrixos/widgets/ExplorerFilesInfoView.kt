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

/** Header panel file explorer: jumlah item dan tombol ganti tampilan. */
class ExplorerFilesInfoView @JvmOverloads constructor(c: Context, a: AttributeSet? = null) :
    LinearLayout(c, a) {
    fun interface OnViewChangeListener {
        fun a()
    }

    @JvmField var u: TextView? = null
    @JvmField var v: ImageButton? = null
    @JvmField var w: ImageButton? = null
    @JvmField var x: OnViewChangeListener? = null

    fun a(i2: Int, i3: Int) {
        v?.isSelected = i2 == 1
        w?.isSelected = i2 == 0
        u?.text = context.resources.getQuantityString(
            com.bellatrixos.R.plurals.explorer_files_info, i3, i3
        )
    }

    override fun onFinishInflate() {
        super.onFinishInflate()
        u = findViewById(com.bellatrixos.R.id.filesInfoText)
        v = findViewById(com.bellatrixos.R.id.listViewButton)
        w = findViewById(com.bellatrixos.R.id.gridViewButton)
        v?.setOnClickListener { x?.a() }
        w?.setOnClickListener { x?.a() }
    }

    fun setCurrentViewStyle(i2: Int) {
        v?.isSelected = i2 == 1
        w?.isSelected = i2 == 0
    }

    fun setInfoText(text: CharSequence?) { u?.text = text }

    fun setItemsCount(count: Int) {
        u?.text = context.resources.getQuantityString(
            com.bellatrixos.R.plurals.explorer_files_info, count, count
        )
    }

    fun setOnViewChangeListener(listener: OnViewChangeListener?) { x = listener }
}
