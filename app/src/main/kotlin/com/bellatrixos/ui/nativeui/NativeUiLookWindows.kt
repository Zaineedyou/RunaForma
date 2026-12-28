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
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.roundToInt
import org.luaj.vm2.LuaFunction
import org.luaj.vm2.LuaValue
import org.luaj.vm2.lib.jse.CoerceJavaToLua

internal fun NativeUiLook.flushPendingWindowActions(activity: Activity) {
    if (activity !is MainActivityIn) return
    val pending =
        synchronized(pendingWindowActions) {
            val copy = pendingWindowActions.toList()
            pendingWindowActions.clear()
            copy
        }
    for (action in pending) {
        runCatching { action(activity) }
            .onFailure { error -> onScriptError("ui.lua window action: ${error.message ?: "failed"}") }
    }
}

internal fun NativeUiLook.restoreDirect() {
    val entries =
        synchronized(directOriginals) {
            val copy = directOriginals.toList()
            directOriginals.clear()
            copy
        }
    for ((view, original) in entries) restore(view, original)
    val adapters =
        synchronized(directAdapters) {
            val copy = directAdapters.toList()
            directAdapters.clear()
            copy
        }
    for ((adapter, items) in adapters) {
        adapter.clear()
        adapter.addAll(items)
        adapter.notifyDataSetChanged()
    }
}
