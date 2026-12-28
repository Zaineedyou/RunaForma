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

internal fun MainActivity.updateTaskbarSelection(z: Boolean) {
    val handler: Handler
    val runnable: Runnable
    var i2: Int
    var strA: String
    this.b0 = z
    val taskBarAdapter = this.t0!!
    if (!z || Windows.b == -1) {
        Windows.b = TaskBarDB.a(TaskBarAdapter.J)
    } else {
        i2 = Windows.b
        if (i2 >= 0) {
            val list = taskBarAdapter.D
            strA = if (i2 >= list.size) "" else (list[i2] as TaskBarItem).a() ?: ""
        } else {
            strA = ""
        }
        TaskBarAdapter.J = strA
    }
    val taskBarAdapter2 = this.t0!!
    val recyclerView = this.u0
    if (recyclerView != null) {
        if (z) {
            val itemTouchHelper = ItemTouchHelper(HorizontalDragCallback(taskBarAdapter2))
            taskBarAdapter2.C = itemTouchHelper
            itemTouchHelper.attachToRecyclerView(recyclerView)
        } else {
            val itemTouchHelper2 = taskBarAdapter2.C as? ItemTouchHelper
            if (itemTouchHelper2 != null) {
                itemTouchHelper2.attachToRecyclerView(null)
                taskBarAdapter2.C = null
            }
        }
    }
    val mainActivity = this.W!!
    val taskbarBtn = this.v0!!
    if (TaskBar.f4802a == null) {
        TaskBar.f4802a = AnimationUtils.loadAnimation(mainActivity, R.anim.taskbar_rearrange_check)
    }
    if (z) {
        handler = Handler(Looper.getMainLooper())
        runnable = Runnable {
            val animation = TaskBar.f4802a
            taskbarBtn.startAnimation(animation)
            taskbarBtn.setIcon(R.drawable.img_app_start_check)
        }
    } else {
        handler = Handler(Looper.getMainLooper())
        runnable = Runnable {
            val animation2 = TaskBar.f4802a
            taskbarBtn.startAnimation(animation2)
            taskbarBtn.setIcon(StartMenu.f4781f)
        }
    }
    handler.postDelayed(runnable, 500L)
}

internal fun MainActivity.updateTaskbarSearchStyle(i2: Int) {
    val mainActivity = this.W ?: return
    val linearLayout = this.A0 ?: return
    for (idx in 0 until linearLayout.childCount) {
        val childAt = linearLayout.getChildAt(idx)
        if (childAt.id == R.id.taskbar_search_icon_n_label || childAt.id == R.id.taskbar_search_icon || childAt.id == R.id.taskbar_search_box) {
            linearLayout.removeView(childAt)
            break
        }
    }
    val layoutInflaterFrom = LayoutInflater.from(mainActivity)
    val i3 = when (i2) {
        1 -> R.layout.taskbar_search_icon
        2 -> R.layout.taskbar_search_icon_n_label
        3 -> R.layout.taskbar_search_box
        else -> -1
    }
    val viewInflate = if (i3 != -1) layoutInflaterFrom.inflate(i3, linearLayout, false) else null
    if (viewInflate != null) {
        try {
            val clickListener = com.bellatrixos.searchapp.SearchClick(this, 0)
            @Suppress("UNCHECKED_CAST")
            viewInflate.setOnClickListener(clickListener as? View.OnClickListener)
        } catch (_: Throwable) {}
        linearLayout.addView(viewInflate, 1)
    }
}

internal fun MainActivity.updateTaskbarForWindow(fragment: UIFragment?) {
    val uIFragment = fragment ?: return
    val taskBarAdapter = this.t0
    val removing = fragmentBool(uIFragment, "G")
    if (!uIFragment.isAdded || removing) {
        return
    }
    val idx = TaskBarDB.a(Windows.taskTag(uIFragment) ?: "")
    val visible = if (fragmentBool(uIFragment, "t")) true else uIFragment.isVisible
    if (visible) {
        // Perilaku taskbar Windows: tekan ikon jendela yang sedang aktif untuk menutupnya.
        closeWindow(uIFragment)
        return
    }
    if (Windows.b != idx) {
        if (!visible) {
            windowsCall("e", Windows.f4881d, uIFragment)
        }
        uIFragment.g0()
        windowsCall("j", 4, taskBarAdapter, uIFragment)
        return
    }
    windowsCall("e", Windows.f4881d, uIFragment)
    uIFragment.g0()
    windowsCall("j", 2, taskBarAdapter, uIFragment)
}

internal fun MainActivity.bindTaskbarButton(btn: TaskbarBtn?) {
    val taskbarBtn = btn ?: return
    taskbarBtn.setOnBtnClickListener {
        val mainActivity = this
        val mainActivity2 = mainActivity.W!!
        val viewGroup = mainActivity.f0!!
        var widgetCenter = mainActivity.f1
        val zY0 = mainActivity.y0()
        val activityResultLauncher = mainActivity.k1
        val taskbarBtn2 = taskbarBtn
        if (widgetCenter == null) {
            widgetCenter = WidgetCenter(mainActivity2, activityResultLauncher!!)
            try {
                val cls = Class.forName("com.bellatrixos.app_video_player.a")
                val ctor = cls.constructors.firstOrNull { it.parameterCount == 2 }
                val listener = ctor?.newInstance(1, taskbarBtn2) as? PopupWindow.OnDismissListener
                if (listener != null) widgetCenter.setOnDismissListener(listener)
            } catch (_: Throwable) {}
        }
        val i2 = widgetCenter.f4820d
        val i3 = InsetManager.c
        if (i2 != i3) {
            widgetCenter.f4819a.setPadding(i3, InsetManager.f4864a, InsetManager.f4865d, Windows.f4880a + InsetManager.b)
            widgetCenter.f4820d = InsetManager.c
        }
        try {
            val cls = Class.forName("androidx.media3.exoplayer.audio.g")
            val ctor = cls.constructors.firstOrNull { it.parameterCount == 3 }
            val r = ctor?.newInstance(widgetCenter, zY0, 4) as? Runnable
            if (r != null) AppExecutors.c().postDelayed(r, 480L)
        } catch (_: Throwable) {}
        if (!widgetCenter.p && zY0) {
            widgetCenter.f4821e.animate().alpha(0.09f).setDuration(200L).start()
        }
        widgetCenter.showAtLocation(viewGroup, 8388693, 0, 0)
        try {
            val cls = Class.forName("com.bellatrixos.taskbar.center_widgets.a")
            val ctor = cls.constructors.firstOrNull { it.parameterCount == 2 }
            val r = ctor?.newInstance(widgetCenter, 0) as? Runnable
            if (r != null) AppExecutors.c().postDelayed(r, 500L)
        } catch (_: Throwable) {}
        taskbarBtn2.isActivated = true
        mainActivity.f1 = widgetCenter
    }
}

internal fun MainActivity.applyTaskbarAccent(z: Boolean) {
    SharedPrefs.f4755a?.edit()?.putBoolean("start_and_taskbar_has_ui_accent", z)?.apply()
    Global.c = AccentTheme.tintValue(this)
    AccentTheme.applyTaskbar(this.r0, z)
    AccentTheme.applyDrawer(
        this.L0,
        this.L0?.findViewById(R.id.startMenuSearchBG),
        this.L0?.findViewById(R.id.startMenuFooter),
        z,
    )
    AccentTheme.applyPopup(
        this.e1?.f4809h,
        z,
        R.drawable.app_startmenu_dialog_bg,
        R.drawable.app_startmenu_dialog_border,
    )
    AccentTheme.applyPopup(
        this.g1?.b,
        z,
        R.drawable.widget_popup_bg,
        0,
    )
    AccentTheme.applyPopup(
        this.f1?.c,
        z,
        R.drawable.app_startmenu_dialog_bg,
        R.drawable.app_startmenu_dialog_border,
    )
    AccentTheme.applyOpenWindows(this.h0, z)
}
