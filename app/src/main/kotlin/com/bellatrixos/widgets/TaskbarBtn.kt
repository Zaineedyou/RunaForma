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

class TaskbarBtn @JvmOverloads constructor(c: Context, a: AttributeSet? = null) :
    FrameLayout(c, a) {
    @JvmField var u: ImageView
    @JvmField var v: RelativeLayout

    init {
        View.inflate(c, com.bellatrixos.R.layout.taskbar_item, this)
        v = findViewById(com.bellatrixos.R.id.task_app)
        u = findViewById(com.bellatrixos.R.id.icon)
        if (a != null) {
            val array = c.obtainStyledAttributes(a, com.bellatrixos.R.styleable.f4629a)
            array.getDrawable(0)?.let { setIcon(it) }
            val label = array.getString(1)
            if (label != null && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                v.tooltipText = label
            }
            array.recycle()
        }
    }

    fun setIcon(resId: Int) { u.setImageResource(resId) }
    fun setIcon(drawable: android.graphics.drawable.Drawable?) { u.setImageDrawable(drawable) }
    fun setOnBtnClickListener(listener: OnClickListener?) { v.setOnClickListener(listener) }
    fun setOnBtnOnTouchListener(listener: OnTouchListener?) { v.setOnTouchListener(listener) }
}
