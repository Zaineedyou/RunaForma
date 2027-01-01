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

internal fun MainActivity.enableHighRefreshRate() {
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

internal fun MainActivity.bindDesktopViews() {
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

internal fun MainActivity.cancelBackCallback() {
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

internal fun MainActivity.unregisterDesktopReceivers() {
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

internal fun MainActivity.applyLandscapeSplit(i2: Int) {
    val mainActivity = this.W!!
    val i3 = this.V
    val coordinatorLayout = this.I0!!
    val recyclerView = this.D0!!
    if (i3 != 2) {
        Toast.makeText(mainActivity, mainActivity.getString(R.string.toast_supports_only_landscape), 0).show()
        return
    }
    val gridLayoutManager = recyclerView.layoutManager as? GridLayoutManager
    if (gridLayoutManager != null) {
        gridLayoutManager.spanCount = i2
        recyclerView.requestLayout()
    } else {
        recyclerView.layoutManager = GridLayoutManager(mainActivity, i2)
    }
    val layoutParams = coordinatorLayout.layoutParams as ConstraintLayout.LayoutParams
    layoutParams.width = mainActivity.resources.getDimensionPixelSize(R.dimen.start_menu_padding_edges) +
        (mainActivity.resources.getDimensionPixelSize(R.dimen.start_menu_app_layout_width) * i2)
    coordinatorLayout.layoutParams = layoutParams
    StartMenu.f4780e?.a(true)
}

internal fun MainActivity.openExplorerAt(str: String) {
    val fragmentManager = this.a0 ?: return
    val viewGroup = this.h0 ?: return
    val uIExplorer = UIExplorer()
    val bundle = Bundle()
    bundle.putString("path", str)
    uIExplorer.arguments = bundle
    val view = View(viewGroup.context)
    view.layoutParams = FrameLayout.LayoutParams(-1, -1)
    view.setBackgroundColor(0)
    view.isClickable = true
    view.isFocusable = true
    view.tag = "overlay_picker"
    view.setOnClickListener(SoundSettingsClick(2))
    viewGroup.addView(view)
    val fragmentTransactionD = fragmentManager.beginTransaction()
    if (!uIExplorer.isAdded) {
        fragmentTransactionD.setCustomAnimations(R.anim.app_anim_open, 0, R.anim.app_anim_open, 0)
        fragmentTransactionD.replace(R.id.apps_window, uIExplorer, "UIExplorer::::" + System.currentTimeMillis())
    }
    if (fragmentManager.isStateSaved) {
        fragmentTransactionD.commitAllowingStateLoss()
    } else {
        fragmentTransactionD.commit()
    }
    fragmentManager.executePendingTransactions()
    val view2 = uIExplorer.c0
    view2?.bringToFront()
}

internal fun MainActivity.handleDesktopItemAction(item: DesktopItem?) {
    val desktopItem = item ?: return
    val mainActivity = this.W ?: return
    val desktopAdapter = this.p0 ?: return
    val path = desktopItem.a() ?: ""
    if (!path.contains("Bellatrix/Desktop")) {
        desktopAdapter.C(path)
        return
    }
    val fileOperationsC = FileOperations.c(mainActivity)
    val strA = path
    val strB = desktopItem.b() ?: ""
    val file = File(strA)
    fileOperationsC.f(fileOperationsC.f4924a.getString(R.string.msg_files_title_delete), strB)
    // The callbacks are set before the delete starts, so a fast delete can't finish with nobody listening.
    fileOperationsC.c = com.bellatrixos.desktop.DesktopFileResult(desktopAdapter, desktopItem)
    fileOperationsC.f4925d = com.bellatrixos.desktop.DesktopFileResult(desktopAdapter, desktopItem)
    // The deleter closes the progress dialog and reports back; the old reflective lookup of a class that
    // doesn't exist left the file in place and the dialog open.
    FileOperations.f4923i?.execute(com.bellatrixos.windows.files.operations.FileListTask(fileOperationsC, listOf(file), 0))
}
