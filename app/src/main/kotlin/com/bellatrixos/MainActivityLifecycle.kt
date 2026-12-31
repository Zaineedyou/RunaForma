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
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bellatrixos.MainActivity.Companion.u1
import com.bellatrixos.app_explorer.UIExplorer
import com.bellatrixos.app_installer.IconManager
import com.bellatrixos.app_installer.Installer
import com.bellatrixos.app_settings.fragments.SoundSettingsClick
import com.bellatrixos.app_settings.searchbar.SuggestionItem
import com.bellatrixos.context_menu.UIContextMenu
import com.bellatrixos.database.SharedPrefs
import com.bellatrixos.desktop.DesktopAdapter
import com.bellatrixos.desktop.DesktopDB
import com.bellatrixos.desktop.DesktopItem
import com.bellatrixos.interfaces.MainActivityIn
import com.bellatrixos.interfaces.SaveCallback
import com.bellatrixos.linux.LINUX_AGENT_TAG_PREFIX
import com.bellatrixos.linux.LINUX_APP_PREFIX
import com.bellatrixos.linux.LINUX_APP_TAG_PREFIX
import com.bellatrixos.searchapp.SearchApp
import com.bellatrixos.searchapp.SearchAppAdapter
import com.bellatrixos.searchapp.SearchItem
import com.bellatrixos.startmenu.StartMenu
import com.bellatrixos.startmenu.StartMenuAdapter
import com.bellatrixos.startmenu.StartMenuItem
import com.bellatrixos.startmenu.StartMenuViews
import com.bellatrixos.startmenu.listeners.StartMenuTextWatcher
import com.bellatrixos.system.registerNotExported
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
import com.bellatrixos.ui.keyPressed
import com.bellatrixos.ui.keysFocused
import com.bellatrixos.ui.keysStartAgain
import com.bellatrixos.ui.movesFocus
import com.bellatrixos.ui.nativeui.GlobalKeys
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
import java.io.File
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.ArrayList
import java.util.Locale
import java.util.Objects
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.bellatrixos.widgets.homeStarted

internal fun MainActivity.setUpDesktop(bundle: Bundle?) {
    var i2 = 29
    var bByte: Byte = 6
    val i3 = 4
    // Full GPU acceleration and the highest common smooth rate: 90 Hz where the panel offers it,
    // otherwise the device's default. OWL's frame clock follows the display up to 90 fps.
    enableHighRefreshRate()
    val i4 = SharedPrefs.f4755a?.getInt("system_display_orientation", 1) ?: 1
    if (i4 != 0) {
        when (i4) {
            1 -> requestedOrientation = 6
            2 -> requestedOrientation = 1
            3 -> requestedOrientation = 0
        }
    }
    val theme = theme
    val customAccent = CustomAccent.get()
    val strColor = Themes.f4891a
    var i5 = R.style.ThemeColorDefault
    if (customAccent != null) {
        i5 = CustomAccent.nearestThemeStyle(customAccent)
    } else if (strColor != null) {
        when (strColor) {
            "Red0" -> bByte = 0
            "Red1" -> bByte = 1
            "Red2" -> bByte = 2
            "Red3" -> bByte = 3
            "Red4" -> bByte = 4
            "Blue1" -> bByte = 5
            "Blue2" -> bByte = 6
            "Blue3" -> bByte = 7
            "Cyan0" -> bByte = 8
            "Cyan1" -> bByte = 9
            "Cyan2" -> bByte = 10
            "Cyan3" -> bByte = 11
            "Grey0" -> bByte = 12
            "Grey1" -> bByte = 13
            "Grey2" -> bByte = 14
            "Grey3" -> bByte = 15
            "Grey4" -> bByte = 16
            "Grey5" -> bByte = 17
            "Grey6" -> bByte = 18
            "Grey7" -> bByte = 19
            "Grey8" -> bByte = 20
            "Grey9" -> bByte = 21
            "Pink0" -> bByte = 22
            "Pink1" -> bByte = 23
            "Pink2" -> bByte = 24
            "Pink3" -> bByte = 25
            "Pink4" -> bByte = 26
            "Pink5" -> bByte = 27
            "Yellow0" -> bByte = 28
            "Yellow1" -> bByte = 29
            "Orange0" -> bByte = 30
            "Purple0" -> bByte = 31
            "Purple1" -> bByte = 32
            "Purple2" -> bByte = 33
            "Purple3" -> bByte = 34
            "Brown0" -> bByte = 35
            "Brown1" -> bByte = 36
            "Brown2" -> bByte = 37
            "Brown3" -> bByte = 38
            "Brown4" -> bByte = 39
            "Brown5" -> bByte = 40
            "Green0" -> bByte = 41
            "Green1" -> bByte = 42
            "Green2" -> bByte = 43
            "Green3" -> bByte = 44
            "Green4" -> bByte = 45
            "Green5" -> bByte = 46
            else -> bByte = -1
        }
        i5 = when (bByte.toInt()) {
            0 -> R.style.ThemeColorRed0
            1 -> R.style.ThemeColorRed1
            2 -> R.style.ThemeColorRed2
            3 -> R.style.ThemeColorRed3
            4 -> R.style.ThemeColorRed4
            5 -> R.style.ThemeColorBlue1
            6 -> R.style.ThemeColorBlue2
            7 -> R.style.ThemeColorBlue3
            8 -> R.style.ThemeColorCyan0
            9 -> R.style.ThemeColorCyan1
            10 -> R.style.ThemeColorCyan2
            11 -> R.style.ThemeColorCyan3
            12 -> R.style.ThemeColorGrey0
            13 -> R.style.ThemeColorGrey1
            14 -> R.style.ThemeColorGrey2
            15 -> R.style.ThemeColorGrey3
            16 -> R.style.ThemeColorGrey4
            17 -> R.style.ThemeColorGrey5
            18 -> R.style.ThemeColorGrey6
            19 -> R.style.ThemeColorGrey7
            20 -> R.style.ThemeColorGrey8
            21 -> R.style.ThemeColorGrey9
            22 -> R.style.ThemeColorPink0
            23 -> R.style.ThemeColorPink1
            24 -> R.style.ThemeColorPink2
            25 -> R.style.ThemeColorPink3
            26 -> R.style.ThemeColorPink4
            27 -> R.style.ThemeColorPink5
            28 -> R.style.ThemeColorYellow0
            29 -> R.style.ThemeColorYellow1
            30 -> R.style.ThemeColorOrange0
            31 -> R.style.ThemeColorPurple0
            32 -> R.style.ThemeColorPurple1
            33 -> R.style.ThemeColorPurple2
            34 -> R.style.ThemeColorPurple3
            35 -> R.style.ThemeColorBrown0
            36 -> R.style.ThemeColorBrown1
            37 -> R.style.ThemeColorBrown2
            38 -> R.style.ThemeColorBrown3
            39 -> R.style.ThemeColorBrown4
            40 -> R.style.ThemeColorBrown5
            41 -> R.style.ThemeColorGreen0
            42 -> R.style.ThemeColorGreen1
            43 -> R.style.ThemeColorGreen2
            44 -> R.style.ThemeColorGreen3
            45 -> R.style.ThemeColorGreen4
            46 -> R.style.ThemeColorGreen5
            else -> R.style.ThemeColorDefault
        }
    }
    theme.applyStyle(i5, true)
    val i6 = resources.configuration.orientation
    this.V = i6
    Global.f4836a = i6
    setContentView(R.layout.activity_main)
    val decorView = window.decorView
    this.Y = decorView
    if (this.V == 2) {
        val i7 = SharedPrefs.f4755a?.getInt("device_statusbar_type", 0) ?: 0
        val zNav = (SharedPrefs.f4755a?.getInt("device_navigation_type", 1) ?: 1) == 0
        Navigation.a(i7, decorView, zNav)
        Global.f4837d = i7
        Global.f4840h = i7 == 0
        Global.g = zNav
    }
    val imageView = findViewById<ImageView>(R.id.systemWallpaper)
    this.d0 = imageView
    val viewGroup = findViewById<ViewGroup>(R.id.window)
    this.f0 = viewGroup
    val viewGroup2 = viewGroup.findViewById<ViewGroup>(R.id.window_main)
    this.g0 = viewGroup2
    this.h0 = viewGroup2.findViewById(R.id.apps_window)
    bindDesktopViews()
    val bottomSheetBehaviorX = BottomSheetBehavior.from(this.H0!!)
    this.U0 = bottomSheetBehaviorX
    bottomSheetBehaviorX.state = BottomSheetBehavior.STATE_HIDDEN
    val mainActivity2 = this.W!!
    if (TaskBarDB.f4804a == null) {
        TaskBarDB.f4804a = mainActivity2.getSharedPreferences("TaskbarPrefs", 0)
    }
    val i8 = Build.VERSION.SDK_INT
    if (i8 >= 26) {
        this.i1 = AppInstallReceiver(MainActivityListeners(this))
        val intentFilter = IntentFilter()
        intentFilter.addAction("android.intent.action.PACKAGE_ADDED")
        intentFilter.addAction("android.intent.action.PACKAGE_REMOVED")
        intentFilter.addAction("android.intent.action.PACKAGE_REPLACED")
        intentFilter.addDataScheme("package")
        val receiver = this.i1
        if (receiver != null) {
            if (i8 >= 33) {
                registerReceiver(receiver, intentFilter, 4)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                registerReceiver(receiver, intentFilter)
            }
        }
        this.h1 = true
    }
    try { AppExecutors.b().execute(DesktopSetupTask(this, i3)) } catch (_: Throwable) {}
    this.f0?.viewTreeObserver?.addOnGlobalLayoutListener(MainActivityLayoutListener(this, bundle))
    wallpaperChanged =
        registerNotExported(IntentFilter(Intent.ACTION_WALLPAPER_CHANGED)) {
            (application as? App)?.runtime?.themes?.noteSystemWallpaperChanged()
            applySystemWallpaper()
        }
    applySystemWallpaper()
}

private fun MainActivity.enableHighRefreshRate() {
    window.setFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED, WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED)
    window.attributes = window.attributes.apply { preferredRefreshRate = 90f }
    // One runtime owns Linux for this process, for both the classic grid and the OWL layout.
    (application as App).runtime.start()

    s1 = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { _ ->
        val ctx = this@enableHighRefreshRate.W
        if (ctx != null) {
            try {
                val cls = Class.forName("androidx.profileinstaller.b")
                val m = cls.getMethod("b", Context::class.java, Int::class.javaPrimitiveType)
                m.invoke(null, ctx, 10)
            } catch (_: Throwable) {
            }
        }
        AppExecutors.c().postDelayed({}, 880L)
    }
    k1 = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val callback = WidgetManager.f4828a
        callback?.a(result.resultCode)
    }

    this.W = this
    Themes.f4891a = SharedPrefs.f4755a?.getString("system_primary_color", null)
}

private fun MainActivity.bindDesktopViews() {
    this.l0 = this.f0?.findViewById(R.id.insetBgTop)
    this.m0 = this.f0?.findViewById(R.id.insetBgBottom)
    this.n0 = this.f0?.findViewById(R.id.insetBgLeft)
    this.o0 = this.f0?.findViewById(R.id.insetBgRight)
    this.a0 = supportFragmentManager
    this.Z = findViewById(R.id.context_pos)
    this.U = findViewById(R.id.overlay)
    this.r0 = findViewById(R.id.taskBar)
    this.X0 = findViewById(R.id.taskBarBlur)
    this.u0 = findViewById(R.id.taskBarAppList)
    this.A0 = findViewById(R.id.taskBarList)
    this.L0 = findViewById(R.id.startMenuBg)
    this.H0 = findViewById(R.id.startMenuBehavior)
    this.v0 = findViewById(R.id.btnStartMenu)
    this.D0 = findViewById(R.id.startMenuApps)
    this.K0 = findViewById(R.id.startMenuSuggestedApps)
    this.P0 = findViewById(R.id.startMenuUser)
    this.E0 = findViewById(R.id.startMenuSearch)
    this.I0 = findViewById(R.id.startMenuLayout)
    this.q0 = findViewById(R.id.desktop_icons)
    this.S0 = StartMenuViews(this.L0!!)
    AccentTheme.applyTaskbar(this.r0)
    AccentTheme.applyDrawer(
        this.L0,
        this.L0?.findViewById(R.id.startMenuSearchBG),
        this.L0?.findViewById(R.id.startMenuFooter),
    )
    this.Y0 = findViewById(R.id.startmenu_btn_sort)
    this.d1 = findViewById(R.id.startmenu_btn_type)
    this.O0 = findViewById(R.id.start_menu_progress)
    this.a1 = findViewById(R.id.searchAppAppIcon)
    this.b1 = findViewById(R.id.searchAppAppName)
    this.c1 = findViewById(R.id.searchAppResultType)
    this.V0 = findViewById(R.id.searchAppUiOpen)
    this.W0 = findViewById(R.id.searchAppUiSettings)
    if (this.V == 2) {
        this.F0 = findViewById(R.id.btn_more_icons)
        this.Q0 = findViewById(R.id.btn_action_center)
        this.G0 = findViewById(R.id.btn_calendar)
        this.w0 = findViewById(R.id.btn_startMenu_widget)
        this.B0 = findViewById(R.id.taskbar_actions)
        this.x0 = findViewById(R.id.tray_wifi)
        this.y0 = findViewById(R.id.tray_volume)
        this.z0 = findViewById(R.id.tray_battery)
    }
    // Declarative OWL skins live on the native views above, under one runtime. They do not replace home.
    OwlNativeSurfaces.attach(this)
    ViewCompat.setOnApplyWindowInsetsListener(this.f0!!, MainActivityListeners(this))
}

internal fun MainActivity.releaseDesktop() {
    if (Global.s != 1) {
        Global.s = -1
    }
    val desktopAdapter = this.p0
    if (desktopAdapter != null) {
        desktopAdapter.D = null
        desktopAdapter.A = null
    }
    if (this.M0 != null) {
        try {
            StartMenuAdapter.G.clear()
        } catch (_: Throwable) {
        }
    }
    this.E0?.removeTextChangedListener(this.T0)
    val bottomSheetBehavior = this.U0
    val cb = this.Z0
    if (bottomSheetBehavior != null && cb != null) {
        bottomSheetBehavior.removeBottomSheetCallback(cb)
    }
    unregisterDesktopReceivers()
    val popupWindow = UINotification.b
    if (popupWindow != null) {
        if (popupWindow.isShowing) {
            popupWindow.dismiss()
        }
        UINotification.b = null
    }
    if (FileOperations.j != null) {
        val fo = FileOperations.j!!
        fo.f4928h = false
        if (fo.f4926e.isShowing) {
            fo.f4926e.dismiss()
        }
        fo.c = null
        FileOperations.j = null
    }
    val uIInstanceSwitcher = UIInstanceSwitcher.c
    if (uIInstanceSwitcher != null) {
        if (uIInstanceSwitcher.isShowing) {
            uIInstanceSwitcher.dismiss()
        }
        UIInstanceSwitcher.c = null
    }
    val widgetCenter = this.f1
    if (widgetCenter != null) {
        widgetCenter.j.setOnClickListener(null)
        widgetCenter.f4825k.setOnClickListener(null)
    }
    val wallpaperVideoManager = this.l1
    if (wallpaperVideoManager != null) {
        wallpaperVideoManager.f4844a.release()
        wallpaperVideoManager.b.release()
    }
    cancelBackCallback()
}

private fun MainActivity.cancelBackCallback() {
    val onBackPressedCallback = this.j1
    if (onBackPressedCallback != null) {
        try {
            val field = onBackPressedCallback.javaClass.getDeclaredField("b")
            field.isAccessible = true
            val cbs = field.get(onBackPressedCallback) as? Iterable<*>
            cbs?.forEach { cb ->
                if (cb != null) {
                    try { cb.javaClass.getMethod("cancel").invoke(cb) } catch (_: Throwable) {}
                }
            }
        } catch (_: Throwable) {
        }
    }
}

private fun MainActivity.unregisterDesktopReceivers() {
    if (this.h1) {
        try {
            this.i1?.let { unregisterReceiver(it) }
        } catch (_: Throwable) {
        }
        this.h1 = false
    }
    wallpaperChanged?.let { receiver -> runCatching { unregisterReceiver(receiver) } }
    wallpaperChanged = null
    if (UIContextMenu.f4743f != null) {
        UIContextMenu.f4743f = null
    }
}

internal fun MainActivity.resumeDesktop() {
    val runtime = (application as App).runtime
    runtime.widgets.homeStarted()
    BrowserPages.started(true)
    installRuntimeHooks()
    pendingSettingsPage?.let { page ->
        pendingSettingsPage = null
        c0("UISettings", page)
    }
    // Agents install .desktop entries in the guest; coming home picks them up in the
    // same drawer, alongside Android apps and the built-in windows.
    lifecycleScope.launch {
        withContext(Dispatchers.IO) { runtime.refreshApps() }
        M0?.D(null)
    }
    val networkMonitor = this.k0
    if (networkMonitor != null && Build.VERSION.SDK_INT >= 24) {
        val connectivityManager = networkMonitor.f4909a
        if (connectivityManager != null && !networkMonitor.c) {
            try {
                connectivityManager.registerDefaultNetworkCallback(networkMonitor.b)
                networkMonitor.c = true
            } catch (_: Throwable) {}
        }
    }
    if (this.q1 == null) {
        this.q1 = BatteryReceiver(MainActivityListeners(this))
    }
    val intentRegisterReceiver = this.q1?.let { registerReceiver(it, u1) }
    if (intentRegisterReceiver != null) {
        val intExtra = intentRegisterReceiver.getIntExtra("level", -1)
        if (intExtra != this.t1) {
            this.t1 = intExtra
            this.q1?.onReceive(this, intentRegisterReceiver)
        }
    }
    if (this.r1 == null) {
        this.r1 = VolumeObserver(this.W ?: this, this)
    }
    val volumeObserver = this.r1
    if (volumeObserver != null) {
        try {
            volumeObserver.resolver.registerContentObserver(Settings.System.CONTENT_URI, true, volumeObserver)
        } catch (_: Throwable) {}
        val audioManager = volumeObserver.audioManager
        val i2 = volumeObserver.b
        val streamVolume = audioManager.getStreamVolume(i2)
        val streamMaxVolume = audioManager.getStreamMaxVolume(i2)
        if (streamVolume != volumeObserver.f4912a) {
            volumeObserver.f4912a = streamVolume
            val onVolumeChangeListener = volumeObserver.listener
            onVolumeChangeListener?.X(streamVolume, streamMaxVolume)
        }
    }
    (application as App).runtime.screenStarted()
}
