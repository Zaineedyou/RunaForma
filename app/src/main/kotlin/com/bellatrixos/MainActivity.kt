package com.bellatrixos

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.view.animation.AnimationUtils
import android.widget.EditText
import android.widget.Filter
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.RadioGroup
import android.widget.RelativeLayout
import android.widget.TextClock
import android.widget.TextView
import android.widget.Toast

import androidx.activity.OnBackPressedCallback
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.FragmentTransaction
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bellatrixos.app_explorer.UIExplorer
import com.bellatrixos.app_installer.IconManager
import com.bellatrixos.app_installer.Installer
import com.bellatrixos.app_settings.fragments.SoundSettingsClick
import com.bellatrixos.app_settings.searchbar.SuggestionItem
import com.bellatrixos.context_menu.UIContextMenu
import com.bellatrixos.database.SharedPrefs
import com.bellatrixos.desktop.DesktopAdapter
import com.bellatrixos.linux.LINUX_AGENT_TAG_PREFIX
import com.bellatrixos.linux.LINUX_APP_TAG_PREFIX
import com.bellatrixos.linux.LINUX_APP_PREFIX
import com.bellatrixos.desktop.DesktopDB
import com.bellatrixos.desktop.DesktopItem
import com.bellatrixos.interfaces.MainActivityIn
import com.bellatrixos.interfaces.SaveCallback
import com.bellatrixos.searchapp.SearchApp
import com.bellatrixos.searchapp.SearchAppAdapter
import com.bellatrixos.searchapp.SearchItem
import com.bellatrixos.startmenu.StartMenu
import com.bellatrixos.startmenu.StartMenuAdapter
import com.bellatrixos.startmenu.StartMenuItem
import com.bellatrixos.system.registerNotExported
import com.bellatrixos.startmenu.StartMenuViews
import com.bellatrixos.startmenu.listeners.StartMenuTextWatcher
import com.bellatrixos.taskbar.TaskBar
import com.bellatrixos.taskbar.TaskBarAdapter
import com.bellatrixos.taskbar.TaskBarDB
import com.bellatrixos.taskbar.TaskBarItem
import com.bellatrixos.taskbar.center_action.ActionCenter
import com.bellatrixos.taskbar.center_more_icons.DialogMoreIcons
import com.bellatrixos.taskbar.center_widgets.WidgetCenter
import com.bellatrixos.taskbar.center_widgets.WidgetManager
import com.bellatrixos.taskbar.center_widgets.callbacks.WidgetBindCallback
import com.bellatrixos.taskbar.utils.HorizontalDragCallback
import com.bellatrixos.taskbar.utils.ObservableList
import com.bellatrixos.theme.AccentTheme
import com.bellatrixos.theme.ColorMode
import com.bellatrixos.theme.CustomAccent
import com.bellatrixos.ui.BrowserPages
import com.bellatrixos.ui.WidgetAsks
import com.bellatrixos.ui.nativeui.GlobalKeys
import com.bellatrixos.ui.keyPressed
import com.bellatrixos.ui.keysFocused
import com.bellatrixos.ui.keysStartAgain
import com.bellatrixos.ui.movesFocus
import com.bellatrixos.variables.Global
import com.bellatrixos.wallpaper.Default
import com.bellatrixos.wallpaper.WallpaperVideoManager
import com.bellatrixos.widgets.FilesRecyclerView
import com.bellatrixos.widgets.OwlNativeSurfaces
import com.bellatrixos.widgets.TaskbarBtn
import com.bellatrixos.widgets.UINotification
import com.bellatrixos.widgets.UIProgressCircular
import com.bellatrixos.windows.InsetManager
import com.bellatrixos.windows.Window
import com.bellatrixos.windows.WindowSize
import com.bellatrixos.windows.Windows
import com.bellatrixos.windows.blur.UIBlur
import com.bellatrixos.windows.blur.UIBlurImage
import com.bellatrixos.windows.config.Languages
import com.bellatrixos.windows.config.LogonController
import com.bellatrixos.windows.config.Themes
import com.bellatrixos.windows.config.UIPermissions
import com.bellatrixos.windows.dialogs.Dialogs
import com.bellatrixos.windows.drivers.battery.BatteryReceiver
import com.bellatrixos.windows.drivers.network.NetworkMonitor
import com.bellatrixos.windows.drivers.volume.OnVolumeChangeListener
import com.bellatrixos.windows.drivers.volume.UIVolume
import com.bellatrixos.windows.drivers.volume.VolumeObserver
import com.bellatrixos.windows.files.FileIntent
import com.bellatrixos.windows.files.clipboard.ClipboardItem
import com.bellatrixos.windows.files.clipboard.Clipboards
import com.bellatrixos.windows.files.operations.FileOperations
import com.bellatrixos.windows.installed_apps.AppsDatabase
import com.bellatrixos.windows.installed_apps.InstalledAppsDB
import com.bellatrixos.windows.installed_apps.IntentApps
import com.bellatrixos.windows.installed_apps.IntentSites
import com.bellatrixos.windows.installed_apps.dialogs.DialogAppEdit
import com.bellatrixos.windows.installed_apps.models.AppDataDBItem
import com.bellatrixos.windows.installed_apps.models.InstalledApp
import com.bellatrixos.windows.navigation.Navigation
import com.bellatrixos.windows.switcher.UIInstanceSwitcher
import com.google.android.material.bottomsheet.BottomSheetBehavior
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.ArrayList
import java.util.Locale
import java.util.Objects

class MainActivity : AppCompatActivity(), MainActivityIn, OnVolumeChangeListener {
    internal val asks = WidgetAsks(this)
    @JvmField var A0: LinearLayout? = null
    @JvmField var B0: LinearLayout? = null
    @JvmField var D0: RecyclerView? = null
    @JvmField var E0: EditText? = null
    @JvmField var F0: ImageButton? = null
    @JvmField var G0: TextClock? = null
    @JvmField var H0: FrameLayout? = null
    @JvmField var I0: CoordinatorLayout? = null
    @JvmField var K0: RecyclerView? = null
    @JvmField var L0: RelativeLayout? = null
    @JvmField var M0: StartMenuAdapter? = null
    @JvmField var N0: SearchAppAdapter? = null
    @JvmField var O0: UIProgressCircular? = null
    @JvmField var P0: LinearLayout? = null
    @JvmField var Q0: LinearLayout? = null
    internal var pendingSettingsPage: String? = null
    @JvmField var S0: StartMenuViews? = null
    @JvmField var T0: StartMenuTextWatcher? = null
    @JvmField var U: View? = null
    @JvmField var U0: BottomSheetBehavior<*>? = null
    @JvmField var V: Int = 0
    @JvmField var V0: TextView? = null
    @JvmField var W: MainActivity? = null
    @JvmField var W0: TextView? = null
    @JvmField var X: Context? = null
    @JvmField var X0: ImageView? = null
    @JvmField var Y: View? = null
    @JvmField var Y0: ImageView? = null
    @JvmField var Z: View? = null
    @JvmField var Z0: BottomSheetBehavior.BottomSheetCallback? = null
    @JvmField var a0: FragmentManager? = null
    @JvmField var a1: ImageView? = null
    @JvmField var b1: TextView? = null
    @JvmField var c1: TextView? = null
    @JvmField var d0: ImageView? = null

    /** Keeps home's background in step with Android's own wallpaper. */
    internal var wallpaperChanged: BroadcastReceiver? = null
    @JvmField var d1: TextView? = null
    @JvmField var e1: ActionCenter? = null
    @JvmField var f0: ViewGroup? = null
    @JvmField var f1: WidgetCenter? = null
    @JvmField var g0: ViewGroup? = null
    @JvmField var g1: DialogMoreIcons? = null
    @JvmField var h0: ViewGroup? = null
    @JvmField var i0: UIContextMenu? = null
    @JvmField var i1: AppInstallReceiver? = null
    @JvmField var j0: UIContextMenu? = null
    @JvmField var j1: OnBackPressedCallback? = null
    @JvmField var k0: NetworkMonitor? = null
    @JvmField var k1: ActivityResultLauncher<Intent>? = null
    @JvmField var l0: View? = null
    @JvmField var l1: WallpaperVideoManager? = null
    @JvmField var m0: View? = null
    @JvmField var m1: PlayerView? = null
    @JvmField var n0: View? = null
    @JvmField var n1: LogonController? = null
    @JvmField var o0: View? = null
    @JvmField var o1: View? = null
    @JvmField var p0: DesktopAdapter? = null
    @JvmField var q0: FilesRecyclerView? = null
    @JvmField var q1: BatteryReceiver? = null
    @JvmField var r0: RelativeLayout? = null
    @JvmField var r1: VolumeObserver? = null
    @JvmField var s1: ActivityResultLauncher<Intent>? = null
    @JvmField var t0: TaskBarAdapter? = null
    @JvmField var t1: Int = -1
    @JvmField var u0: RecyclerView? = null
    @JvmField var v0: TaskbarBtn? = null
    @JvmField var w0: TaskbarBtn? = null
    @JvmField var x0: ImageView? = null
    @JvmField var y0: ImageView? = null
    @JvmField var z0: ImageView? = null

    @JvmField var b0: Boolean = false
    @JvmField var c0: Boolean = false
    @JvmField var e0: Bitmap? = null
    @JvmField val C0: ObservableList<TaskBarItem> = ObservableList()
    @JvmField var J0: ArrayList<Any?>? = null
    @JvmField var h1: Boolean = false
    @JvmField val p1: String = "TARGET_TASKBAR"

    companion object {
        /** Runtime fallback: open RunaForma Settings at this nav id once home is up. */
        const val EXTRA_SETTINGS_PAGE = "bellatrix_settings_page"

        @JvmField
        val u1: IntentFilter = IntentFilter("android.intent.action.BATTERY_CHANGED")
    }

    /* Inner class MainActivity$1 (nama kelas tidak valid). */
    inner class AnonymousClass1(@JvmField val u: Bundle?) : ViewTreeObserver.OnGlobalLayoutListener {
        override fun onGlobalLayout() {
            val mainActivity = this@MainActivity
            mainActivity.f0?.viewTreeObserver?.removeOnGlobalLayoutListener(this)
            Themes.a(mainActivity.W ?: mainActivity, mainActivity.G())
            val mainActivity2 = mainActivity.W
            Windows.f4881d = mainActivity.a0
            Windows.f4880a = mainActivity2!!.resources.getDimensionPixelSize(R.dimen.taskbar_height)
            val mainActivity3 = mainActivity.W!!
            val viewGroup = mainActivity.h0!!
            WindowSize.f4872d = Handler(Looper.getMainLooper())
            WindowSize.f4871a = viewGroup.width
            val height = viewGroup.height
            WindowSize.b = height
            val f2 = height.toFloat()
            val f3 = Windows.f4880a.toFloat()
            WindowSize.f4873e = (0.95f * f2) - f3
            WindowSize.f4874f = (f2 * 0.9f) - f3
            WindowSize.g = (WindowSize.f4871a.toDouble() * 0.82).toInt()
            WindowSize.f4875h = (height.toDouble() * 0.86).toInt()
            WindowSize.l = mainActivity3.resources.getDimensionPixelSize(R.dimen.ui_5dp)
            WindowSize.f4877k = mainActivity3.resources.getDimensionPixelSize(R.dimen.app_window_margin)
            mainActivity3.resources.getDimensionPixelSize(R.dimen.ui_12dp)
            WindowSize.m = (WindowSize.b + Windows.f4880a) - WindowSize.l
            // Floating windows follow the window layer from here on, including when the phone turns.
            WindowSize.follow(viewGroup)
            if (Global.f4840h && Global.g) {
                ViewCompat.setOnApplyWindowInsetsListener(mainActivity.f0!!, null)
            }
            mainActivity.f0?.post(TaskbarRestoreTask(this, this.u, 0))
            if (Global.t == null && Build.VERSION.SDK_INT >= 26) {
                Global.v = DateTimeFormatter.ofPattern("EEEE, d MMMM").withZone(ZoneId.systemDefault())
                Global.t = DateTimeFormatter.ofPattern("dd-MM-yyyy hh:mm a").withZone(ZoneId.systemDefault())
                Global.u = DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy").withZone(ZoneId.systemDefault())
            }
            val mainActivity4 = mainActivity.W!!
            if (Dialogs.f4892a == null) {
                Dialogs.f4892a = AnimationUtils.loadAnimation(mainActivity4, R.anim.center_action_open_up)
                Dialogs.c = AnimationUtils.loadAnimation(mainActivity4, R.anim.center_widgets_open)
            }
            if (Dialogs.b == null) {
                Dialogs.b = AnimationUtils.loadAnimation(mainActivity4, R.anim.center_action_close_down)
                Dialogs.f4893d = AnimationUtils.loadAnimation(mainActivity4, R.anim.center_widgets_close)
            }
            val mainActivity5 = mainActivity.W!!
            Languages.f4887a = mainActivity5.resources.getStringArray(R.array.language_codes)
            mainActivity5.resources.getStringArray(R.array.language_names)
            AppExecutors.c().postDelayed(StartMenuConfigTask(this, 0), 500L)
        }
    }

    override fun A(str: String) {
        val fragment = a0?.findFragmentByTag(str) as? UIFragment
        windowsCall("f", fragment, t0)
    }

    fun A0(z: Boolean) {
        this.b0 = z
        if (!z) {
            this.p0?.let { adapter ->
                adapter.y = false
                DesktopDB.c(adapter.E)
            }
        }
        this.A0?.visibility = View.VISIBLE
    }

    override fun C(str: String, str2: String, str3: String) {
        val mainActivity = this.W
        val startMenuAdapter = this.M0
        val desktopAdapter = this.p0
        InstalledAppsDB.a(mainActivity ?: this, str, str2, str3, 1)
        @Suppress("UNCHECKED_CAST")
        (AppsDatabase.f4954d as? MutableMap<String, AppDataDBItem?>)?.put(str, AppDataDBItem(str2, str3))
        startMenuAdapter?.A(1, str, str2)
        desktopAdapter?.A(1, str, str2)
    }

    override fun D(str: String) {
        Installer.a(str, this.M0, this.t0, this.p0, true)
    }

    override fun E(i2: Int) {
        val startMenuAdapter = this.M0
        startMenuAdapter?.E(i2)
        val textView = this.d1!!
        val mainActivity = this.W!!
        textView.text = mainActivity.getString(StartMenuAdapter.labelRes(i2))
    }

    override fun F() {
        if (this.c0) {
            this.O0?.a()
            this.M0?.D(DesktopSetupTask(this, 3))
        }
    }

    override fun G(): Bitmap? {
        if (this.e0 == null) {
            val mainActivity = this.W ?: this
            var bitmapDecodeResource: Bitmap? = null
            if (SharedPrefs.f4755a?.getBoolean("wallpaper_enabled", true) ?: true) {
                val string = SharedPrefs.f4755a?.getString("wallpaper_mini_path", "theme1") ?: "theme1"
                try {
                    val options = BitmapFactory.Options()
                    options.inPreferredConfig = Bitmap.Config.RGB_565
                    bitmapDecodeResource = BitmapFactory.decodeFile(string, options)
                } catch (_: Exception) {
                    bitmapDecodeResource = BitmapFactory.decodeResource(mainActivity.resources, R.drawable.theme_1_mini)
                }
            } else {
                bitmapDecodeResource = BitmapFactory.decodeResource(mainActivity.resources, R.drawable.theme_2_mini)
            }
            this.e0 = bitmapDecodeResource
        }
        return this.e0
    }

    override fun H(z: Boolean) {
        val desktopAdapter = this.p0 ?: return
        desktopAdapter.z = z
        desktopAdapter.notifyDataSetChanged()
    }

    override fun J() {
        val logonController: LogonController?
        val viewGroup = this.f0
        if (isFinishing || isDestroyed) {
            logonController = null
        } else {
            val handlerC = AppExecutors.c()
            val logonControllerArr = arrayOfNulls<LogonController>(1)
            val aVar = com.bellatrixos.windows.AppLaunchTask(logonControllerArr as Any, 1, this)
            val bVar = com.bellatrixos.windows.ShutdownScreenTask(logonControllerArr, this, viewGroup!!, handlerC, aVar, 1)
            logonController = LogonController(handlerC, bVar, aVar)
            logonControllerArr[0] = logonController
            handlerC.postDelayed(bVar, 800L)
        }
        this.n1 = logonController
    }

    override fun K(): Boolean {
        return this.b0
    }

    /** Opens a guest app by its desktop id from the drawer, a pin or a shortcut. */
    internal fun openLinuxApp(id: String) {
        val runtime = (application as App).runtime
        val app = runtime.linuxApps.apps.firstOrNull { it.id == id } ?: return
        runtime.launch(app)
    }

    override fun M(str: String, item: StartMenuItem?, str2: String) {
        openStartMenuEntry(str, item, str2)
    }

    override fun N() {
        val startMenuAdapter = this.M0
        startMenuAdapter?.D(null)
        val taskBarAdapter = this.t0
        taskBarAdapter?.notifyDataSetChanged()
        val desktopAdapter = this.p0
        desktopAdapter?.notifyDataSetChanged()
    }

    /**
     * RunaForma's X button. It used to call Windows.a(), which only hid the fragment:
     * the window stayed alive in the taskbar, focus was never handed back, and the
     * start-menu touch overlay could stay visible and swallow touches on other windows.
     * Every X in the shell now goes through the real close path.
     */
    override fun P(fragment: UIFragment) {
        closeWindow(fragment)
    }

    override fun closeWindow(fragment: UIFragment) {
        // Never leave a clickable full-screen overlay behind when a window is closed.
        hideStartMenu()
        windowsCall("close", fragment, t0)
    }

    override fun Q(i2: Int) {
        if (i2 == -1) return
        AppExecutors.c().post {
            if (!isFinishing && !isDestroyed) recreate()
        }
    }

    override fun R(z: Boolean) {
        updateTaskbarSelection(z)
    }

    override fun S() {
        val logonController: LogonController?
        val viewGroup = this.f0
        if (isFinishing || isDestroyed) {
            logonController = null
        } else {
            val handlerC = AppExecutors.c()
            val logonControllerArr = arrayOfNulls<LogonController>(1)
            val aVar = com.bellatrixos.windows.AppLaunchTask(logonControllerArr as Any, 0, this)
            val bVar = com.bellatrixos.windows.ShutdownScreenTask(logonControllerArr, this, viewGroup!!, handlerC, aVar, 0)
            logonController = LogonController(handlerC, bVar, aVar)
            logonControllerArr[0] = logonController
            handlerC.postDelayed(bVar, 800L)
        }
        this.n1 = logonController
    }

    override fun U(): Drawable? {
        return this.S0?.c?.drawable
    }

    override fun W(bitmap: Bitmap?) {
        applyWallpaperBitmap(bitmap)
    }

    /**
     * Android's own wallpaper shows through the transparent home window (windowShowWallpaper), so it is always the phone's
     * real wallpaper, live or still. WallpaperManager.getDrawable() must not be drawn here: its documentation says to use
     * FLAG_SHOW_WALLPAPER instead, and it returns the default wallpaper on Android 13 and throws on Android 14+.
     */
    internal fun applySystemWallpaper() {
        val view = this.d0 ?: return
        view.setImageDrawable(null)
        Themes.a(this.W ?: this, null)
        val relative = this.r0
        val blur = this.X0
        if (relative != null && blur != null) UIBlur.a(this.W ?: this, relative, blur, view)
    }

    override fun setWallpaperVolume(volume: Float) {
        SharedPrefs.f4755a?.edit()?.putFloat("wallpaper_volume", volume.coerceIn(0f, 1f))?.apply()
        this.l1?.setVolume(volume)
    }

    override fun X(i2: Int, i3: Int) {
        updateVolumeIcon(i2, i3)
    }

    override fun Y(i2: Int) {
        applyLandscapeSplit(i2)
    }

    override fun Z(z: Boolean) {
        this.r0?.visibility = if (z) 0 else 8
    }

    override fun a(uri: Uri?) {
        this.S0?.c?.setImageURI(uri)
    }

    override fun a0(): View? {
        return this.Z
    }

    override fun attachBaseContext(newBase: Context) {
        var context = newBase
        this.X = context
        var i2 = context.resources.configuration.orientation
        if (SharedPrefs.f4755a == null) {
            SharedPrefs.f4755a = context.applicationContext.getSharedPreferences("SettingsPrefs", 0)
        }
        val sharedPreferences = SharedPrefs.f4755a
        val string = sharedPreferences?.getString("language_code", "default") ?: "default"
        val i4 = sharedPreferences?.getInt("system_display_orientation", 1) ?: 1
        if (i4 == 1) {
            i2 = 2
        } else if (i4 == 2) {
            i2 = 1
        } else if (i4 == 3) {
            i2 = 2
        }
        val configuration = Configuration(context.resources.configuration)
        configuration.orientation = i2
        ColorMode.applyNightMode()
        if (string != "default" || Global.f4841i) {
            Global.f4841i = false
            val locale: Locale = if (string.contains("-")) {
                val parts = string.split("-")
                Locale(parts[0], if (parts.size > 1) parts[1] else "")
            } else {
                if (Build.VERSION.SDK_INT >= 24) {
                    Locale(string, Resources.getSystem().configuration.locales[0].country)
                } else {
                    @Suppress("DEPRECATION")
                    Locale(string, Resources.getSystem().configuration.locale.country)
                }
            }
            Locale.setDefault(locale)
            configuration.setLocale(locale)
        }
        applyInterfaceScale(context, configuration, i2)
        super.attachBaseContext(context.createConfigurationContext(configuration))
    }

    private fun applyInterfaceScale(context: Context, configuration: Configuration, i2: Int) {
        val resources = context.resources
        if (i2 == 2) {
            val fA = SharedPrefs.a(context)
            Global.f4838e = fA
            if ((fA != 1.0f || Global.s == 1) && Global.s != 0) {
                Global.s = 0
                val displayMetrics = context.resources.displayMetrics
                val f2 = SharedPrefs.f4755a?.getFloat("original_density", displayMetrics.density) ?: displayMetrics.density
                val f3 = SharedPrefs.f4755a?.getFloat("original_scaledDensity", displayMetrics.scaledDensity) ?: displayMetrics.scaledDensity
                val f4 = SharedPrefs.f4755a?.getFloat("original_xdpi", displayMetrics.xdpi) ?: displayMetrics.xdpi
                val f5 = SharedPrefs.f4755a?.getFloat("original_ydpi", displayMetrics.ydpi) ?: displayMetrics.ydpi
                val sharedPreferences2 = SharedPrefs.f4755a
                if (sharedPreferences2 != null && !sharedPreferences2.contains("original_density")) {
                    val editorEdit = sharedPreferences2.edit()
                    editorEdit.putFloat("original_density", displayMetrics.density)
                    editorEdit.putFloat("original_scaledDensity", displayMetrics.scaledDensity)
                    editorEdit.putFloat("original_xdpi", displayMetrics.xdpi)
                    editorEdit.putFloat("original_ydpi", displayMetrics.ydpi)
                    editorEdit.apply()
                }
                displayMetrics.density = f2 * fA
                displayMetrics.scaledDensity = f3 * fA
                displayMetrics.xdpi = f4 * fA
                displayMetrics.ydpi = f5 * fA
                resources.displayMetrics.setTo(displayMetrics)
                if (context.resources.configuration.smallestScreenWidthDp != 0) {
                    try {
                        configuration.densityDpi = (displayMetrics.density * 160.0f).toInt()
                        @Suppress("DEPRECATION")
                        resources.updateConfiguration(configuration, displayMetrics)
                    } catch (_: Exception) {
                    }
                }
            }
        } else {
            Global.s = -1
            Global.f4838e = 1.0f
        }
    }

    override fun b(str: String, drawable: BitmapDrawable?) {
        updateAppIcon(str, drawable)
    }

    override fun b0(i2: Int) {
        val startMenuAdapter = this.M0
        startMenuAdapter?.F(i2, true)
    }

    override fun c0(str: String, rawExtra: String?) {
        openShortcut(str, rawExtra)
    }

    /** Hides the Start Menu and its touch-consuming overlay. */
    fun hideStartMenu() {
        U0?.state = BottomSheetBehavior.STATE_HIDDEN
        U?.visibility = View.GONE
    }

    override fun d(fragment: UIFragment?) {
        windowsCall("j", 4, this.t0, fragment)
    }

    override fun d0(str: String, str2: String, str3: String, z: Boolean) {
        val mainActivity = this.W
        val startMenuAdapter = this.M0
        val desktopAdapter = this.p0
        InstalledAppsDB.a(mainActivity ?: this, str, str2, str3, 0)
        @Suppress("UNCHECKED_CAST")
        (AppsDatabase.f4954d as? MutableMap<String, AppDataDBItem?>)?.put(str, AppDataDBItem(str2, str3))
        startMenuAdapter?.A(1, str, str2)
        if (desktopAdapter == null || !z) return
        desktopAdapter.A(1, str, str2)
    }

    override fun e(file: File?, file2: File?) {
        setLiveWallpaper(file, file2)
    }

    override fun e0(): Any? {
        return this.t0
    }

    override fun f(): Context? {
        return this.X
    }

    override fun g0() {
        this.U?.visibility = 0
    }

    override fun h(str: String, str2: String) {
        updateDateTimeFormat(str, str2)
    }

    override fun i(i2: Int) {
        updateTaskbarSearchStyle(i2)
    }

    override fun i0(): ViewGroup? {
        return this.h0
    }

    override fun j(i2: Int, str: String, str2: String) {
        this.p0?.A(i2, str, str2)
    }

    override fun j0(z: Boolean) {
        val tbW = this.W ?: this
        val tbB0 = this.B0
        if (tbB0 != null) {
            TaskBar.a(tbW, Global.f4843n, tbB0, this.w0, this)
        }
        SharedPrefs.f4755a?.edit()?.putBoolean("taskbar_btn_widget_visible", z)?.apply()
    }

    override fun k(): Any? {
        return this.j0
    }

    override fun k0(str: String) {
        openExplorerAt(str)
    }

    override fun l(z: Boolean) {
        updateWallpaperEffect(z)
    }

    override fun l0(): Any? {
        return this.i0
    }

    override fun m0(item: DesktopItem?) {
        handleDesktopItemAction(item)
    }

    override fun n() {
        try { Handler(Looper.getMainLooper()).postDelayed(DesktopSetupTask(this, 0), 400L) } catch (_: Throwable) {}
    }

    override fun n0(item: DesktopItem?) {
        openDesktopShortcut(item)
    }

    override fun o(i2: Int) {
        showStartMenuPage(i2)
    }

    override fun onCreate(bundle: Bundle?) {
        pendingSettingsPage = intent?.getStringExtra(EXTRA_SETTINGS_PAGE)
        super.onCreate(bundle)
        setUpDesktop(bundle)
    }

    override fun onDestroy() {
        linuxPrompt?.dismiss()
        linuxPrompt = null
        (application as App).runtime.clearHomeHooks()
        val logonController = this.n1
        if (logonController != null) {
            logonController.f4890d = true
            val runnable = logonController.b
            val handler = logonController.f4889a
            handler.removeCallbacks(runnable)
            handler.removeCallbacks(logonController.c)
        }
        super.onDestroy()
        releaseDesktop()
    }

    // Lint flags super.dispatchKeyEvent: ComponentActivity marks its override @RestrictTo, but Activity's is public API.
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (GlobalKeys.dispatch(event)) return true
        val down = event.action == KeyEvent.ACTION_DOWN
        if (down) keyPressed(window.decorView)
        if (guestKey(event)) return true
        if (down && movesFocus(event.keyCode) && keysStartAgain(window.decorView)) return true
        if (down && event.isPrintingKey && !keysFocused(window.decorView)) keysStartAgain(window.decorView)
        return super.dispatchKeyEvent(event) || escapeAsBack(event)
    }

    override fun onKeyShortcut(i2: Int, keyEvent: KeyEvent): Boolean {
        val uIFragment = Windows.f4882e
        if (uIFragment != null && (fragmentBool(uIFragment, "t") || uIFragment.isVisible)) {
            uIFragment.h0(i2, keyEvent)
            return true
        }
        val arrayList = Clipboards.f4922a
        if (arrayList.isEmpty() || i2 != 50 || !keyEvent.isCtrlPressed) {
            return super.onKeyShortcut(i2, keyEvent)
        }
        for (clipboardItem in arrayList) {
            val str = clipboardItem.f4921a
            val str2 = clipboardItem.b
            j(clipboardItem.c, Clipboards.a(str, str2), str2)
        }
        Clipboards.f4922a.clear()
        return true
    }

    override fun onPause() {
        super.onPause()
        asks.paused((application as App).runtime)
        try { UINotification.c.removeCallbacksAndMessages(null) } catch (_: Throwable) {}
        val wallpaperVideoManager = this.l1
        if (wallpaperVideoManager != null) {
            wallpaperVideoManager.f4844a.playWhenReady = false
            wallpaperVideoManager.b.playWhenReady = false
        }
    }

    override fun onRestoreInstanceState(savedInstanceState: Bundle) {
        super.onRestoreInstanceState(savedInstanceState)
        this.f0?.post(TaskbarUpdateTask(0))
    }

    override fun onResume() {
        super.onResume()
        returnToDesktop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putParcelableArrayList("taskbar_items", ArrayList(this.C0))
    }

    internal var linuxPrompt: com.bellatrixos.ui.LinuxInstallDialog? = null

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra(EXTRA_SETTINGS_PAGE)?.let { page ->
            pendingSettingsPage = page
            if (!isFinishing && !isDestroyed) runOnUiThread { c0("UISettings", page) }
        }
    }

    override fun onStart() {
        super.onStart()
        resumeDesktop()
    }

    override fun onStop() {
        val runtime = (application as App).runtime
        runtime.clearHomeHooks()
        runtime.widgets.homeStopped()
        BrowserPages.started(false)
        runtime.screenStopped()
        super.onStop()
        leaveDesktop()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || Global.c == 0) return
        val z2 = Global.g
        if (z2 || Global.f4840h) {
            val view = this.Y
            if (this.V == 2) {
                Navigation.a(Global.f4837d, view!!, z2)
            }
        }
    }

    override fun p(fragment: UIFragment?) {
        updateTaskbarForWindow(fragment)
    }

    override fun p0(btn: TaskbarBtn?) {
        bindTaskbarButton(btn)
    }

    override fun q0(z: Boolean) {
        applyTaskbarAccent(z)
    }

    override fun r(str: String) {
        this.S0?.b?.text = str
    }

    override fun s(str: String) {
        editInstalledApp(str)
    }

    override fun t(view: View?, i2: Int) {
        val item = this.C0.getOrNull(i2) as? TaskBarItem ?: return
        val strA = item.a() ?: return
        this.o1 = view
        M(strA, null, this.p1)
    }

    override fun v(bitmap: Bitmap?) {
        this.e0 = bitmap
    }

    override fun x(i2: Int) {
        setStartMenuLayout(i2)
    }

    fun y0(): Boolean {
        for (fragment in this.a0?.fragments.orEmpty()) {
            if (fragment != null && fragment.isVisible) {
                // keep scanning
            }
        }
        return Global.b
    }

    fun z0(i2: Int) {
        loadSearchResults(i2)
    }

}
