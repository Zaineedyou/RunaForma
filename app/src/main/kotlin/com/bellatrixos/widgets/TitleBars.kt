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

abstract class TitleBar @JvmOverloads constructor(c: Context, a: AttributeSet? = null) :
    FrameLayout(c, a) {
    abstract fun setCloseBtnListener(listener: OnClickListener?)
    abstract fun setMinimizeBtnListener(listener: OnClickListener?)
    abstract fun setOnDragListener(listener: OnTouchListener?)
    abstract fun setResizeBtn(i2: Int)
    open fun setResizeBtnEnable(z: Boolean) {}
    abstract fun setResizeBtnListener(listener: OnClickListener?)
    abstract fun setTitle(str: String?)
    open fun setTitleIconStyle(i2: Int) {}
}

open class UITitleBar @JvmOverloads constructor(c: Context, a: AttributeSet? = null) : TitleBar(c, a) {
    @JvmField val u: TextView
    @JvmField val v: ImageButton
    @JvmField val w: ImageButton
    @JvmField val x: ImageButton

    init {
        View.inflate(context, com.bellatrixos.R.layout.ui_app_titlebar, this)
        u = findViewById(com.bellatrixos.R.id.title)
        v = findViewById(com.bellatrixos.R.id.btn_close)
        w = findViewById(com.bellatrixos.R.id.btn_minimize)
        x = findViewById(com.bellatrixos.R.id.btn_resize)
        val array = c.obtainStyledAttributes(
            a,
            intArrayOf(
                com.bellatrixos.R.attr.ui_icon_src,
                com.bellatrixos.R.attr.ui_title,
                com.bellatrixos.R.attr.ui_resize_btn
            )
        )
        try {
            val icon = array.getResourceId(0, 0)
            val title = array.getString(1)
            val resizeVisible = array.getBoolean(2, true)
            if (icon != 0) {
                u.setCompoundDrawablesRelativeWithIntrinsicBounds(
                    ContextCompat.getDrawable(c, icon), null, null, null
                )
            }
            if (title != null) setTitle(title)
            if (!resizeVisible) x.visibility = View.GONE
        } finally {
            array.recycle()
        }
    }

    override fun setCloseBtnListener(listener: OnClickListener?) { v.setOnClickListener(listener) }
    override fun setMinimizeBtnListener(listener: OnClickListener?) { w.setOnClickListener(listener) }
    override fun setOnDragListener(listener: OnTouchListener?) {
        findViewById<View>(com.bellatrixos.R.id.title_bar)?.setOnTouchListener(listener)
    }
    override fun setResizeBtn(i2: Int) {
        x.setImageResource(
            if (i2 == 0) com.bellatrixos.R.drawable.app_title_ic_resize_15
            else com.bellatrixos.R.drawable.app_title_ic_restore_15
        )
    }
    override fun setResizeBtnEnable(z: Boolean) { x.isEnabled = z }
    override fun setResizeBtnListener(listener: OnClickListener?) { x.setOnClickListener(listener) }
    override fun setTitle(str: String?) { u.text = str }
    override fun setTitleIconStyle(i2: Int) {
        when (i2) {
            0 -> {
                u.setCompoundDrawablePadding(
                    resources.getDimensionPixelSize(com.bellatrixos.R.dimen.ui_12dp)
                )
                (u.layoutParams as? ViewGroup.MarginLayoutParams)?.let { params ->
                    params.marginStart = resources.getDimensionPixelSize(com.bellatrixos.R.dimen.ui_12dp)
                    u.layoutParams = params
                }
            }
            1 -> {
                u.setCompoundDrawablePadding(
                    resources.getDimensionPixelSize(com.bellatrixos.R.dimen.ui_45dp)
                )
                (u.layoutParams as? ViewGroup.MarginLayoutParams)?.let { params ->
                    params.marginStart = resources.getDimensionPixelSize(com.bellatrixos.R.dimen.ui_21dp)
                    u.layoutParams = params
                }
            }
        }
    }
}

class UITitleBarApp @JvmOverloads constructor(c: Context, a: AttributeSet? = null) : TitleBar(c, a) {
    @JvmField val A: ImageButton
    @JvmField val B: ImageButton
    @JvmField val u: TextView
    @JvmField val v: LinearLayout
    @JvmField val w: ProgressBar
    @JvmField val x: ImageButton
    @JvmField val y: ImageButton
    @JvmField val z: ImageButton

    init {
        View.inflate(context, com.bellatrixos.R.layout.ui_app_titlebar_webapp, this)
        v = findViewById(com.bellatrixos.R.id.title_bar)
        u = findViewById(com.bellatrixos.R.id.title)
        x = findViewById(com.bellatrixos.R.id.btn_close)
        y = findViewById(com.bellatrixos.R.id.btn_minimize)
        z = findViewById(com.bellatrixos.R.id.btn_resize)
        A = findViewById(com.bellatrixos.R.id.btn_reload)
        B = findViewById(com.bellatrixos.R.id.btn_settings)
        w = findViewById(com.bellatrixos.R.id.btn_ProgressBar)
        a?.let {
            val array = c.obtainStyledAttributes(it, intArrayOf(com.bellatrixos.R.attr.ui_title))
            try {
                array.getString(0)?.let { title -> setTitle(title) }
            } finally {
                array.recycle()
            }
        }
    }

    /** `getBtnMore()` mengembalikan tombol settings/more. */
    fun getBtnMore(): View = B
    fun getSettingsView(): ImageButton = B
    override fun setCloseBtnListener(listener: OnClickListener?) { x.setOnClickListener(listener) }
    fun setLoading(z: Boolean) {
        w.visibility = if (z) View.VISIBLE else View.GONE
        A.visibility = if (z) View.GONE else View.VISIBLE
    }
    override fun setMinimizeBtnListener(listener: OnClickListener?) { y.setOnClickListener(listener) }
    override fun setOnDragListener(listener: OnTouchListener?) { v.setOnTouchListener(listener) }
    fun setReloadBtnListener(listener: OnClickListener?) { A.setOnClickListener(listener) }
    override fun setResizeBtn(i2: Int) {
        z.setImageResource(
            if (i2 == 0) com.bellatrixos.R.drawable.app_title_ic_resize_15
            else com.bellatrixos.R.drawable.app_title_ic_restore_15
        )
    }
    override fun setResizeBtnListener(listener: OnClickListener?) { z.setOnClickListener(listener) }
    fun setSettingsBtnListener(listener: OnClickListener?) { B.setOnClickListener(listener) }
    override fun setTitle(str: String?) { u.text = str }
}

class UITitleBarImage @JvmOverloads constructor(c: Context, a: AttributeSet? = null) : TitleBar(c, a) {
    @JvmField val A: ImageButton
    @JvmField val B: ImageButton
    @JvmField val C: ImageButton
    @JvmField val u: TextView
    @JvmField val v: ConstraintLayout
    @JvmField val w: ImageButton
    @JvmField val x: ImageButton
    @JvmField val y: ImageButton
    @JvmField val z: ImageButton

    init {
        View.inflate(context, com.bellatrixos.R.layout.ui_app_titlebar_image, this)
        v = findViewById(com.bellatrixos.R.id.title_bar)
        u = findViewById(com.bellatrixos.R.id.title)
        w = findViewById(com.bellatrixos.R.id.btn_close)
        x = findViewById(com.bellatrixos.R.id.btn_minimize)
        y = findViewById(com.bellatrixos.R.id.btn_resize)
        z = findViewById(com.bellatrixos.R.id.btn_rotate)
        A = findViewById(com.bellatrixos.R.id.btn_print)
        B = findViewById(com.bellatrixos.R.id.btn_share)
        C = findViewById(com.bellatrixos.R.id.btn_more)
        a?.let {
            val array = c.obtainStyledAttributes(it, intArrayOf(com.bellatrixos.R.attr.ui_title))
            try {
                array.getString(0)?.let { title -> setTitle(title) }
            } finally {
                array.recycle()
            }
        }
        if (com.bellatrixos.variables.Global.f4836a == 1) {
            A.visibility = View.GONE
            B.visibility = View.GONE
        }
    }

    fun getMoreBtnView(): View = C
    override fun setCloseBtnListener(listener: OnClickListener?) { w.setOnClickListener(listener) }
    override fun setMinimizeBtnListener(listener: OnClickListener?) { x.setOnClickListener(listener) }
    fun setMoreBtnListener(listener: OnClickListener?) { C.setOnClickListener(listener) }
    override fun setOnDragListener(listener: OnTouchListener?) { v.setOnTouchListener(listener) }
    fun setPrintBtnListener(listener: OnClickListener?) { A.setOnClickListener(listener) }
    override fun setResizeBtn(i2: Int) {
        y.setImageResource(
            if (i2 == 0) com.bellatrixos.R.drawable.app_title_ic_resize_15
            else com.bellatrixos.R.drawable.app_title_ic_restore_15
        )
    }
    override fun setResizeBtnListener(listener: OnClickListener?) { y.setOnClickListener(listener) }
    fun setRotateBtnListener(listener: OnClickListener?) { z.setOnClickListener(listener) }
    fun setShareBtnListener(listener: OnClickListener?) { B.setOnClickListener(listener) }
    override fun setTitle(str: String?) { u.text = str }
}

open class UITitleBarSearch @JvmOverloads constructor(c: Context, a: AttributeSet? = null) : TitleBar(c, a) {
    fun interface OnSearchSuggestionClickListener {
        fun b(str: String)
    }

    companion object { const val B: Int = 0 }

    @JvmField var A: OnSearchSuggestionClickListener? = null
    @JvmField val u: TextView
    @JvmField val v: androidx.constraintlayout.widget.ConstraintLayout
    @JvmField val w: android.widget.AutoCompleteTextView
    @JvmField val x: ImageButton
    @JvmField val y: ImageButton
    @JvmField val z: ImageButton

    @JvmOverloads
    constructor(
        c: Context,
        title: CharSequence?,
        a: AttributeSet? = null
    ) : this(c, a) {
        setTitle(title?.toString())
    }

    init {
        View.inflate(c, com.bellatrixos.R.layout.ui_app_titlebar_search, this)
        v = findViewById(com.bellatrixos.R.id.title_bar)
        w = findViewById(com.bellatrixos.R.id.searchBar)
        u = findViewById(com.bellatrixos.R.id.title)
        x = findViewById(com.bellatrixos.R.id.btn_close)
        y = findViewById(com.bellatrixos.R.id.btn_minimize)
        z = findViewById(com.bellatrixos.R.id.btn_resize)
        if (a != null) {
            val array = c.obtainStyledAttributes(
                a,
                intArrayOf(com.bellatrixos.R.attr.ui_icon_src, com.bellatrixos.R.attr.ui_title)
            )
            try {
                val icon = array.getResourceId(0, 0)
                val title = array.getString(1)
                if (icon != 0) {
                    u.setCompoundDrawablesRelativeWithIntrinsicBounds(
                        androidx.core.content.ContextCompat.getDrawable(c, icon), null, null, null
                    )
                }
                if (title != null) setTitle(title)
            } finally {
                array.recycle()
            }
        }
    }

    override fun setCloseBtnListener(listener: OnClickListener?) { x.setOnClickListener(listener) }
    override fun setMinimizeBtnListener(listener: OnClickListener?) { y.setOnClickListener(listener) }
    override fun setOnDragListener(listener: OnTouchListener?) { v.setOnTouchListener(listener) }
    override fun setResizeBtn(i2: Int) {
        z.setImageResource(
            if (i2 == 0) com.bellatrixos.R.drawable.app_title_ic_resize_15
            else com.bellatrixos.R.drawable.app_title_ic_restore_15
        )
    }
    override fun setResizeBtnListener(listener: OnClickListener?) { z.setOnClickListener(listener) }
    override fun setTitle(str: String?) { u.text = str }

    fun setOnSearchSuggestionClickListener(listener: OnSearchSuggestionClickListener?) { A = listener }
}
