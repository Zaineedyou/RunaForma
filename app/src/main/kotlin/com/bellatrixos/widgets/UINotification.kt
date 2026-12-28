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

/** Toast kustom yang dipanggil banyak modul. */
object UINotification {
    @JvmField var f4854a: String? = null
    @JvmField var b: PopupWindow? = null
    @JvmField val c: Handler = Handler(Looper.getMainLooper())

    @JvmStatic
    fun a(context: Context, message: String?, title: String?) {
        b(context, message, title, 2000, "", null)
    }

    @JvmStatic
    fun b(
        context: Context,
        message: String?,
        title: String?,
        duration: Int,
        actionLabel: String?,
        action: Runnable?
    ) {
        val popup = b ?: run {
            val view = LayoutInflater.from(context).inflate(com.bellatrixos.R.layout.widget_toast, null, false)
            f4854a = context.resources.getString(com.bellatrixos.R.string.action_center)
            val close = view.findViewById<ImageButton>(com.bellatrixos.R.id.btn_close)
            val created = PopupWindow(view, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            b = created
            created.isOutsideTouchable = false
            created.isFocusable = false
            created.isClippingEnabled = false
            created.animationStyle = com.bellatrixos.R.style.AnimationWidgets
            close.setOnClickListener { created.dismiss() }
            created
        }
        val content = popup.contentView ?: return
        content.findViewById<TextView>(com.bellatrixos.R.id.toast_text).text = message
        content.findViewById<TextView>(com.bellatrixos.R.id.toast_title).text = title ?: f4854a
        val actionView = content.findViewById<TextView>(com.bellatrixos.R.id.btn_action)
        if (action != null) {
            actionView.text = actionLabel
            actionView.visibility = View.VISIBLE
            actionView.setOnClickListener { action.run() }
        } else {
            actionView.visibility = View.GONE
        }
        if (popup.isShowing) popup.dismiss()
        com.bellatrixos.windows.drivers.Sounds.a(1)
        val decor = (context as? Activity)?.window?.decorView ?: return
        if (decor.windowToken != null) {
            popup.showAtLocation(
                decor, 8388693,
                com.bellatrixos.windows.InsetManager.f4865d,
                com.bellatrixos.windows.InsetManager.b
            )
        }
        c.removeCallbacksAndMessages(null)
        c.postDelayed({ if (popup.isShowing) popup.dismiss() }, duration.toLong())
    }
}
