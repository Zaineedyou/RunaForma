package com.bellatrixos.ui.nativeui

import android.app.Activity
import android.app.Application
import android.content.res.ColorStateList
import android.graphics.ColorFilter
import android.graphics.PorterDuff
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.ViewTreeObserver
import android.widget.ArrayAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.bellatrixos.R
import com.bellatrixos.interfaces.MainActivityIn
import com.bellatrixos.taskbar.TaskBarStore
import com.bellatrixos.ui.nativeui.NativeUiLook.HookState
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.roundToInt
import org.luaj.vm2.LuaFunction
import org.luaj.vm2.LuaValue
import org.luaj.vm2.lib.jse.CoerceJavaToLua

/**
 * Attaches one passive touch observer. RunaForma's own touch, click and
 * long-click listeners keep running; the observer returns whatever the
 * native touch listener returned and never consumes a touch by itself.
 */
internal fun NativeUiLook.attachHooks(
    view: View,
    surface: String,
    events: Set<String>,
) {
    // Look-only rules must not install a touch listener on native views.
    if (events.isEmpty()) return
    val state =
        view.getTag(R.id.native_ui_hooks) as? HookState ?: HookState().also { view.setTag(R.id.native_ui_hooks, it) }
    state.owner = WeakReference(view)
    state.surfaceName = surface
    state.events.clear()
    state.events += events
    if (state.attached) return
    state.previousTouch = existingTouchListener(view)
    state.attached = true
    view.setOnTouchListener { v, event ->
        val consumed = state.previousTouch?.onTouch(v, event) ?: false
        val x = event.x
        val y = event.y
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                state.downX = x
                state.downY = y
                state.longFired = false
                if ("long-click" in state.events) state.handler.postDelayed(state.longPress, 500L)
            }
            MotionEvent.ACTION_MOVE -> {
                if (kotlin.math.abs(x - state.downX) > 12 || kotlin.math.abs(y - state.downY) > 12) {
                    state.handler.removeCallbacks(state.longPress)
                    state.longFired = true
                }
            }
            MotionEvent.ACTION_UP -> {
                state.handler.removeCallbacks(state.longPress)
                if (!state.longFired && "click" in state.events) {
                    invokeHooks("click", v, surface, "click", x, y)
                }
            }
            MotionEvent.ACTION_CANCEL -> state.handler.removeCallbacks(state.longPress)
        }
        if ("gesture" in state.events) invokeHooks("gesture", v, surface, actionOf(event), x, y)
        consumed
    }
}

/** Best-effort access to a listener RunaForma already put on the view; hidden API access may be blocked. */
internal fun NativeUiLook.existingTouchListener(view: View): View.OnTouchListener? =
    runCatching {
        val infoField = View::class.java.getDeclaredField("mListenerInfo")
        infoField.isAccessible = true
        val info = infoField.get(view) ?: return null
        val listenerField = info.javaClass.getDeclaredField("mOnTouchListener")
        listenerField.isAccessible = true
        listenerField.get(info) as? View.OnTouchListener
    }.getOrNull()

internal fun NativeUiLook.actionOf(event: MotionEvent): String =
    when (event.actionMasked) {
        MotionEvent.ACTION_DOWN -> "down"
        MotionEvent.ACTION_UP -> "up"
        MotionEvent.ACTION_MOVE -> "move"
        MotionEvent.ACTION_CANCEL -> "cancel"
        else -> "move"
    }

internal fun NativeUiLook.invokeHooks(
    event: String,
    view: View,
    surface: String,
    action: String,
    x: Float,
    y: Float,
) {
    val id = idOf(view)
    val cls = view::class.java.name
    val text = textOf(view)
    hooks
        .filter { it.event == event && (it.surface == "all" || it.surface == surface) && it.selector.matches(surface, id, cls, text) }
        .forEach { hook ->
            runCatching {
                hook.fn.invoke(
                    arrayOf(
                        CoerceJavaToLua.coerce(LuaView(view, surface)),
                        LuaValue.valueOf(action),
                        LuaValue.valueOf(x.toDouble()),
                        LuaValue.valueOf(y.toDouble()),
                    ),
                )
            }.onFailure { error ->
                onScriptError("ui.lua $event hook: ${error.message ?: "failed"}")
            }
        }
}

internal fun NativeUiLook.color(
    value: Any?,
    palette: Map<String, String>,
) = NativeUiSpec.color(value, palette)

internal fun NativeUiLook.dim(
    value: Any?,
    view: View,
    spDefault: Boolean = false,
    axis: Boolean = false,
): Int? = NativeUiSpec.Dim.of(value)?.let { dimOf(it, view, spDefault, axis) }

internal fun NativeUiLook.dimOf(
    dim: NativeUiSpec.Dim,
    view: View,
    spDefault: Boolean = false,
    axis: Boolean = false,
): Int =
    when (dim.kind) {
        NativeUiSpec.Dim.Kind.MATCH -> ViewGroup.LayoutParams.MATCH_PARENT
        NativeUiSpec.Dim.Kind.WRAP -> ViewGroup.LayoutParams.WRAP_CONTENT
        NativeUiSpec.Dim.Kind.PX -> dim.value.roundToInt()
        NativeUiSpec.Dim.Kind.SP -> (dim.value * view.resources.displayMetrics.scaledDensity).roundToInt()
        NativeUiSpec.Dim.Kind.DP ->
            if (spDefault) {
                (dim.value * view.resources.displayMetrics.scaledDensity).roundToInt()
            } else {
                (dim.value * view.resources.displayMetrics.density).roundToInt()
            }
        NativeUiSpec.Dim.Kind.PERCENT -> {
            val parent = view.parent as? View
            val size =
                if (axis) parent?.measuredWidth ?: view.resources.displayMetrics.widthPixels
                else parent?.measuredHeight ?: view.resources.displayMetrics.heightPixels
            (size * dim.value / 100f).roundToInt()
        }
    }

internal fun NativeUiLook.gravity(value: String): Int {
    var g =
        when {
            "center" in value -> Gravity.CENTER
            "start" in value || "left" in value -> Gravity.START
            "end" in value || "right" in value -> Gravity.END
            else -> Gravity.NO_GRAVITY
        }
    if ("top" in value) g = g or Gravity.TOP
    if ("bottom" in value) g = g or Gravity.BOTTOM
    if ("vertical" in value) g = g or Gravity.CENTER_VERTICAL
    if ("horizontal" in value) g = g or Gravity.CENTER_HORIZONTAL
    return g
}
