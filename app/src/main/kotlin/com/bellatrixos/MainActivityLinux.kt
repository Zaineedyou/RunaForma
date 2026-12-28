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

/**
 * Taskbar Terminal behaves like Settings and Explorer: one window, closed on the next tap.
 * A new foot is launched only when no plain terminal window is open, so repeated taps never
 * pile new Terminal entries into Recents.
 */
internal fun MainActivity.openOrFocusTerminal() {
    installRuntimeHooks()
    val runtime = (application as App).runtime
    val existing =
        Windows.c(com.bellatrixos.linux.UILinuxWindow.TAG).firstOrNull { fragment ->
            val handle = fragment.d0() ?: return@firstOrNull false
            val window = runtime.wm.windowByHandle(handle) ?: return@firstOrNull false
            runtime.agentOf(window.appId, runtime.displayName(window.appId, window.title)) == null
        }
    if (existing != null) p(existing) else runtime.terminal(null, "Terminal")
}

/** Keeps every guest window routed into a RunaForma window, including taskbar Terminal taps. */
internal fun MainActivity.installRuntimeHooks() {
    val runtime = (application as App).runtime
    // Every guest window, from any tile or the drawer, becomes a floating home window. Missing Linux goes
    // to the one launcher Settings screen, never a separate legacy Linux window.
    runtime.openFloatingWindow = { handle ->
        if (!isFinishing && !isDestroyed) {
            runOnUiThread { this@installRuntimeHooks.c0(runtime.floatingWindowTag(handle), handle) }
        }
    }
    runtime.openOwlAppWindow = { name ->
        if (!isFinishing && !isDestroyed) runOnUiThread { c0(UIOwlAppWindow.TAG, name) }
    }
    // Installing or removing an agent rewrites its .desktop entry; the drawer is one
    // list, so just rebuild that list. No agents button, no separate screen.
    runtime.onAppsChanged = {
        if (!isFinishing && !isDestroyed) runOnUiThread { M0?.D(null) }
    }
    // Guest Files uses RunaForma's Explorer window, never their old tasks.
    runtime.openExplorer = { guestPath ->
        if (!isFinishing && !isDestroyed) runOnUiThread { c0("UIExplorer", UIExplorer.filesArg(guestPath)) }
    }
    runtime.openVoiceWindow = {
        // A non-null marker makes an already hidden UIVoice call k0(): another mic tap
        // is a new conversation, not just a return from the taskbar.
        if (!isFinishing && !isDestroyed) runOnUiThread { c0("UIVoice", "reopen") }
    }
    // Coding Agents and Linux are pages of this one RunaForma Settings window, never OWL screens.
    runtime.openCodingAgents = { if (!isFinishing && !isDestroyed) runOnUiThread { c0("UISettings", "10") } }
    runtime.openLinuxSettings = { if (!isFinishing && !isDestroyed) runOnUiThread { c0("UISettings", "9") } }
    runtime.openLicenses = { if (!isFinishing && !isDestroyed) runOnUiThread { c0("UISettings", "17") } }
    runtime.openPackages = { if (!isFinishing && !isDestroyed) runOnUiThread { c0("UISettings", "91") } }
    runtime.openPermissions = { if (!isFinishing && !isDestroyed) runOnUiThread { c0("UISettings", "71") } }
    runtime.openNativeSettings = { page -> if (!isFinishing && !isDestroyed) runOnUiThread { c0("UISettings", page) } }
    // Terminal or a Linux app before Linux exists: ask first, in a glass card, instead of jumping into Settings.
    runtime.onLinuxUnavailable = { if (!isFinishing && !isDestroyed) runOnUiThread { promptInstallLinux() } }
}

internal fun MainActivity.promptInstallLinux() {
    if (isFinishing || isDestroyed) return
    val runtime = (application as App).runtime
    // Already installing: show the progress page rather than asking again.
    if (runtime.bootstrap.state.value is com.bellatrixos.linux.LinuxState.Installing) {
        c0("UISettings", "9")
        return
    }
    if (linuxPrompt?.isShowing == true) return
    linuxPrompt =
        com.bellatrixos.ui.LinuxInstallDialog(
            this,
            onInstall = {
                runtime.install()
                // Progress is on the Linux page (and in the notification).
                c0("UISettings", "9")
            },
        ).also { it.show() }
}
