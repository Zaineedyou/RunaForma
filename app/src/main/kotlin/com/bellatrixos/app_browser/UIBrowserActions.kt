package com.bellatrixos.app_browser


import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.util.Patterns
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.webkit.ValueCallback
import android.widget.AdapterView
import android.widget.FilterQueryProvider
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.util.Supplier
import androidx.cursoradapter.widget.SimpleCursorAdapter
import com.bellatrixos.R
import com.bellatrixos.UIFragment
import com.bellatrixos.app_browser.utils.Clipboard
import com.bellatrixos.app_browser.utils.Suggestion
import com.bellatrixos.app_browser.widgets.AddressBarView
import com.bellatrixos.app_browser.widgets.Tabs
import com.bellatrixos.app_browser.widgets.dialogs.DialogInstaller
import com.bellatrixos.app_browser.widgets.dialogs.DialogSettings
import com.bellatrixos.app_browser.widgets.dialogs.UIDownloads
import com.bellatrixos.app_browser.widgets.dialogs.FinderTarget
import com.bellatrixos.app_browser.widgets.dialogs.UIFinder
import com.bellatrixos.app_browser.widgets.dialogs.asFinderTarget
import com.bellatrixos.interfaces.BackPressHandler
import com.bellatrixos.interfaces.MainActivityIn
import com.bellatrixos.widgets.FloatingLayout
import com.bellatrixos.widgets.MaxWidthHorizontalScrollView
import com.bellatrixos.widgets.UINotification
import com.bellatrixos.windows.Window
import com.bellatrixos.windows.WindowSize
import com.bellatrixos.windows.Windows
import com.bellatrixos.windows.drivers.Display
import com.bellatrixos.windows.installed_apps.models.InstalledApp
import java.lang.ref.WeakReference
import java.net.URLEncoder
import org.mozilla.geckoview.GeckoSession


import com.bellatrixos.app_browser.UIBrowser.Companion.DEFAULT_URL


/** Nama asli hasil dekompilasi: z(LayoutInflater, ViewGroup, Bundle). */
fun UIBrowser.z(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
    val view = inflater.inflate(R.layout.app_browser, container, false)
    v0 = view
    contentView = view
    val floating = view.findViewById<FloatingLayout>(R.id.main_view_br)
    y0 = floating
    WindowSize.a(floating, d1.c)
    val context = view.context
    u0 = context
    D0 = context as? MainActivityIn
    P0 = view.findViewById(R.id.btn_minimize)
    Q0 = view.findViewById(R.id.btn_resize)
    R0 = view.findViewById(R.id.btn_close)
    A0 = view.findViewById(R.id.titleBar)
    x0 = view.findViewById(R.id.tabStrip)
    C0 = view.findViewById(R.id.addressBar)
    K0 = view.findViewById(R.id.btn_back)
    L0 = view.findViewById(R.id.btn_fwd)
    M0 = view.findViewById(R.id.btn_reload)
    N0 = view.findViewById(R.id.btn_menu)
    S0 = view.findViewById(R.id.btn_new_tab)
    T0 = view.findViewById(R.id.btn_downloads)
    J0 = view.findViewById(R.id.btn_downloads_circle)
    O0 = view.findViewById(R.id.btn_install_ext)
    extensionsButton = view.findViewById(R.id.btn_extensions)
    listTabsButton = view.findViewById(R.id.btn_list_tabs)
    H0 = view.findViewById(R.id.tabScrollView)
    F0 = view.findViewById(R.id.overlay_container)
    G0 = view.findViewById(R.id.fullscreen_container)
    arguments?.let { U0 = it.getString("path") }
    return view
}

/** Whether the window is on screen: not minimised and not behind another Activity (the recent apps, say). */
fun UIBrowser.showsPages(): Boolean = isResumed && !isHidden

/**
 * Gecko draws into a surface of its own, so a page of a minimised or stopped window must stop drawing, and is let go
 * of by its view (see [GeckoTabView.setShown]) while the window is minimised.
 */
internal fun UIBrowser.syncPages() {
    z0?.y0?.setShown(showsPages())
}

/** Nama asli hasil dekompilasi: C(). */
fun UIBrowser.C() {
    if (Extensions.browser?.get() === this) Extensions.browser = null
    val settings = E0
    if (settings != null && settings.isShowing) settings.dismiss()
    val finder = b1
    if (finder != null) {
        finder.a()
        b1 = null
    }
    val downloads = a1
    if (downloads != null) {
        downloads.dismiss()
        downloads.f4665a = null
        a1 = null
    }
    val manager = Clipboard.b
    val listener = Clipboard.c
    if (manager == null || listener == null) return
    manager.removePrimaryClipChangedListener(listener)
    Clipboard.c = null
    Clipboard.b = null
}

/** Opens a tab for an extension (tabs.create); [ready] gets its session, which Gecko then loads the page into. */
fun UIBrowser.openExtensionTab(ready: (GeckoSession) -> Unit) {
    w0?.a("about:blank", ready)
    contentView?.bringToFront()
}

/** Firefox's tab tray over the page area: a grid of the open tabs, to jump to one, close one or open a new one. */
internal fun UIBrowser.showTabList() {
    val host = contentView?.findViewById<ViewGroup>(R.id.tabContainer) ?: return
    val context = u0 ?: return
    if (tray?.parent != null) {
        hideTray()
        return
    }
    val opened = com.bellatrixos.app_browser.widgets.FirefoxTabTray(context, this)
    tray = opened
    // The picture of the tab on screen is taken before the tray covers it, and the card is redrawn once it arrives.
    (z0 as? UIBrowserTab)?.captureThumbnail { opened.refresh() }
    host.addView(opened, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
}

/** Takes the tab tray away, as a tab is picked or the tray's button is pressed again. */
fun UIBrowser.hideTray() {
    val shown = tray ?: return
    (shown.parent as? ViewGroup)?.removeView(shown)
    tray = null
}

/**
 * Kompatibilitas dengan kelas Kotlin lain: memuat URL ke tab aktif.
 * Nama ini dipakai UIBrowserTab dan callback menu hasil port.
 */
fun UIBrowser.navigate(url: String) {
    z0?.y0?.loadUrl(url)
    C0?.setText(url)
    contentView?.bringToFront()
}

fun UIBrowser.p0() {
    if (!q0()) return
    val context = u0 ?: return
    val web = z0?.y0 ?: return
    val titleBar = A0 ?: return
    val activity = D0 ?: return
    val title = web.title
    val url = web.url
    if (title == null || url == null) {
        UINotification.a(context, "Page not loaded yet", null)
        return
    }
    val dialog = DialogInstaller(context, title, url, null)
    dialog.b = com.bellatrixos.app_browser.utils.InstallerMenuClick(
        web,
        context,
        activity,
        com.bellatrixos.app_browser.WebAppInstallResult(0, this)
    )
    val popup = dialog.f4656a
    popup.contentView?.measure(0, 0)
    popup.showAsDropDown(
        titleBar,
        (titleBar.width - (popup.contentView?.measuredWidth ?: 0)) / 2,
        0
    )
    val root = popup.contentView?.rootView ?: return
    val decor = root.rootView
    val manager = root.context.getSystemService("window") as? WindowManager
    val params = decor.layoutParams as? WindowManager.LayoutParams ?: return
    params.flags = 2
    params.dimAmount = 0.5f
    if (manager != null) manager.updateViewLayout(decor, params)
}

fun UIBrowser.q0(): Boolean = z0?.y0 != null

fun UIBrowser.s0(tab: UIBrowserTab, z: Boolean) {
    if (tab !== z0) return
    if (z) {
        M0?.setImageResource(R.drawable.app_title_ic_close_16)
        M0?.contentDescription = getString(R.string.nav_stop)
    } else {
        M0?.setImageResource(R.drawable.ui_browser_ic_reload_20)
        M0?.contentDescription = getString(R.string.nav_reload)
    }
    Z0 = false
}

internal fun UIBrowser.toolbarNav(index: Int) {
    when (index) {
        0 -> {
            val tab = z0 ?: return
            val web = tab.y0 ?: return
            if (web.canGoBack()) tab.y0?.goBack()
        }
        1 -> {
            val tab = z0 ?: return
            val web = tab.y0 ?: return
            if (web.canGoForward()) tab.y0?.goForward()
        }
        2 -> {
            val tab = z0 ?: return
            val web = tab.y0
            if (web != null) {
                if (!tab.B0) web.reload() else web.stopLoading()
            }
        }
        else -> showSettings()
    }
}

internal fun UIBrowser.toolbarAction(index: Int) {
    when (index) {
        0 -> WindowSize.c(d1)
        1 -> D0?.P(this)
        2 -> D0?.A(tag ?: "")
        3 -> w0?.a(DEFAULT_URL)
        4 -> {
            val button = T0 ?: return
            a1?.a(button, null, 3)
            if (X0) button.setImageResource(R.drawable.ui_browser_ic_downloads)
        }
        5 -> p0()
    }
}

internal fun UIBrowser.showSettings() {
    if (E0 == null) {
        val context = u0 ?: return
        val settings = DialogSettings(context, B0)
        E0 = settings
        settings.f4658d = com.bellatrixos.app_browser.BrowserSettingsMenu(this)
    }
    val settings = E0 ?: return
    val anchor = N0 ?: return
    settings.contentView?.measure(
        View.MeasureSpec.makeMeasureSpec(0, 0),
        View.MeasureSpec.makeMeasureSpec(0, 0)
    )
    val measuredWidth = settings.contentView?.measuredWidth ?: 0
    val offset = if (Display.f4898a) {
        -(anchor.width + settings.f4657a)
    } else {
        -(measuredWidth - settings.f4657a)
    }
    settings.showAsDropDown(anchor, offset, 0)
}