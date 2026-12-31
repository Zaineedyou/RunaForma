package com.bellatrixos.app_explorer

import android.content.Context
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewStub
import android.widget.EditText
import android.widget.ImageButton
import android.widget.TextView
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.bellatrixos.App
import com.bellatrixos.AppExecutors
import com.bellatrixos.R
import com.bellatrixos.Runtime
import com.bellatrixos.UIFragment
import com.bellatrixos.app_explorer.UIExplorer.Companion.GUEST_SEPARATOR
import com.bellatrixos.app_explorer.drives.DriveAdapter
import com.bellatrixos.app_explorer.drives.DriveItem
import com.bellatrixos.app_explorer.drives.StorageDirs
import com.bellatrixos.app_explorer.files.FileAdapter
import com.bellatrixos.app_explorer.files.Files
import com.bellatrixos.app_explorer.files.SortBy
import com.bellatrixos.app_explorer.navigation.Navigation
import com.bellatrixos.app_explorer.navigation.NavigationAdapter
import com.bellatrixos.app_explorer.navigation.NavigationItem
import com.bellatrixos.database.SharedPrefs
import com.bellatrixos.interfaces.BackPressHandler
import com.bellatrixos.interfaces.MainActivityIn
import com.bellatrixos.ui.files.FilesScreen
import com.bellatrixos.variables.Global
import com.bellatrixos.widgets.ExplorerFilesInfoView
import com.bellatrixos.widgets.FilesRecyclerView
import com.bellatrixos.widgets.FloatingLayout
import com.bellatrixos.widgets.GridAutofillLayoutManager
import com.bellatrixos.widgets.SelectionOverlayView
import com.bellatrixos.widgets.UITitleBar
import com.bellatrixos.windows.Window
import com.bellatrixos.windows.WindowSize
import com.bellatrixos.windows.Windows
import com.bellatrixos.windows.files.FileIntent
import com.bellatrixos.windows.files.FileMeta
import com.bellatrixos.windows.files.FileShortcut
import com.bellatrixos.windows.files.clipboard.Clipboards
import com.bellatrixos.windows.files.operations.Paste
import com.bellatrixos.windows.installed_apps.models.InstalledApp
import com.davemorrissey.labs.subscaleview.BuildConfig
import java.io.File
import java.util.ArrayList
import java.util.HashSet
import java.util.Stack

/** Replaces the legacy file browser with the ported guest Files inside this RunaForma window. */
internal fun UIExplorer.installGuest(view: View, raw: String) {
    guestClosing = false
    val parts = raw.split(GUEST_SEPARATOR, limit = 2)
    guestPath = parts.getOrNull(1)?.takeIf { it.isNotEmpty() }
    guestRuntime = (requireContext().applicationContext as? App)?.runtime ?: return

    val floating = B0 ?: return
    val title = A0 ?: return
    val path = guestPath
    title.setTitle(
        getString(R.string.guest_files_title),
    )

    view.findViewById<View>(R.id.explorer_top_navigation)?.visibility = View.GONE
    I0?.visibility = View.GONE
    O0?.visibility = View.GONE
    P0?.visibility = View.GONE
    x0?.visibility = View.GONE
    h1?.visibility = View.GONE
    L0?.visibility = View.GONE
    M0?.visibility = View.GONE
    Y0?.visibility = View.GONE
    Z0?.visibility = View.GONE
    Q0?.visibility = View.GONE
    R0?.visibility = View.GONE
    S0?.visibility = View.GONE
    T0?.visibility = View.GONE

    val compose = view.findViewById<ComposeView>(R.id.guest_compose_host) ?: return
    compose.visibility = View.VISIBLE
    compose.setViewTreeLifecycleOwner(viewLifecycleOwner)
    compose.setViewTreeSavedStateRegistryOwner(viewLifecycleOwner as SavedStateRegistryOwner)

    val focusResize =
        object : FloatingLayout.OnAppFocusListener, Window.OnResizeStateChangeListener {
            override fun a() {
                view.bringToFront()
                j0(true)
                J0?.d(this@installGuest)
                floating.setFocusState(true)
            }

            override fun b(i2: Int) {
                WindowSize.d(view, floating, N0)
                WindowSize.f(floating, title, i2)
                WindowSize.g(i2, "UIExplorer", F0)
            }
        }
    N0.f4870e = focusResize
    floating.setOnFocusListener(focusResize)
    title.setResizeBtnListener { WindowSize.c(N0) }
    title.setMinimizeBtnListener { J0?.A(tag ?: "") }
    title.setCloseBtnListener { closeGuest() }

    val runtime = guestRuntime
    compose.setContent {
        CompositionLocalProvider(LocalActivityResultRegistryOwner provides requireActivity()) {
            FilesScreen(runtime, path ?: "/root", onExit = this@installGuest::closeGuest)
        }
    }
}

internal fun UIExplorer.closeGuest() {
    if (guestClosing) return
    guestClosing = true
    p0()
}

/** Selects a navigation row by its stable id, never by its list position. */
internal fun UIExplorer.selectNav(id: Int) {
    val navigationAdapter = K0 ?: return
    for (i3 in navigationAdapter.z.indices) {
        if (navigationAdapter.z[i3].f4689a == id) {
            navigationAdapter.B(i3)
            return
        }
    }
}

/** Wires the inflated explorer view: adapters, navigation pane, toolbar buttons and listeners. */
internal fun UIExplorer.setupAfterInit(view: View, z: Boolean) {
    val adapter = E0 ?: return
    val files = O0 ?: return
    val c0Path = C0
    if (c0Path == null) {
        AppExecutors.a().execute(ExplorerRunnable(this, 3))
    } else {
        try {
            val context = v0 ?: view.context
            if (Global.w == null) {
                Global.w = StorageDirs.a(context, Environment.getExternalStorageDirectory())
            }
            H0 = Environment.getExternalStorageDirectory()
            val isImg = c0Path.contains("img/**")
            val isTxt = c0Path.contains("txt/**")
            val file = when {
                isImg -> {
                    q0(); D0(); Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                }
                isTxt || isImg -> {
                    q0(); D0(); File(Global.w?.a() ?: Environment.getExternalStorageDirectory().absolutePath)
                }
                else -> {
                    D0(); File(c0Path)
                }
            }
            s0(file)
        } catch (_: Exception) {
        }
    }
    adapter.I(Files.f4681h, files, true)
    files.adapter = adapter
    files.itemAnimator = null
    files.setHasFixedSize(true)
    files.setItemViewCacheSize(20)
    files.setOnEmptyLongPressListener(ExplorerEmptyLongPress(this))
    adapter.E = com.bellatrixos.searchapp.SearchResultClick(1, this)
    adapter.F = ExplorerContextMenu(this)
    files.setOnEmptyPressListener(ExplorerEmptyPress(this))

    if (z) {
        val nav = I0
        val prefs = SharedPrefs.f4755a
        val navWidth = prefs?.getInt("file_explorer_side_nav_width", 0) ?: 0
        if (nav != null && navWidth != 0) {
            val lp = nav.layoutParams
            lp.width = navWidth
            nav.layoutParams = lp
        }
        nav?.adapter = K0
        nav?.itemAnimator = null
        nav?.layoutManager = LinearLayoutManager(v0, RecyclerView.VERTICAL, false)
        K0?.A = ExplorerNavClick(this)
        val navAdapter = K0
        if (navAdapter != null) {
            val sel = when {
                c0Path == null -> navAdapter.A(7)
                c0Path.contains("img/**") -> navAdapter.A(2)
                else -> navAdapter.A(8)
            }
            navAdapter.B(sel)
        }
        val search = z0
        val fileAdapter = E0
        if (search != null && fileAdapter != null) Navigation.b(search, fileAdapter)
        val ctx = v0
        val rv = I0
        val handle = L0
        val grip = M0
        if (ctx != null && rv != null && handle != null && grip != null) {
            Navigation.a(ctx, rv, handle, grip)
        }
    }

    if ((Global.f4838e) > 0.8f && l1 == null) {
        l1 = k1?.inflate() as? ExplorerFilesInfoView
    }
    N0.f4870e = ExplorerFocusResizeListener(this, view)
    val isImgPicker = c0Path?.contains("img/**") == true || c0Path?.contains("txt/**") == true
    S0?.isEnabled = !isImgPicker
    S0?.setOnClickListener(ExplorerClick(this, 2))
    Q0?.setOnClickListener(ExplorerClick(this, 3))
    R0?.setOnClickListener(ExplorerClick(this, 4))
    T0?.setOnClickListener(ExplorerClick(this, 5))
    A0?.setResizeBtnListener { WindowSize.c(N0) }
    A0?.setCloseBtnListener { p0() }
    A0?.setMinimizeBtnListener { J0?.A(tag ?: "") }

    val filesRv = O0
    val homeRv = P0
    val addr = Y0
    val search = z0
    if (filesRv != null && addr != null && search != null) {
        filesRv.setOnTouchListener(com.bellatrixos.app_explorer.navigation.NavigationTouchListener(addr, search, 0))
    }
    if (homeRv != null && addr != null && search != null) {
        homeRv.setOnTouchListener(com.bellatrixos.app_explorer.navigation.NavigationTouchListener(addr, search, 1))
    }
    val editText3 = Y0
    if (editText3 != null) {
        val bVar = ExplorerEnterPressed(this)
        editText3.setOnEditorActionListener { textView, i7, keyEvent ->
            var z2 = false
            if (i7 == 2 || i7 == 6 || i7 == 3 || i7 == 4) {
                bVar.f(textView.text.toString().trim())
                editText3.clearFocus()
                z2 = true
            }
            if (keyEvent != null && keyEvent.keyCode == 66 && keyEvent.action == 0) {
                bVar.f(textView.text.toString().trim())
                editText3.clearFocus()
                z2 = true
            }
            z2
        }
        editText3.setOnFocusChangeListener { _, hasFocus ->
            editText3.setText(if (hasFocus) a1 else b1)
            if (hasFocus) editText3.post(ExplorerRunnable(this, 2))
        }
    }
    E0?.D = ExplorerItemCountListener(this)
    h1?.let { files.n0(it) }
    files.setContextMenuListener(E0?.F)
}
