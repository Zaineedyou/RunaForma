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
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bellatrixos.AppExecutors
import com.bellatrixos.R
import com.bellatrixos.UIFragment
import com.bellatrixos.app_explorer.drives.DriveAdapter
import com.bellatrixos.app_explorer.drives.DriveItem
import com.bellatrixos.app_explorer.drives.StorageDirs
import com.bellatrixos.app_explorer.files.FileAdapter
import com.bellatrixos.app_explorer.files.Files
import com.bellatrixos.app_explorer.files.SortBy
import com.bellatrixos.app_explorer.navigation.Navigation
import com.bellatrixos.app_explorer.navigation.NavigationAdapter
import com.bellatrixos.app_explorer.navigation.NavigationItem
import com.bellatrixos.App
import com.bellatrixos.Runtime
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
import com.bellatrixos.edit

fun UIExplorer.p0() {
    // The shell X button must really close every Explorer/Files window,
    // not just hide it and leave a dead taskbar entry and stale focus behind.
    J0?.closeWindow(this)
    if (Windows.f4883f == this) Windows.f4883f = null
}

fun UIExplorer.q0() {
    A0?.let {
        it.w.visibility = View.GONE
        it.x.visibility = View.GONE
    }
    y0?.let { stub ->
        stub.setOnInflateListener(ExplorerInflateListener(this, 0))
        stub.inflate()
    }
}

fun UIExplorer.s0(file: File) {
    E0?.F()
    if (file.isDirectory() || file.list() != null) {
        try {
            if (f1 && Global.w?.a() == file.absolutePath) {
                A0(0)
            } else {
                z0(file)
            }
            B0(file)
            return
        } catch (_: Exception) {
            val ctx = v0 ?: return
            Files.a(ctx, ctx.getString(R.string.toast_folder_opening_error))
            return
        }
    } else {
        val ctx = v0 ?: return
        if (P0?.visibility == View.VISIBLE) {
            Files.a(ctx, ctx.getString(R.string.toast_folder_not_found))
            return
        }
        x0?.setText(R.string.toast_folder_not_found)
        x0?.visibility = View.VISIBLE
    }
}

fun UIExplorer.t0() {
    if (U0.isEmpty()) return
    U0.pop()
    G0?.let { V0.push(it) }
    try {
        if (G0 != H0) {
            val file = U0.pop()
            s0(file)
            G0 = file
            R0?.isEnabled = true
        } else {
            C0()
        }
    } catch (_: Exception) {
        C0()
    }
}

/** Edits [file] in nano, in a terminal window. */
fun UIExplorer.openEditor(file: File) {
    val runtime = (v0?.applicationContext as? App)?.runtime ?: return
    runtime.edit(runtime.proot.guestPath(file) ?: file.absolutePath)
}

fun UIExplorer.u0(fileMeta: FileMeta) {
    try {
        val z = fileMeta.linkFile
        var file = fileMeta.file
        if (z) {
            val clipboardItemA = FileShortcut.a(file) ?: return
            val str = clipboardItemA.f4921a
            when (clipboardItemA.c) {
                1 -> {
                    J0?.M(str, null, "")
                    return
                }
                2 -> {
                    val ctx = v0 ?: return
                    val act = J0 ?: return
                    FileIntent.b(ctx, File(str), FileIntent.AppLauncher { tag, extra -> act.c0(tag, extra) })
                    return
                }
                3 -> file = File(str)
                else -> return
            }
        } else if (file.isFile && !fileMeta.isDirectory) {
            // Only a regular file is opened as one: anything else is tried as a folder below, not sent to the
            // editor or another app as if it were unreadable data.
            val ctx = v0 ?: return
            val act = J0 ?: return
            // Like a file manager: media in its app, text and code in the editor of this window, documents,
            // archives and packages in whichever app takes them, and an unknown extension by what is inside.
            val tag = FileIntent.appTag(file)
            when {
                tag != null && tag != "UINotepad" && tag != "UIBrowser" ->
                    FileIntent.b(ctx, file, FileIntent.AppLauncher { t, extra -> act.c0(t, extra) })
                FileKinds.route(file.name) == FileKinds.Route.EXTERNAL -> FileIntent.a(ctx, file)
                else -> openEditor(file)
            }
            return
        }
        s0(file)
    } catch (_: IndexOutOfBoundsException) {
    }
}

fun UIExplorer.v0(str: String) {
    val file = File(str)
    H0 = file
    val ctx = v0
    if (!file.exists()) {
        if (ctx != null) Files.a(ctx, ctx.getString(R.string.toast_folder_not_found))
    } else if (file.canRead()) {
        D0()
        s0(file)
    } else {
        if (ctx != null) Files.a(ctx, ctx.getString(R.string.toast_device_opening_error))
    }
}

fun UIExplorer.w0(str: String?) {
    if (str == null) return
    try {
        val idx = str.indexOf("/Android/data/")
        val path = if (idx != -1) str.substring(0, idx) else str
        v0(path)
    } catch (_: Exception) {
        val ctx = v0 ?: return
        Files.a(ctx, ctx.getString(R.string.toast_device_opening_error))
    }
}

fun UIExplorer.x0(i2: Int) {
    val externalStoragePublicDirectory = when (i2) {
        1 -> Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
        2 -> Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        3 -> Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
        4 -> Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
        5 -> Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES)
        else -> File(BuildConfig.FLAVOR)
    }
    if (externalStoragePublicDirectory.exists() && externalStoragePublicDirectory.isDirectory()) {
        D0()
        s0(externalStoragePublicDirectory)
        H0 = externalStoragePublicDirectory
    } else {
        val ctx = v0
        if (ctx != null) Files.a(ctx, ctx.getString(R.string.toast_folder_not_found))
    }
    selectNav(i2)
}

fun UIExplorer.y0(str: String) {
    val file = File(str)
    H0 = file
    val ctx = v0
    if (!file.exists()) {
        if (ctx != null) Files.a(ctx, ctx.getString(R.string.toast_folder_not_found))
        return
    }
    if (!file.canRead()) {
        if (ctx != null) Files.a(ctx, ctx.getString(R.string.toast_device_opening_error))
        return
    }
    D0()
    s0(file)
    K0?.B(6)
}

fun UIExplorer.z0(file: File) {
    x0?.text = null
    x0?.visibility = View.VISIBLE
    val i2 = if (Files.f4677a == file.absolutePath) Files.f4678d else 0
    g1 = file
    UIExplorer.o1 = false
    val runnable = ExplorerRunnable(this, 0)
    i1 = runnable
    j1.postDelayed(runnable, 800L)
    AppExecutors.b().execute(ExplorerLoadRunnable(this, file, i2))
}
