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

internal fun MainActivity.openStartMenuEntry(str: String, item: StartMenuItem?, str2: String) {
    // The terminal never opens a placeholder tile: focus the one already open, or launch foot.
    if (str == "UITerminal") {
        openOrFocusTerminal()
        return
    }
    // Guest .desktop entries (including installed coding agents) live in the same drawer
    // as every other app. They open through the one runtime, never a separate screen.
    if (str.startsWith(LINUX_APP_PREFIX)) {
        openLinuxApp(str.removePrefix(LINUX_APP_PREFIX))
        return
    }
    // A coding-agent taskbar entry is a window tag, not an installed Android package.
    if (str.startsWith(LINUX_AGENT_TAG_PREFIX) || str.startsWith(LINUX_APP_TAG_PREFIX)) {
        c0(str, null)
        return
    }
    val callbackA = { s: String -> IntentApps.b(this.W ?: this, s, item, this) }
    val callbackB = { s1: String, s2: String? -> c0(s1, s2) }
    if (AppsDatabase.b.containsKey(str)) {
        callbackB(str, str2)
    } else {
        callbackA(str)
    }
}

internal fun MainActivity.openShortcut(str: String, rawExtra: String?) {
    // App drawer, taskbar, pinned shortcut and start menu all come through here.
    // MainActivity.M has a non-null extra, so "no file" arrives as "". Windows treat any extra as a file to open:
    // Music tried to play "" and Photos looked for it ("Failed to open file", "File not found").
    val str2 = rawExtra?.takeIf { it.isNotEmpty() }
    if (str == "UITerminal") {
        openOrFocusTerminal()
        return
    }
    if (str.startsWith(LINUX_APP_PREFIX)) {
        openLinuxApp(str.removePrefix(LINUX_APP_PREFIX))
        return
    }
    val bottomSheetBehavior = this.U0
    if (bottomSheetBehavior?.state == BottomSheetBehavior.STATE_EXPANDED) {
        hideStartMenu()
    }
    val zEquals = "UIExplorer" == str
    val zEquals2 = Objects.equals(str2, this.p1)
    if (!zEquals || UIPermissions.a(this)) {
        windowsCall("h", this.W, str, this.t0, str2, this.o1, zEquals2)
        return
    }
    val packageName = packageName
    if (Build.VERSION.SDK_INT >= 30) {
        UIPermissions.b(this.s1, this, packageName)
    } else {
        ActivityCompat.requestPermissions(this, arrayOf("android.permission.READ_EXTERNAL_STORAGE", "android.permission.WRITE_EXTERNAL_STORAGE"), 100)
    }
}

internal fun MainActivity.showStartMenuPage(i2: Int) {
    this.U?.visibility = 0
    if (this.c0) {
        z0(i2)
        this.T0?.u = i2
    } else {
        this.O0?.a()
        val bottomSheetCallbackB = StartMenu.b(this.U!!, StartMenuSetupTask(this, i2, 0), this.S0!!, this.v0!!)
        this.Z0?.let { this.U0?.removeBottomSheetCallback(it) }
        this.Z0 = bottomSheetCallbackB
        this.U0?.addBottomSheetCallback(bottomSheetCallbackB)
    }
    val taskbarBtn = this.v0 ?: return
    val bottomSheetBehavior = this.U0 ?: return
    val startMenuViews = this.S0 ?: return
    if (bottomSheetBehavior.state != BottomSheetBehavior.STATE_HIDDEN && StartMenu.f4779d == i2) {
        bottomSheetBehavior.state = BottomSheetBehavior.STATE_HIDDEN
        return
    }
    val z = i2 == 0
    startMenuViews.f4795i.visibility = if (z) 4 else 0
    startMenuViews.f4794h.visibility = if (z) 0 else 4
    val frameLayout = startMenuViews.f4796k
    if (z) {
        frameLayout.setBackgroundResource(R.drawable.app_startmenu_dialog_bg_header)
    } else {
        frameLayout.background = null
    }
    val i3 = if (z && !StartMenu.c) 8 else 0
    val editText = startMenuViews.f4793f
    editText.visibility = i3
    taskbarBtn.isActivated = z
    StartMenu.f4778a = y0()
    bottomSheetBehavior.state = BottomSheetBehavior.STATE_EXPANDED
    if (Global.m) {
        editText.requestFocus()
    }
    StartMenu.f4779d = i2
    // No advertising slot in the Start Menu any more.
}

internal fun MainActivity.setStartMenuLayout(i2: Int) {
    val mainActivity = this.W ?: return
    val linearLayout = this.A0 ?: return
    val linearLayout2 = this.B0
    val coordinatorLayout = this.I0 ?: return
    var width = 0
    val drawerParams = coordinatorLayout.layoutParams as ConstraintLayout.LayoutParams
    if (i2 == 1) {
        val layoutParams3 = linearLayout.layoutParams as RelativeLayout.LayoutParams
        layoutParams3.addRule(RelativeLayout.CENTER_HORIZONTAL, 0)
        linearLayout.layoutParams = layoutParams3
        // Left taskbar: anchor the app drawer to the bottom-left corner too. Leaving endToEnd
        // pinned to the parent kept a fixed-width drawer on the right instead of moving it.
        drawerParams.startToStart = 0
        drawerParams.endToEnd = ConstraintLayout.LayoutParams.UNSET
    } else {
        val layoutParams2 = linearLayout.layoutParams as RelativeLayout.LayoutParams
        layoutParams2.addRule(RelativeLayout.CENTER_HORIZONTAL, RelativeLayout.TRUE)
        linearLayout.layoutParams = layoutParams2
        drawerParams.startToStart = 0
        drawerParams.endToEnd = 0
    }
    coordinatorLayout.layoutParams = drawerParams
    width = linearLayout2?.width ?: 0
    val dimensionPixelSize = mainActivity.resources.getDimensionPixelSize(R.dimen.ui_3dp)
    linearLayout.setPadding(if (i2 == 0) width else 0, dimensionPixelSize, width, dimensionPixelSize)
    val taW = this.W ?: this
    val taB0 = this.B0
    if (taB0 != null) {
        TaskBar.a(taW, i2, taB0, this.w0, this)
    }
}

internal fun MainActivity.loadSearchResults(i2: Int) {
    if (i2 == 1 && this.N0 == null) {
        val mainActivity = this.W ?: return
        val arrayList = this.J0 ?: ArrayList<Any?>()
        val recyclerView = this.K0 ?: return
        val startMenuTextWatcher = this.T0 ?: return
        recyclerView.layoutManager = LinearLayoutManager(mainActivity, RecyclerView.VERTICAL, false)
        val searchAppAdapter = SearchAppAdapter(mainActivity, arrayList)
        recyclerView.adapter = searchAppAdapter

        try {
            @Suppress("UNCHECKED_CAST")
            searchAppAdapter.F = com.bellatrixos.searchapp.SearchStartItemClick(MainActivityListeners(this), 0) as? com.bellatrixos.context_menu.OnItemClickListener<Any>
        } catch (_: Throwable) {}
        try {
            @Suppress("UNCHECKED_CAST")
            searchAppAdapter.E = com.bellatrixos.searchapp.SearchResultClick(0, MainActivityListeners(this)) as? com.bellatrixos.context_menu.OnItemClickListener<Any>
        } catch (_: Throwable) {}
        try {
            searchAppAdapter.D = com.bellatrixos.app_notepad.NotepadMenuCallback(StartSearchHintConsumer(this, 0), 2) as? com.bellatrixos.searchapp.OnFilterCompleteListener
        } catch (_: Throwable) {}

        try {
            val filter = searchAppAdapter.G as? Filter
            startMenuTextWatcher.w = filter
            filter?.filter("")
        } catch (_: Throwable) {}
        try {
            val touchListener = com.bellatrixos.searchapp.SearchTouchListener(0)
            @Suppress("UNCHECKED_CAST")
            recyclerView.setOnTouchListener(touchListener as? View.OnTouchListener)
        } catch (_: Throwable) {}
        this.N0 = searchAppAdapter

        val mainActivity2 = this.W!!
        if (SearchApp.c == null) {
            SearchApp.c = ContextCompat.getDrawable(mainActivity2, R.drawable.ui_sm_expand_up_right_20_regular)
        }
        if (SearchApp.f4769d == null) {
            SearchApp.f4769d = ContextCompat.getDrawable(mainActivity2, R.drawable.ic_settings_20_regular)
        }
        if (SearchApp.f4770e == null) {
            SearchApp.f4770e = ContextCompat.getDrawable(mainActivity2, R.drawable.ui_sm_translate_20_regular)
        }
        if (SearchApp.f4771f == null) {
            SearchApp.f4771f = ContextCompat.getDrawable(mainActivity2, R.drawable.ui_sm_history_20_regular)
        }
        if (SearchApp.b == null) {
            @Suppress("UNCHECKED_CAST")
            SearchApp.b = arrayOfNulls<Runnable?>(1) as Array<Runnable>
        }
        if (SearchApp.f4768a == null) {
            SearchApp.f4768a = Handler(Looper.getMainLooper())
        }

        val mainActivity3 = this.W!!
        val searchAppAdapter2 = this.N0!!
        val textView = this.V0!!
        val textView2 = this.W0!!
        val startMenuViews = this.S0!!
        startMenuViews.f4793f.imeOptions = 301989888

        textView.setOnClickListener {
            if (startMenuViews.f4793f.length() < 2) {
                c0("UIBrowser", "https://www.google.com/search?q=Translate")
            } else {
                var found: SearchItem? = null
                for (obj in searchAppAdapter2.C) {
                    val item = obj as? SearchItem ?: continue
                    if (item.f4773a == 0) { found = item; break }
                }
                if (found != null) {
                    val sm = found.b
                    if (sm != null) {
                        IntentApps.b(mainActivity3, sm.c() ?: "", null as StartMenuItem?, this)
                    } else {
                        val sug = found.c
                        if (sug != null) {
                            val sc = sug.c
                            if (sc != null) c0("UISettings", sc)
                        }
                    }
                }
            }
        }

        textView2.setOnClickListener {
            if (startMenuViews.f4793f.length() < 2) {
                c0("UIBrowser", "https://www.google.com/search?q=Today%20in%20history")
            } else {
                var found: SearchItem? = null
                for (obj in searchAppAdapter2.C) {
                    val item = obj as? SearchItem ?: continue
                    if (item.f4773a == 0) { found = item; break }
                }
                if (found != null) {
                    val sm = found.b
                    if (sm != null) {
                        IntentSites.a(mainActivity3, sm.c() ?: "")
                    } else {
                        val sug = found.c
                        if (sug != null) {
                            c0("UISettings", null)
                        }
                    }
                }
            }
        }

        startMenuViews.l.setOnCheckedChangeListener { _, checkedId ->
            val sa = searchAppAdapter2
            when (checkedId) {
                R.id.filter_apps -> {
                    if (sa.x == 1) return@setOnCheckedChangeListener
                    sa.x = 1
                }
                R.id.filter_settings -> {
                    if (sa.x == 2) return@setOnCheckedChangeListener
                    sa.x = 2
                }
                else -> {
                    if (sa.x == 0) return@setOnCheckedChangeListener
                    sa.x = 0
                }
            }
            try {
                (sa.G as? Filter)?.filter(sa.y)
            } catch (_: Throwable) {}
        }
        try {
            val cl = com.bellatrixos.app_browser.widgets.dialogs.BrowserNavClick(2, startMenuViews)
            @Suppress("UNCHECKED_CAST")
            startMenuViews.m.setOnClickListener(cl as? View.OnClickListener)
        } catch (_: Throwable) {}
    }
}
