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
import org.luaj.vm2.LuaFunction
import org.luaj.vm2.LuaValue
import org.luaj.vm2.lib.jse.CoerceJavaToLua
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.roundToInt

/**
 * Applies look.toml and ui.lua to RunaForma's existing views. It walks the real
 * view hierarchy, matches native ids and classes, and changes their layout and
 * drawables in place. No replacement activity, screen or renderer is involved.
 */
object NativeUiLook {
    internal data class Watched(
        val activity: Activity?,
        val surface: String?,
        val listener: ViewTreeObserver.OnGlobalLayoutListener,
    )

    internal data class Original(
        val background: Drawable?,
        val backgroundTint: ColorStateList?,
        val alpha: Float,
        val visibility: Int,
        val elevation: Float,
        val translationX: Float,
        val translationY: Float,
        val rotation: Float,
        val scaleX: Float,
        val scaleY: Float,
        val clickable: Boolean,
        val focusable: Boolean,
        val clipToOutline: Boolean,
        val outlineProvider: ViewOutlineProvider?,
        val padding: IntArray,
        val width: Int,
        val height: Int,
        val margins: IntArray?,
        val gravity: Int?,
        val weight: Float?,
        val minWidth: Int,
        val minHeight: Int,
        val text: String?,
        val hint: String?,
        val textColor: ColorStateList?,
        val hintColor: ColorStateList?,
        val textSize: Float,
        val typeface: Typeface?,
        val viewGravity: Int,
        val colorFilter: ColorFilter?,
        val imageTint: ColorStateList?,
    )

    /** One touch listener per hooked native view; it observes gestures without consuming RunaForma's own actions. */
    internal class HookState {
        val events = HashSet<String>()
        var owner = WeakReference<View>(null)
        var surfaceName = ""
        var downX = 0f
        var downY = 0f
        var longFired = false
        var attached = false
        var previousTouch: View.OnTouchListener? = null
        val handler = Handler(Looper.getMainLooper())
        val longPress =
            Runnable {
                val view = owner.get()
                if (view != null && !longFired && "long-click" in events) {
                    longFired = true
                    NativeUiLook.invokeHooks("long-click", view, surfaceName, "long-click", downX, downY)
                }
            }
    }

    internal data class Hook(
        val event: String,
        val selector: NativeUiSpec.Selector,
        val surface: String,
        val fn: LuaFunction,
    )

    internal val watched = Collections.synchronizedMap(WeakHashMap<View, Watched>())
    internal var spec: NativeUiSpec.Spec = NativeUiSpec.Spec.EMPTY
    internal var scriptRules: List<NativeUiSpec.Rule> = emptyList()
    internal val hooks = mutableListOf<Hook>()
    internal val directOriginals = Collections.synchronizedMap(WeakHashMap<View, Original>())
    internal val directAdapters = Collections.synchronizedMap(WeakHashMap<ArrayAdapter<String>, List<String>>())
    internal val pendingWindowActions = mutableListOf<(MainActivityIn) -> Unit>()
    internal var active: WeakReference<Activity>? = null

    /** Runtime Lua errors are handed to the store so they land in errors.txt. */
    var onScriptError: (String) -> Unit = {}

    internal fun entries(): List<Pair<View, Watched>> =
        synchronized(watched) { watched.map { it.key to it.value } }

    /** Called once by the Application; the one runtime owns the store, the applier and the Lua API. */
    fun install(
        app: Application,
        store: NativeUiStore,
        taskbar: TaskBarStore,
    ) {
        spec = store.spec
        store.onExternalChange = ::setSpec
        store.attachApi(NativeUiApi(app, taskbar))
        app.registerActivityLifecycleCallbacks(
            object : Application.ActivityLifecycleCallbacks {
                override fun onActivityCreated(
                    activity: Activity,
                    savedInstanceState: Bundle?,
                ) {
                    activity.window.decorView.post { watch(activity, activity.window.decorView) }
                }

                override fun onActivityStarted(activity: Activity) = Unit

                override fun onActivityResumed(activity: Activity) {
                    active = WeakReference(activity)
                    flushPendingWindowActions(activity)
                    refresh()
                }

                override fun onActivityPaused(activity: Activity) = Unit

                override fun onActivityStopped(activity: Activity) = Unit

                override fun onActivitySaveInstanceState(
                    activity: Activity,
                    outState: Bundle,
                ) = Unit

                override fun onActivityDestroyed(activity: Activity) {
                    if (active?.get() === activity) active = null
                    synchronized(watched) {
                        val dead = watched.filter { it.value.activity === activity }
                        for ((view, entry) in dead) {
                            runCatching { view.viewTreeObserver.removeOnGlobalLayoutListener(entry.listener) }
                            watched.remove(view)
                        }
                    }
                }
            },
        )
    }

    /** Watches a popup window's own root; the caller names its native surface. */
    fun popup(
        root: View,
        surface: String,
    ) {
        root.post { watch(null, root, surface) }
    }

    fun currentActivity(): Activity? = active?.get()

    /** Runs a window action now, or after RunaForma home resumes; scripts can start before it does. */
    fun whenMainReady(action: (MainActivityIn) -> Unit) {
        val activity = currentActivity()
        if (activity is MainActivityIn) {
            action(activity)
        } else {
            synchronized(pendingWindowActions) { pendingWindowActions += action }
        }
    }

    /** Reapplies after an agent edit, without waiting for the next layout pass. */
    fun refresh() {
        for ((root, entry) in entries()) apply(root, entry.surface ?: entry.activity?.let(this@NativeUiLook::surfaceOf))
    }

    /** Drops Lua-added rules and hooks so a deleted script restores RunaForma's own look. */
    fun clearScript() {
        if (scriptRules.isEmpty() && hooks.isEmpty() && directOriginals.isEmpty() && directAdapters.isEmpty()) return
        scriptRules = emptyList()
        hooks.clear()
        synchronized(pendingWindowActions) { pendingWindowActions.clear() }
        restoreDirect()
        for ((view, _) in entries()) {
            (view.getTag(R.id.native_ui_hooks) as? HookState)?.let { state ->
                state.handler.removeCallbacks(state.longPress)
                state.events.clear()
                if (state.attached) {
                    view.setOnTouchListener(state.previousTouch)
                    state.attached = false
                    state.previousTouch = null
                }
            }
        }
        refresh()
    }

    /** Lua's direct view setters capture their original state here so deleting the script can undo them. */
    fun rememberDirect(view: View) {
        synchronized(directOriginals) {
            if (!directOriginals.containsKey(view)) directOriginals[view] = capture(view)
        }
    }

    /** Lua's adapter edits are captured here so deleting the script restores RunaForma's own data. */
    fun rememberAdapter(adapter: ArrayAdapter<String>) {
        synchronized(directAdapters) {
            if (!directAdapters.containsKey(adapter)) {
                directAdapters[adapter] = (0 until adapter.count).map { adapter.getItem(it).toString() }
            }
        }
    }

    fun addScriptRule(rule: NativeUiSpec.Rule) {
        scriptRules = scriptRules + rule
        refresh()
    }

    fun setHook(
        event: String,
        match: String,
        surface: String,
        fn: LuaFunction,
    ) {
        val selector =
            NativeUiSpec.selector(match)
                ?: throw IllegalArgumentException("match must start with id:, class: or text:")
        setHook(event, selector, surface, fn)
    }

    fun setHook(
        event: String,
        selector: NativeUiSpec.Selector,
        surface: String,
        fn: LuaFunction,
    ) {
        hooks += Hook(event.lowercase(), selector, surface, fn)
        refresh()
    }

    fun idOf(view: View): String? =
        view.takeIf { it.id != View.NO_ID && it.resources != null }?.let {
            runCatching { it.resources.getResourceEntryName(it.id) }.getOrNull()
        }

    /** Public surface lookup for Lua handles; walks parents when a child has no id of its own. */
    fun surfaceOfView(view: View): String {
        var current: View? = view
        while (current != null) {
            val found = surfaceOf(current, "")
            if (found.isNotEmpty()) return found
            current = current.parent as? View
        }
        return "dialog"
    }

    /** All matching native views, from the roots currently attached to this runtime. */
    fun findViews(
        selector: NativeUiSpec.Selector,
        surface: String,
    ): List<View> {
        val found = LinkedHashSet<View>()
        for ((root, entry) in entries()) {
            collect(root, entry.surface ?: entry.activity?.let(this@NativeUiLook::surfaceOf) ?: "dialog", selector, surface, found)
        }
        return found.toList()
    }

    fun setSpec(next: NativeUiSpec.Spec) {
        spec = next
        refresh()
    }

    internal fun Any.asFloat(): Float? = (this as? Number)?.toFloat() ?: (this as? String)?.toFloatOrNull()

    internal fun Any.asBool(): Boolean? = this as? Boolean

    internal fun Any.asText(): String? = (this as? String)?.trim()?.lowercase()
}
