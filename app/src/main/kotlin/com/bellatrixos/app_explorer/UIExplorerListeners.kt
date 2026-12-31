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


// --- helper classes (file-private, within app_explorer) ---

internal class ExplorerFocusResizeListener(
    val explorer: UIExplorer,
    val view: View
) : Window.OnResizeStateChangeListener, FloatingLayout.OnAppFocusListener {
    override fun a() {
        view.bringToFront()
        explorer.J0?.d(explorer)
        explorer.B0?.setFocusState(true)
        explorer.e1 = true
    }

    override fun b(i2: Int) {
        val floating = explorer.B0 ?: return
        WindowSize.d(view, floating, explorer.N0)
        WindowSize.f(floating, explorer.A0, i2)
        if (explorer.f1) return
        WindowSize.g(i2, "UIExplorer", explorer.F0)
    }
}

internal class ExplorerRunnable(
    val v: UIExplorer,
    val u: Int,
    val view: View? = null,
    val pathString: String? = null
) : Runnable {
    override fun run() {
        when (u) {
            0 -> v.x0?.setText(R.string.st_menu_loading)
            1 -> {
                val fileArrListFiles = v.G0?.listFiles()
                if (fileArrListFiles != null) {
                    val arrayList = ArrayList<FileMeta>(fileArrListFiles.size)
                    for (file in fileArrListFiles) arrayList.add(FileMeta(file))
                    AppExecutors.c().post(ExplorerListResultRunnable(v, arrayList))
                }
            }
            2 -> v.Y0?.selectAll()
            3 -> loadHomeDrives()
            12 -> applyPathTruncation()
            100 -> initAsync(view)
        }
    }

    internal fun applyPathTruncation() {
        val uIExplorer2 = v
        val edit = uIExplorer2.Y0 ?: return
        val width = edit.width - (edit.paddingEnd * 2)
        val paint = edit.paint
        val sb = uIExplorer2.d1
        sb.setLength(0)
        val strArr = (pathString ?: return).split("/").toTypedArray()
        for (str in strArr) {
            if (str.isNotEmpty()) {
                sb.append("   ›   ")
                sb.append(str)
            }
        }
        val full = (uIExplorer2.c1 ?: "") + sb.toString()
        uIExplorer2.b1 = full
        val f2 = width.toFloat()
        if (paint.measureText(full) <= f2) {
            edit.setText(full)
            return
        }
        val sb2 = uIExplorer2.n1
        sb2.setLength(0)
        sb2.append("   ›   …")
        for (length in strArr.indices.reversed()) {
            val str3 = strArr[length]
            if (str3.isEmpty()) continue
            sb2.insert(8, "   ›   ")
            sb2.insert(15, str3)
            sb.setLength(0)
            sb.append(uIExplorer2.c1 ?: "")
            sb.append(sb2)
            if (paint.measureText(sb, 0, sb.length) > f2) {
                sb2.delete(8, str3.length + 15)
                val truncated = (uIExplorer2.c1 ?: "") + sb2.toString()
                uIExplorer2.b1 = truncated
                edit.setText(truncated)
                return
            }
        }
        val truncated = (uIExplorer2.c1 ?: "") + sb2.toString()
        uIExplorer2.b1 = truncated
        edit.setText(truncated)
    }

    internal fun initAsync(root: View?) {
        val uIExplorer3 = v
        val rootView = root ?: return
        val prefs = SharedPrefs.f4755a
        val showSide = (prefs?.getBoolean("file_explorer_side_nav_enabled", true) ?: true) && uIExplorer3.w0 == 2
        if (Files.f4681h == -1) {
            Files.f4681h = prefs?.getInt("file_explorer_files_view_type", 0) ?: 0
        }
        if (Files.f4679e == null) {
            val i2 = prefs?.getInt("file_sort_by", 0) ?: 0
            var found: SortBy? = null
            for (s in SortBy.values()) if (s.u == i2) { found = s; break }
            Files.f4679e = found ?: SortBy.NAME_ASC
        }
        if (Files.f4680f == null) {
            val i4 = prefs?.getInt("downloads_sort_by", 3) ?: 3
            var found: SortBy = SortBy.NAME_ASC
            for (s in SortBy.values()) if (s.u == i4) { found = s; break }
            Files.f4680f = found
        }
        val ctx = uIExplorer3.v0 ?: rootView.context
        uIExplorer3.E0 = FileAdapter(ctx)
        if (showSide) {
            val strArr2 = uIExplorer3.D0
            val str6 = uIExplorer3.C0
            val zContains = str6?.contains("img/**") == true
            val arrayList2 = ArrayList<NavigationItem>()
            if (strArr2 != null && strArr2.size >= 5) {
                arrayList2.add(NavigationItem(R.drawable.img_exp_folder_downloads_18, 2, strArr2[1], false))
                arrayList2.add(NavigationItem(R.drawable.img_exp_folder_documents_18, 1, strArr2[0], false))
                arrayList2.add(NavigationItem(R.drawable.img_exp_folder_images_18, 4, strArr2[3], false))
                arrayList2.add(NavigationItem(R.drawable.img_exp_folder_music_18, 3, strArr2[2], false))
                arrayList2.add(NavigationItem(R.drawable.img_exp_folder_videos_18, 5, strArr2[4], true))
            }
            val z2 = !zContains
            arrayList2.add(NavigationItem(R.drawable.img_exp_drive_nav_pc_18, ctx.getString(R.string.explorer_str_this_pc), 7, z2, 0))
            arrayList2.add(NavigationItem(R.drawable.img_exp_drive_nav_18, ctx.getString(R.string.storage_internal), 8, z2, 0))
            linuxHome(ctx)?.let { home ->
                val linuxItem = NavigationItem(R.drawable.img_nav_linux_20, ctx.getString(R.string.explorer_linux_home), 10, z2, 0)
                linuxItem.f4690d = home.absolutePath
                arrayList2.add(linuxItem)
            }
            uIExplorer3.K0 = NavigationAdapter(ctx, arrayList2)
        }
        AppExecutors.c().post { uIExplorer3.setupAfterInit(rootView, showSide) }
    }

    internal fun loadHomeDrives() {
        val uIExplorer = v
        val arrayList2 = uIExplorer.X0
        arrayList2.clear()
        val context = uIExplorer.v0 ?: return
        val strArr = uIExplorer.D0 ?: return
        val navigationAdapter = uIExplorer.K0
        val prefs = SharedPrefs.f4755a
        if (prefs?.getBoolean("file_explorer_home_shortcuts_enabled", true) != false) {
            arrayList2.add(DriveItem(context.getString(R.string.explorer_home_dirs_title)))
            arrayList2.add(DriveItem(strArr[0], R.drawable.img_folder_documents, 1))
            arrayList2.add(DriveItem(strArr[1], R.drawable.img_folder_downloads, 2))
            arrayList2.add(DriveItem(strArr[2], R.drawable.img_folder_music, 3))
            arrayList2.add(DriveItem(strArr[3], R.drawable.img_folder_images, 4))
            arrayList2.add(DriveItem(strArr[4], R.drawable.img_folder_videos, 5))
        }
        arrayList2.add(DriveItem(context.getString(R.string.explorer_home_dirs_drives_title)))
        if (Global.w == null) {
            Global.w = StorageDirs.a(context, Environment.getExternalStorageDirectory())
        }
        val internal = Global.w
        if (internal != null) {
            arrayList2.add(
                DriveItem(
                    context.getString(R.string.storage_internal),
                    R.drawable.img_drive,
                    internal.c(),
                    internal.b(),
                    internal.a()
                )
            )
        }
        linuxHome(context)?.let { home ->
            arrayList2.add(
                DriveItem(
                    context.getString(R.string.explorer_linux_home),
                    R.drawable.img_nav_linux_20,
                    context.getString(R.string.explorer_linux_home_detail),
                    0,
                    home.absolutePath,
                ),
            )
        }
        val externalFilesDirs = context.getExternalFilesDirs(null) ?: emptyArray()
        var c3 = 'D'
        for (file2 in externalFilesDirs) {
            if (file2 == null) continue
            val internalPath = Global.w?.a() ?: continue
            if (file2.absolutePath.startsWith(internalPath)) continue
            if (!Environment.isExternalStorageRemovable(file2)) continue
            if (file2.absolutePath.startsWith(context.filesDir.path)) continue
            val storageStatA = StorageDirs.a(context, file2)
            arrayList2.add(
                DriveItem(
                    context.getString(R.string.storage_external, c3),
                    R.drawable.img_drive_removable,
                    storageStatA.c(),
                    storageStatA.b(),
                    storageStatA.a()
                )
            )
            if (navigationAdapter != null) {
                val navItem = NavigationItem(R.drawable.img_exp_drive_nav_18, 9, context.getString(R.string.storage_external, c3), false)
                navItem.f4690d = storageStatA.a()
                navigationAdapter.z.add(navItem)
                AppExecutors.c().post { navigationAdapter.notifyDataSetChanged() }
            }
            c3++
        }
        val driveAdapter = DriveAdapter(uIExplorer.v0 ?: context, arrayList2)
        val gridLayoutManager = GridAutofillLayoutManager(context)
        gridLayoutManager.M = context
        gridLayoutManager.r1(R.dimen.ui_200dp)
        AppExecutors.c().post {
            val home = uIExplorer.P0 ?: return@post
            val ctx2 = uIExplorer.v0 ?: return@post
            val onFolder = androidx.core.util.Consumer<Any> { obj -> (obj as? Int)?.let { uIExplorer.x0(it) } }
            val onInternal = androidx.core.util.Consumer<Any> { obj -> (obj as? String)?.let { uIExplorer.v0(it) } }
            val onExternal = androidx.core.util.Consumer<Any> { obj -> (obj as? String)?.let { uIExplorer.w0(it) } }
            com.bellatrixos.app_explorer.drives.Drives.a(
                ctx2, home, driveAdapter, home, gridLayoutManager,
                arrayList2, onFolder, onInternal, onExternal
            )
            uIExplorer.m1 = driveAdapter.itemCount
            if (uIExplorer.O0?.visibility == View.INVISIBLE) {
                uIExplorer.l1?.a(-1, uIExplorer.m1)
            }
        }
    }
}

internal class ExplorerLoadRunnable(
    val explorer: UIExplorer,
    val file: File,
    val i2: Int
) : Runnable {
    override fun run() {
        val fileArrListFiles = file.listFiles()
        val arrayList = ArrayList<FileMeta>()
        if (fileArrListFiles != null) {
            for (f in fileArrListFiles) arrayList.add(FileMeta(f))
        }
        AppExecutors.c().post {
            if (file == explorer.g1) {
                explorer.i1?.let { explorer.j1.removeCallbacks(it) }
                if (fileArrListFiles == null) {
                    explorer.A0(i2)
                    return@post
                }
                UIExplorer.o1 = true
                val size = arrayList.size
                explorer.E0?.K(arrayList, i2) {
                    AppExecutors.c().post {
                        if (explorer.g1 == file) {
                            explorer.x0?.visibility = View.GONE
                            explorer.l1?.a(Files.f4681h, size)
                        }
                    }
                }
                explorer.O0?.let {
                    it.u1.clear()
                    it.t1.clear()
                    it.p1 = false
                    it.o1 = false
                }
                explorer.l1?.a(Files.f4681h, size)
            }
        }
    }
}

internal class ExplorerListResultRunnable(
    val explorer: UIExplorer,
    val list: ArrayList<FileMeta>
) : Runnable {
    override fun run() {
        explorer.z0?.setText("")
        val fileAdapter = explorer.E0 ?: return
        val copy = ArrayList(list)
        fileAdapter.H.clear()
        fileAdapter.H.addAll(copy)
        Files.b(fileAdapter.H as MutableList<Any>, fileAdapter.z)
        fileAdapter.submitList(fileAdapter.D(fileAdapter.H))
        fileAdapter.I.clear()
    }
}

internal class ExplorerClick(val explorer: UIExplorer, val u: Int) : View.OnClickListener {
    override fun onClick(view: View) {
        when (u) {
            0 -> explorer.p0()
            1 -> explorer.J0?.A(explorer.tag ?: "")
            2 -> {
                val file = explorer.G0
                val parentFile = file?.parentFile
                if (file == null || parentFile == null) {
                    explorer.C0()
                } else {
                    explorer.s0(parentFile)
                    explorer.G0 = parentFile
                }
            }
            3 -> explorer.t0()
            4 -> {
                val stack = explorer.V0
                if (stack.isNotEmpty()) {
                    try {
                        val file2 = stack.pop()
                        explorer.s0(file2)
                        explorer.G0 = file2
                        if (file2 == explorer.H0 && explorer.O0?.visibility == View.INVISIBLE) {
                            explorer.D0()
                        }
                    } catch (_: Exception) {
                    }
                }
            }
            5 -> {
                if (explorer.P0?.visibility != View.VISIBLE && explorer.G0 != null) {
                    AppExecutors.b().execute(ExplorerRunnable(explorer, 1))
                }
            }
            6 -> WindowSize.c(explorer.N0)
            else -> explorer.p0()
        }
    }
}

internal class ExplorerEnterPressed(val explorer: UIExplorer) : Navigation.OnEnterPressedListener {
    override fun f(str: String) {
        // Navigasi manual lewat address bar: coba buka path.
        try {
            if (str.isNotEmpty()) explorer.v0(str)
        } catch (_: Exception) {
        }
    }
}

internal class ExplorerEmptyPress(val explorer: UIExplorer) : FilesRecyclerView.OnEmptyPressListener {
    override fun a() {
        explorer.u0?.requestFocus()
    }
}

internal class ExplorerEmptyLongPress(val explorer: UIExplorer) : FilesRecyclerView.OnEmptyLongPressListener {
    override fun e(iArr: IntArray) = ExplorerMenu.forEmpty(explorer, iArr)
}

internal class ExplorerContextMenu(val explorer: UIExplorer) :
    com.bellatrixos.app_explorer.files.interfaces.OnContextMenuListener<Any> {
    override fun d(iArr: IntArray, obj: Any) {
        val meta = obj as? FileMeta ?: return
        ExplorerMenu.forItem(explorer, iArr, meta)
    }
}

internal class ExplorerItemCountListener(val explorer: UIExplorer) : FileAdapter.OnItemAddRemoveListener {
    override fun b(i2: Int) {
        if (explorer.G0 != null) {
            explorer.l1?.a(Files.f4681h, i2)
        }
    }
}

internal class ExplorerNavClick(val explorer: UIExplorer) : NavigationAdapter.OnItemClickListener {
    override fun c(str: String?, i2: Int, i3: Int) {
        when (i2) {
            0, 7 -> explorer.C0()
            in 1..5 -> explorer.x0(i2)
            6 -> {
                val path = str ?: return
                explorer.y0(path)
            }
            8 -> explorer.v0(Global.w?.a() ?: Environment.getExternalStorageDirectory().absolutePath)
            9 -> if (str != null) explorer.w0(str)
            10 -> if (str != null) explorer.v0(str)
        }
    }
}

internal class ExplorerInflateListener(val explorer: UIExplorer, val type: Int) : ViewStub.OnInflateListener {
    override fun onInflate(stub: ViewStub, inflated: View) {
        if (type == 0) {
            // Footer/picker inflate: perilaku detail bergantung pada komponen picker
            // (FilePicker, FILE_IMG, androidx.activity.result.a.k, app_settings.adapters.a, f.c)
            // yang berada di luar scope app_explorer; layout tetap di-inflate.
        }
    }
}
