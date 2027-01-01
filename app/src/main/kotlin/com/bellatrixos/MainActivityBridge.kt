package com.bellatrixos
import android.content.Context
import android.content.DialogInterface
import android.content.pm.PackageManager
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import android.widget.TextClock
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.ActivityResultCallback
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.core.graphics.Insets
import androidx.core.view.OnApplyWindowInsetsListener
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.RecyclerView
import com.bellatrixos.app_installer.Installer
import com.bellatrixos.context_menu.UIContextMenu
import com.bellatrixos.context_menu.UIMenuItem
import com.bellatrixos.desktop.DesktopAdapter
import com.bellatrixos.desktop.DesktopDB
import com.bellatrixos.desktop.DesktopItem
import com.bellatrixos.interfaces.MainActivityIn
import com.bellatrixos.searchapp.OnSettingsItemClickListener
import com.bellatrixos.startmenu.StartMenuAdapter
import com.bellatrixos.startmenu.StartMenuItem
import com.bellatrixos.startmenu.listeners.StartMenuTextWatcher
import com.bellatrixos.startmenu.StartMenuViews
import com.bellatrixos.startmenu.interfaces.OnStartMenuItemClickListener
import com.bellatrixos.taskbar.TaskBarAdapter
import com.bellatrixos.taskbar.center_action.ActionCenter
import com.bellatrixos.taskbar.center_more_icons.DialogMoreIcons
import com.bellatrixos.taskbar.utils.ObservableList
import com.bellatrixos.taskbar.TaskBarItem
import com.bellatrixos.variables.Global
import com.bellatrixos.widgets.FilesRecyclerView
import com.bellatrixos.widgets.TaskbarBtn
import com.bellatrixos.widgets.UIProgressCircular
import com.bellatrixos.windows.InsetManager
import com.bellatrixos.windows.dialogs.UIDialog
import com.bellatrixos.windows.dialogs.UIDialogNative
import com.bellatrixos.windows.dialogs.UIDialogProperties
import com.bellatrixos.windows.drivers.Printer
import com.bellatrixos.windows.drivers.battery.Battery
import com.bellatrixos.windows.drivers.battery.BatteryReceiver
import com.bellatrixos.windows.drivers.battery.BatteryState
import com.bellatrixos.windows.drivers.network.NetworkMonitor
import com.bellatrixos.windows.files.FileExtensions
import com.bellatrixos.windows.files.FileIntent
import com.bellatrixos.windows.files.clipboard.ClipboardItem
import com.bellatrixos.windows.files.clipboard.Clipboards
import com.bellatrixos.windows.icons.IconEngine
import com.bellatrixos.windows.installed_apps.AppsDatabase
import com.bellatrixos.windows.installed_apps.InstalledAppsDB
import com.bellatrixos.windows.installed_apps.IntentSites
import com.google.android.material.bottomsheet.BottomSheetBehavior
import java.io.File

/**
 * Jembatan untuk field/method MainActivity yang belum ada di port Kotlin.
 * Nama tetap dipakai lewat reflect agar file turunan tetap compile mandiri.
 */
internal object MainActivityBridge {
    @Suppress("UNCHECKED_CAST")
    fun <T> get(target: MainActivity, name: String): T? = runCatching {
        val field = target.javaClass.getField(name)
        field.isAccessible = true
        field.get(target) as? T
    }.getOrNull()

    fun set(target: MainActivity, name: String, value: Any?) {
        runCatching {
            val field = target.javaClass.getField(name)
            field.isAccessible = true
            field.set(target, value)
        }
    }

    fun call(target: MainActivity, name: String, vararg args: Any?) {
        runCatching {
            target.javaClass.methods.firstOrNull {
                it.name == name && it.parameterCount == args.size
            }?.invoke(target, *args)
        }
    }

    fun callField(target: MainActivity, fieldName: String, methodName: String, vararg args: Any?) {
        runCatching {
            val field = target.javaClass.getField(fieldName)
            field.isAccessible = true
            val value = field.get(target)
            if (value != null) {
                value.javaClass.methods.firstOrNull {
                    it.name == methodName && it.parameterCount == args.size
                }?.invoke(value, *args)
            }
        }
    }

    fun outer(obj: Any?): MainActivity? = when (obj) {
        is MainActivity -> obj
        null -> null
        else -> runCatching {
            val field = obj.javaClass.getDeclaredField("this$0")
            field.isAccessible = true
            field.get(obj) as? MainActivity
        }.getOrNull()
    }

    /** MainActivity sudah mengimplementasikan MainActivityIn; tidak perlu proxy reflection. */
    fun asIn(target: MainActivity): MainActivityIn = target

    private fun defaultValue(type: Class<*>): Any? = when (type) {
        java.lang.Boolean.TYPE -> false
        java.lang.Integer.TYPE -> 0
        java.lang.Long.TYPE -> 0L
        java.lang.Float.TYPE -> 0.0f
        java.lang.Double.TYPE -> 0.0
        java.lang.Character.TYPE -> '\u0000'
        java.lang.Byte.TYPE -> 0.toByte()
        java.lang.Short.TYPE -> 0.toShort()
        else -> null
    }
}

internal var MainActivity.W: Context
    get() = MainActivityBridge.get(this, "W") ?: this
    set(value) = MainActivityBridge.set(this, "W", value)

internal var MainActivity.V: Int
    get() = MainActivityBridge.get(this, "V") ?: 0
    set(value) = MainActivityBridge.set(this, "V", value)

internal var MainActivity.Q0: View
    get() = MainActivityBridge.get(this, "Q0") ?: View(this)
    set(value) = MainActivityBridge.set(this, "Q0", value)

internal var MainActivity.G0: TextClock?
    get() = MainActivityBridge.get(this, "G0")
    set(value) = MainActivityBridge.set(this, "G0", value)

internal var MainActivity.F0: ImageView
    get() = MainActivityBridge.get(this, "F0") ?: ImageView(this)
    set(value) = MainActivityBridge.set(this, "F0", value)

internal var MainActivity.k0: NetworkMonitor?
    get() = MainActivityBridge.get(this, "k0")
    set(value) = MainActivityBridge.set(this, "k0", value)

internal var MainActivity.Z: View
    get() = MainActivityBridge.get(this, "Z") ?: View(this)
    set(value) = MainActivityBridge.set(this, "Z", value)

internal var MainActivity.i0: UIContextMenu
    get() = MainActivityBridge.get(this, "i0") ?: UIContextMenu(this)
    set(value) = MainActivityBridge.set(this, "i0", value)

internal var MainActivity.j0: UIContextMenu
    get() = MainActivityBridge.get(this, "j0") ?: UIContextMenu(this)
    set(value) = MainActivityBridge.set(this, "j0", value)

internal var MainActivity.p0: DesktopAdapter
    get() = MainActivityBridge.get(this, "p0") ?: DesktopAdapter(this)
    set(value) = MainActivityBridge.set(this, "p0", value)

internal var MainActivity.q0: FilesRecyclerView
    get() = MainActivityBridge.get(this, "q0") ?: FilesRecyclerView(this)
    set(value) = MainActivityBridge.set(this, "q0", value)

internal var MainActivity.t0: TaskBarAdapter
    get() = MainActivityBridge.get(this, "t0") ?: TaskBarAdapter(this, mutableListOf())
    set(value) = MainActivityBridge.set(this, "t0", value)

internal var MainActivity.C0: ObservableList<TaskBarItem>
    get() = MainActivityBridge.get(this, "C0") ?: ObservableList()
    set(value) = MainActivityBridge.set(this, "C0", value)

internal var MainActivity.u0: RecyclerView
    get() = MainActivityBridge.get(this, "u0") ?: RecyclerView(this)
    set(value) = MainActivityBridge.set(this, "u0", value)

internal var MainActivity.A0: LinearLayout
    get() = MainActivityBridge.get(this, "A0") ?: LinearLayout(this)
    set(value) = MainActivityBridge.set(this, "A0", value)

internal var MainActivity.B0: LinearLayout?
    get() = MainActivityBridge.get(this, "B0")
    set(value) = MainActivityBridge.set(this, "B0", value)

internal var MainActivity.I0: CoordinatorLayout
    get() = MainActivityBridge.get(this, "I0") ?: CoordinatorLayout(this)
    set(value) = MainActivityBridge.set(this, "I0", value)

internal var MainActivity.U0: BottomSheetBehavior<*>
    get() = MainActivityBridge.get(this, "U0") ?: error("MainActivity.U0 belum tersedia")
    set(value) = MainActivityBridge.set(this, "U0", value)

internal var MainActivity.S0: StartMenuViews
    get() = MainActivityBridge.get(this, "S0") ?: StartMenuViews(RelativeLayout(this))
    set(value) = MainActivityBridge.set(this, "S0", value)

internal var MainActivity.M0: StartMenuAdapter?
    get() = MainActivityBridge.get(this, "M0")
    set(value) = MainActivityBridge.set(this, "M0", value)

internal var MainActivity.T0: StartMenuTextWatcher?
    get() = MainActivityBridge.get<StartMenuTextWatcher?>(this, "T0")
    set(value) = MainActivityBridge.set(this, "T0", value)

internal var MainActivity.J0: MutableList<StartMenuItem>
    get() = MainActivityBridge.get(this, "J0") ?: mutableListOf()
    set(value) = MainActivityBridge.set(this, "J0", value)

internal var MainActivity.e1: ActionCenter?
    get() = MainActivityBridge.get(this, "e1")
    set(value) = MainActivityBridge.set(this, "e1", value)

internal var MainActivity.f0: View
    get() = MainActivityBridge.get(this, "f0") ?: View(this)
    set(value) = MainActivityBridge.set(this, "f0", value)

internal var MainActivity.g1: DialogMoreIcons?
    get() = MainActivityBridge.get(this, "g1")
    set(value) = MainActivityBridge.set(this, "g1", value)

internal var MainActivity.w0: TaskbarBtn
    get() = MainActivityBridge.get(this, "w0") ?: TaskbarBtn(this)
    set(value) = MainActivityBridge.set(this, "w0", value)

internal var MainActivity.v0: TaskbarBtn
    get() = MainActivityBridge.get(this, "v0") ?: TaskbarBtn(this)
    set(value) = MainActivityBridge.set(this, "v0", value)

internal var MainActivity.s0: View
    get() = MainActivityBridge.get(this, "s0") ?: View(this)
    set(value) = MainActivityBridge.set(this, "s0", value)

internal var MainActivity.r0: RelativeLayout
    get() = MainActivityBridge.get(this, "r0") ?: RelativeLayout(this)
    set(value) = MainActivityBridge.set(this, "r0", value)

internal var MainActivity.d0: ImageView
    get() = MainActivityBridge.get(this, "d0") ?: ImageView(this)
    set(value) = MainActivityBridge.set(this, "d0", value)

internal var MainActivity.g0: ViewGroup
    get() = MainActivityBridge.get(this, "g0") ?: LinearLayout(this)
    set(value) = MainActivityBridge.set(this, "g0", value)

internal var MainActivity.l0: View
    get() = MainActivityBridge.get(this, "l0") ?: View(this)
    set(value) = MainActivityBridge.set(this, "l0", value)

internal var MainActivity.m0: View
    get() = MainActivityBridge.get(this, "m0") ?: View(this)
    set(value) = MainActivityBridge.set(this, "m0", value)

internal var MainActivity.n0: View
    get() = MainActivityBridge.get(this, "n0") ?: View(this)
    set(value) = MainActivityBridge.set(this, "n0", value)

internal var MainActivity.o0: View
    get() = MainActivityBridge.get(this, "o0") ?: View(this)
    set(value) = MainActivityBridge.set(this, "o0", value)

internal var MainActivity.z0: ImageView?
    get() = MainActivityBridge.get(this, "z0")
    set(value) = MainActivityBridge.set(this, "z0", value)

internal var MainActivity.U: View
    get() = MainActivityBridge.get(this, "U") ?: View(this)
    set(value) = MainActivityBridge.set(this, "U", value)

internal var MainActivity.P0: View
    get() = MainActivityBridge.get(this, "P0") ?: View(this)
    set(value) = MainActivityBridge.set(this, "P0", value)

internal var MainActivity.O0: UIProgressCircular
    get() = MainActivityBridge.get(this, "O0") ?: UIProgressCircular(this)
    set(value) = MainActivityBridge.set(this, "O0", value)

internal var MainActivity.Y0: ImageView
    get() = MainActivityBridge.get(this, "Y0") ?: ImageView(this)
    set(value) = MainActivityBridge.set(this, "Y0", value)

internal var MainActivity.d1: TextView
    get() = MainActivityBridge.get(this, "d1") ?: TextView(this)
    set(value) = MainActivityBridge.set(this, "d1", value)

internal var MainActivity.L0: RelativeLayout
    get() = MainActivityBridge.get(this, "L0") ?: RelativeLayout(this)
    set(value) = MainActivityBridge.set(this, "L0", value)

internal var MainActivity.R0: LinearLayout
    get() = MainActivityBridge.get(this, "R0") ?: LinearLayout(this)
    set(value) = MainActivityBridge.set(this, "R0", value)

internal var MainActivity.V0: TextView
    get() = MainActivityBridge.get(this, "V0") ?: TextView(this)
    set(value) = MainActivityBridge.set(this, "V0", value)

internal var MainActivity.W0: TextView
    get() = MainActivityBridge.get(this, "W0") ?: TextView(this)
    set(value) = MainActivityBridge.set(this, "W0", value)

internal var MainActivity.a1: ImageView
    get() = MainActivityBridge.get(this, "a1") ?: ImageView(this)
    set(value) = MainActivityBridge.set(this, "a1", value)

internal var MainActivity.b1: TextView
    get() = MainActivityBridge.get(this, "b1") ?: TextView(this)
    set(value) = MainActivityBridge.set(this, "b1", value)

internal var MainActivity.c1: TextView
    get() = MainActivityBridge.get(this, "c1") ?: TextView(this)
    set(value) = MainActivityBridge.set(this, "c1", value)

internal var MainActivity.b0: Boolean
    get() = MainActivityBridge.get(this, "b0") ?: false
    set(value) = MainActivityBridge.set(this, "b0", value)

internal var MainActivity.c0: Boolean
    get() = MainActivityBridge.get(this, "c0") ?: false
    set(value) = MainActivityBridge.set(this, "c0", value)

internal var MainActivity.j1: OnBackPressedCallback?
    get() = MainActivityBridge.get(this, "j1")
    set(value) = MainActivityBridge.set(this, "j1", value)

internal fun MainActivity.c0Call(str: String, str2: String?) {
    MainActivityBridge.call(this, "c0", str, str2)
}

internal fun MainActivity.c0(str: String, str2: String?) {
    c0Call(str, str2)
}

internal fun MainActivity.t(view: View?, i2: Int) {
    MainActivityBridge.call(this, "t", view, i2)
}

internal fun MainActivity.n0(item: DesktopItem?) {
    MainActivityBridge.call(this, "n0", item)
}

internal fun MainActivity.s(str: String) {
    MainActivityBridge.call(this, "s", str)
}

internal fun MainActivity.A0(z: Boolean) {
    MainActivityBridge.call(this, "A0", z)
}

internal fun MainActivity.y0(): Boolean =
    runCatching { javaClass.getMethod("y0").invoke(this) as? Boolean }.getOrNull() == true

internal fun MainActivity.M(str: String?, item: StartMenuItem?, str2: String?) {
    // MainActivity.M's third parameter is non-null; reflection would otherwise pass null and crash.
    MainActivityBridge.call(this, "M", str, item, str2 ?: "")
}

internal fun MainActivity.z0(i2: Int) {
    MainActivityBridge.call(this, "z0", i2)
}

internal fun MainActivity.f(): Context? =
    runCatching { javaClass.getMethod("f").invoke(this) as? Context }.getOrNull()

internal fun MainActivity.p0Call(btn: TaskbarBtn?) {
    MainActivityBridge.call(this, "p0", btn)
}

internal fun MainActivity.p0(btn: TaskbarBtn?) {
    p0Call(btn)
}
