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

/** Runs once the content view is laid out: window metrics, themes, dialogs, taskbar restore. */
/* Inner class MainActivity$1 (nama kelas tidak valid). */
internal class MainActivityLayoutListener(
    @JvmField val outer: MainActivity,
    @JvmField val u: Bundle?,
) : ViewTreeObserver.OnGlobalLayoutListener {
    override fun onGlobalLayout() {
        val mainActivity = outer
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
        mainActivity.f0?.post(TaskbarRestoreTask(outer, u, 0))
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
        AppExecutors.c().postDelayed(StartMenuConfigTask(outer, 0), 500L)
    }
}

