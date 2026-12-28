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
import com.bellatrixos.ui.nativeui.NativeUiLook.Original
import com.bellatrixos.ui.nativeui.NativeUiLook.Watched
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.roundToInt
import org.luaj.vm2.LuaFunction
import org.luaj.vm2.LuaValue
import org.luaj.vm2.lib.jse.CoerceJavaToLua

internal fun NativeUiLook.collect(
    view: View,
    inherited: String,
    selector: NativeUiSpec.Selector,
    wanted: String,
    found: MutableSet<View>,
) {
    val surface = surfaceOf(view, inherited)
    if ((wanted == "all" || surface == wanted) && selector.matches(surface, idOf(view), view::class.java.name, textOf(view))) {
        found += view
    }
    if (view is ViewGroup) {
        for (i in 0 until view.childCount) {
            view.getChildAt(i)?.let { collect(it, surface, selector, wanted, found) }
        }
    }
}

internal fun NativeUiLook.watch(
    activity: Activity?,
    root: View,
    forced: String? = null,
) {
    val weakRoot = WeakReference(root)
    val listener =
        ViewTreeObserver.OnGlobalLayoutListener {
            weakRoot.get()?.let { live -> apply(live, forced ?: activity?.let(this@watch::surfaceOf)) }
        }
    synchronized(watched) {
        watched[root]?.let { runCatching { root.viewTreeObserver.removeOnGlobalLayoutListener(it.listener) } }
        watched[root] = Watched(activity, forced, listener)
    }
    root.viewTreeObserver.addOnGlobalLayoutListener(listener)
    apply(root, forced ?: activity?.let(this@watch::surfaceOf))
}

internal fun NativeUiLook.surfaceOf(activity: Activity): String {
    val name = activity::class.java.simpleName
    return when {
        name == "MainActivity" -> "home"
        name.contains("Settings", true) -> "settings"
        name.contains("Window", true) -> "window"
        else -> "dialog"
    }
}

internal fun NativeUiLook.apply(
    root: View,
    base: String?,
) = applyTree(root, base ?: "dialog")

internal fun NativeUiLook.applyTree(
    view: View,
    inherited: String,
) {
    val surface = surfaceOf(view, inherited)
    applyTo(view, surface)
    if (view is ViewGroup) {
        for (i in 0 until view.childCount) {
            view.getChildAt(i)?.let { applyTree(it, surface) }
        }
    }
}

internal fun NativeUiLook.surfaceOf(
    view: View,
    inherited: String,
): String {
    val id = idOf(view)
    val cls = view::class.java.simpleName
    return when {
        id == "taskBar" -> "taskbar"
        id in setOf("startMenuBg", "startMenuBehavior", "startMenuLayout", "startMenuApps", "startMenuSuggestedApps") -> "start-menu"
        id in setOf("viewWidgets", "stubDate", "deviceAudioLevel") -> "action-center"
        id in setOf("drawer", "panel_drawer") -> "drawer"
        id == "title_bar" -> "window"
        id in setOf("settings", "settings_content", "settings_nav_stub", "personalize") -> "settings"
        cls.contains("UISettingsCard", true) -> "settings"
        else -> inherited
    }
}

internal fun NativeUiLook.textOf(view: View): String? = (view as? TextView)?.text?.toString()

internal fun NativeUiLook.applyTo(
    view: View,
    surface: String,
) {
    val id = idOf(view)
    val cls = view::class.java.name
    val text = textOf(view)
    val rules = spec.rules + scriptRules
    val indices = rules.indices.filter { rules[it].matches(surface, id, cls, text) }
    val matchedHooks = hooks.filter { (it.surface == "all" || it.surface == surface) && it.selector.matches(surface, id, cls, text) }
    val signature = "${rules.hashCode()}:$surface:${indices.joinToString(",")}:${hooks.indexOf(matchedHooks.firstOrNull())}:${matchedHooks.size}"
    val original = view.getTag(R.id.native_ui_original) as? Original

    if (indices.isEmpty() && matchedHooks.isEmpty()) {
        if (original != null) {
            restore(view, original)
            view.setTag(R.id.native_ui_original, null)
            view.setTag(R.id.native_ui_signature, null)
            view.setTag(R.id.native_ui_hooks, null)
        }
        return
    }
    if (signature == view.getTag(R.id.native_ui_signature)) return
    if (original == null) {
        view.setTag(R.id.native_ui_original, capture(view))
    } else {
        // A newer rule may omit a property the old one set; start from stock before applying it.
        restore(view, original)
    }
    view.setTag(R.id.native_ui_signature, signature)

    val palette = spec.palette
    val props = linkedMapOf<String, Any>()
    for (i in indices) props.putAll(rules[i].properties)

    val background = color(props["background"], palette)
    val border = color(props["border"], palette)
    val radius = dim(props["radius"], view)?.takeIf { it > 0 }
    val stroke = dim(props["border-width"], view) ?: 0
    if (background != null || border != null || radius != null) {
        val drawable = GradientDrawable()
        drawable.setColor(background?.toInt() ?: 0)
        if (border != null && stroke > 0) drawable.setStroke(stroke, border.toInt())
        if (radius != null) drawable.cornerRadius = radius.toFloat()
        view.background = drawable
        view.backgroundTintList = null
        if (radius != null && props["clip"] as? Boolean != false) {
            view.outlineProvider = ViewOutlineProvider.BACKGROUND
            view.clipToOutline = true
        }
    }

    props["alpha"]?.asFloat()?.let { view.alpha = it.coerceIn(0f, 1f) }
    props["visibility"]?.asText()?.let { value ->
        view.visibility =
            when (value) {
                "invisible" -> View.INVISIBLE
                "gone" -> View.GONE
                else -> View.VISIBLE
            }
    }
    props["elevation"]?.let { dim(it, view)?.let { px -> view.elevation = px.toFloat() } }
    props["translation-x"]?.let { dim(it, view)?.let { px -> view.translationX = px.toFloat() } }
    props["translation-y"]?.let { dim(it, view)?.let { px -> view.translationY = px.toFloat() } }
    props["rotation"]?.asFloat()?.let(view::setRotation)
    props["scale-x"]?.asFloat()?.let(view::setScaleX)
    props["scale-y"]?.asFloat()?.let(view::setScaleY)
    props["clickable"]?.asBool()?.let(view::setClickable)
    props["focusable"]?.asBool()?.let(view::setFocusable)
    props["clip"]?.asBool()?.let { view.clipToOutline = it }

    props["padding"]?.let { value ->
        val px = NativeUiSpec.dims(value).map { it?.let { d -> dimOf(d, view) } ?: 0 }
        val (l, t, r, b) = sides(px)
        view.setPadding(l, t, r, b)
    }

    val lp = view.layoutParams
    if (lp != null) {
        props["width"]?.let { dim(it, view, axis = true)?.let { lp.width = it } }
        props["height"]?.let { dim(it, view, axis = false)?.let { lp.height = it } }
        props["margin"]?.let { value ->
            if (lp is ViewGroup.MarginLayoutParams) {
                val px = NativeUiSpec.dims(value).map { it?.let { d -> dimOf(d, view) } ?: 0 }
                val (l, t, r, b) = sides(px)
                lp.setMargins(l, t, r, b)
            }
        }
        props["layout-gravity"]?.asText()?.let { value ->
            when (lp) {
                is LinearLayout.LayoutParams -> lp.gravity = gravity(value)
                is FrameLayout.LayoutParams -> lp.gravity = gravity(value)
            }
        }
        if (lp is LinearLayout.LayoutParams) props["weight"]?.asFloat()?.let { lp.weight = it }
        view.layoutParams = lp
    }

    props["min-width"]?.let { dim(it, view, axis = true)?.let(view::setMinimumWidth) }
    props["min-height"]?.let { dim(it, view, axis = false)?.let(view::setMinimumHeight) }

    if (view is TextView) {
        props["text-color"]?.let { color(it, palette)?.let { argb -> view.setTextColor(argb.toInt()) } }
        props["hint-color"]?.let { color(it, palette)?.let { argb -> view.setHintTextColor(argb.toInt()) } }
        props["text-size"]?.let { value ->
            NativeUiSpec.Dim.of(value)?.let { d ->
                val px =
                    if (d.kind == NativeUiSpec.Dim.Kind.SP || value !is String) {
                        d.value * view.resources.displayMetrics.scaledDensity
                    } else {
                        d.value * view.resources.displayMetrics.density
                    }
                view.setTextSize(TypedValue.COMPLEX_UNIT_PX, px)
            }
        }
        props["text-style"]?.asText()?.let { value ->
            val style =
                when {
                    "bold" in value && "italic" in value -> Typeface.BOLD_ITALIC
                    "bold" in value -> Typeface.BOLD
                    "italic" in value -> Typeface.ITALIC
                    else -> Typeface.NORMAL
                }
            view.setTypeface(view.typeface, style)
        }
        props["text-align"]?.asText()?.let { view.gravity = gravity(it) }
    }

    if (view is ImageView) {
        val tint = props["icon-color"] ?: props["icon-tint"]
        val tintColor = tint?.let { color(it, palette) }
        if (tint != null && (tintColor == null || tintColor == 0L)) {
            view.clearColorFilter()
        } else {
            tintColor?.let {
                view.imageTintList = null
                view.setColorFilter(it.toInt(), PorterDuff.Mode.SRC_IN)
            }
        }
        props["icon-size"]?.let { value ->
            NativeUiSpec.Dim.of(value)?.let { d ->
                val px = dimOf(d, view)
                val params = view.layoutParams ?: ViewGroup.LayoutParams(px, px)
                params.width = px
                params.height = px
                view.layoutParams = params
            }
        }
    }

    attachHooks(view, surface, matchedHooks.map { it.event }.toSet())
}

internal fun NativeUiLook.sides(px: List<Int>): IntArray =
    when (px.size) {
        1 -> intArrayOf(px[0], px[0], px[0], px[0])
        2 -> intArrayOf(px[1], px[0], px[1], px[0])
        else -> intArrayOf(px[0], px[1], px.getOrNull(2) ?: px[0], px.getOrNull(3) ?: px[1])
    }

internal fun NativeUiLook.capture(view: View): Original {
    val lp = view.layoutParams
    return Original(
        background = view.background,
        backgroundTint = view.backgroundTintList,
        alpha = view.alpha,
        visibility = view.visibility,
        elevation = view.elevation,
        translationX = view.translationX,
        translationY = view.translationY,
        rotation = view.rotation,
        scaleX = view.scaleX,
        scaleY = view.scaleY,
        clickable = view.isClickable,
        focusable = view.isFocusable,
        clipToOutline = view.clipToOutline,
        outlineProvider = view.outlineProvider,
        padding = intArrayOf(view.paddingLeft, view.paddingTop, view.paddingRight, view.paddingBottom),
        width = lp?.width ?: 0,
        height = lp?.height ?: 0,
        margins =
            (lp as? ViewGroup.MarginLayoutParams)?.let {
                intArrayOf(it.leftMargin, it.topMargin, it.rightMargin, it.bottomMargin)
            },
        gravity =
            when (lp) {
                is LinearLayout.LayoutParams -> lp.gravity
                is FrameLayout.LayoutParams -> lp.gravity
                else -> null
            },
        weight = (lp as? LinearLayout.LayoutParams)?.weight,
        minWidth = view.minimumWidth,
        minHeight = view.minimumHeight,
        text = (view as? TextView)?.text?.toString(),
        hint = (view as? TextView)?.hint?.toString(),
        textColor = (view as? TextView)?.textColors,
        hintColor = (view as? TextView)?.hintTextColors,
        textSize = (view as? TextView)?.textSize ?: 0f,
        typeface = (view as? TextView)?.typeface,
        viewGravity = (view as? TextView)?.gravity ?: Gravity.NO_GRAVITY,
        colorFilter = (view as? ImageView)?.colorFilter,
        imageTint = (view as? ImageView)?.imageTintList,
    )
}

internal fun NativeUiLook.restore(
    view: View,
    original: Original,
) {
    view.background = original.background
    view.backgroundTintList = original.backgroundTint
    view.alpha = original.alpha
    view.visibility = original.visibility
    view.elevation = original.elevation
    view.translationX = original.translationX
    view.translationY = original.translationY
    view.rotation = original.rotation
    view.scaleX = original.scaleX
    view.scaleY = original.scaleY
    view.isClickable = original.clickable
    view.isFocusable = original.focusable
    view.clipToOutline = original.clipToOutline
    view.outlineProvider = original.outlineProvider
    view.setPadding(original.padding[0], original.padding[1], original.padding[2], original.padding[3])

    val lp = view.layoutParams
    if (lp != null) {
        lp.width = original.width
        lp.height = original.height
        if (lp is ViewGroup.MarginLayoutParams && original.margins != null) {
            lp.setMargins(original.margins[0], original.margins[1], original.margins[2], original.margins[3])
        }
        when {
            lp is LinearLayout.LayoutParams && original.gravity != null -> lp.gravity = original.gravity
            lp is FrameLayout.LayoutParams && original.gravity != null -> lp.gravity = original.gravity
        }
        if (lp is LinearLayout.LayoutParams && original.weight != null) lp.weight = original.weight
        view.layoutParams = lp
    }
    view.minimumWidth = original.minWidth
    view.minimumHeight = original.minHeight

    if (view is TextView) {
        if (original.text != null) view.text = original.text
        if (original.hint != null) view.hint = original.hint
        if (original.textColor != null) view.setTextColor(original.textColor)
        if (original.hintColor != null) view.setHintTextColor(original.hintColor)
        if (original.textSize > 0) view.setTextSize(TypedValue.COMPLEX_UNIT_PX, original.textSize)
        if (original.typeface != null) view.typeface = original.typeface
        view.gravity = original.viewGravity
    }
    if (view is ImageView) {
        view.colorFilter = original.colorFilter
        view.imageTintList = original.imageTint
    }
}
