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

/** The installed Linux home, at the proot path the guest calls /root. */
internal fun linuxHome(context: Context): File? =
    (context.applicationContext as? App)?.runtime?.proot?.home?.takeIf { it.isDirectory }

/** Fragment penjelajah berkas. */
class UIExplorer : UIFragment(), BackPressHandler {
    companion object {
        @JvmField var o1: Boolean = true

        internal const val GUEST_PREFIX = "guest:"
        internal const val GUEST_FILES = GUEST_PREFIX + "files"
        internal const val GUEST_SEPARATOR = "\u001f"

        /** Encodes a guest Files request in the one string argument the window system carries. */
        fun filesArg(path: String?): String = GUEST_FILES + GUEST_SEPARATOR + path.orEmpty()
    }

    @JvmField var A0: UITitleBar? = null
    @JvmField var B0: FloatingLayout? = null
    @JvmField var D0: Array<String>? = null
    @JvmField var E0: FileAdapter? = null
    @JvmField var F0: InstalledApp? = null
    @JvmField var G0: File? = null
    @JvmField var H0: File? = null
    @JvmField var I0: RecyclerView? = null
    @JvmField var J0: MainActivityIn? = null
    @JvmField var K0: NavigationAdapter? = null
    @JvmField var L0: View? = null
    @JvmField var M0: ImageButton? = null
    @JvmField var O0: FilesRecyclerView? = null
    @JvmField var P0: FilesRecyclerView? = null
    @JvmField var Q0: ImageButton? = null
    @JvmField var R0: ImageButton? = null
    @JvmField var S0: ImageButton? = null
    @JvmField var T0: ImageButton? = null
    @JvmField var Y0: EditText? = null
    @JvmField var Z0: EditText? = null
    @JvmField var a1: String? = null
    @JvmField var b1: String? = null
    @JvmField var c1: String? = null
    @Volatile @JvmField var g1: File? = null
    @JvmField var h1: SelectionOverlayView? = null
    @JvmField var i1: Runnable? = null
    @JvmField var k1: ViewStub? = null
    @JvmField var l1: ExplorerFilesInfoView? = null
    @JvmField var u0: View? = null
    @JvmField var v0: Context? = null
    @JvmField var w0: Int = 0
    @JvmField var x0: TextView? = null
    @JvmField var y0: ViewStub? = null
    @JvmField var z0: EditText? = null
    @JvmField var C0: String? = null

    /** Set when this Explorer instance hosts the ported guest Files instead of the legacy browser. */
    internal var guestPath: String? = null
    internal lateinit var guestRuntime: Runtime
    internal var guestClosing = false

    @JvmField val N0: Window = Window(0)
    @JvmField val U0: Stack<File> = Stack()
    @JvmField val V0: Stack<File> = Stack()
    @JvmField val W0: ArrayList<FileMeta> = ArrayList()
    @JvmField val X0: ArrayList<DriveItem> = ArrayList()
    @JvmField val d1: StringBuilder = StringBuilder()
    @JvmField var e1: Boolean = true
    @JvmField var f1: Boolean = false
    @JvmField val j1: Handler = Handler(Looper.getMainLooper())
    @JvmField var m1: Int = 0
    @JvmField val n1: StringBuilder = StringBuilder(64)

    // --- Fragment lifecycle (z/L/A mapping) ---

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = z(inflater, container, savedInstanceState)

    fun z(inflater: LayoutInflater, viewGroup: ViewGroup?, bundle: Bundle?): View {
        val viewInflate = inflater.inflate(R.layout.explorer, viewGroup, false)
        val floatingLayout = viewInflate.findViewById<FloatingLayout>(R.id.main_view_explorer)
        B0 = floatingLayout
        WindowSize.a(floatingLayout, N0.c)
        val context = viewInflate.context
        v0 = context
        J0 = context as? MainActivityIn
        w0 = context.resources.configuration.orientation
        x0 = viewInflate.findViewById(R.id.empty_view)
        k1 = viewInflate.findViewById(R.id.filesInfoStub)
        z0 = viewInflate.findViewById(R.id.searchBar)
        Y0 = viewInflate.findViewById(R.id.addressBar)
        u0 = viewInflate.findViewById(R.id.contextPos)
        y0 = viewInflate.findViewById(R.id.file_footer)
        A0 = viewInflate.findViewById(R.id.titleBar)
        P0 = viewInflate.findViewById(R.id.home_grid_view)
        O0 = viewInflate.findViewById(R.id.files_grid_view)
        I0 = viewInflate.findViewById(R.id.explorer_navigation)
        Z0 = viewInflate.findViewById(R.id.renameEditText)
        h1 = viewInflate.findViewById(R.id.selectionOverlay)
        L0 = viewInflate.findViewById(R.id.navResizeHandle)
        M0 = viewInflate.findViewById(R.id.navGrip)
        T0 = viewInflate.findViewById(R.id.btn_navigate_reload)
        S0 = viewInflate.findViewById(R.id.btn_navigate_up)
        Q0 = viewInflate.findViewById(R.id.btn_navigate_back)
        R0 = viewInflate.findViewById(R.id.btn_navigate_forward)
        S0?.isEnabled = false
        Q0?.isEnabled = false
        R0?.isEnabled = false
        c0 = viewInflate
        return viewInflate
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        L(view, savedInstanceState)
    }

    fun L(view: View, bundle: Bundle?) {
        val floating = B0 ?: return
        val title = A0 ?: return
        val activity = J0 ?: return
        WindowSize.e(view, floating, N0, title, activity, this)
        F0 = Windows.d(N0, "UIExplorer")
        val raw = arguments?.getString("path")
        if (raw != null && raw.startsWith(GUEST_PREFIX)) {
            installGuest(view, raw)
            return
        }
        D0 = v0?.resources?.getStringArray(R.array.explorer_home_dirs)
        val args = this.arguments
        if (args != null) {
            val string = args.getString("path")
            C0 = string
            if (string != null && (string.contains("txt/**") || string.contains("img/**"))) {
                f1 = true
                N0.a(2)
            }
        }
        AppExecutors.a().execute(ExplorerRunnable(this, 100, view = view))
        val home = v0?.getString(R.string.explorer_navbar_address_home)
        c1 = home
        a1 = home
        b1 = home
        if (N0.c != 0) {
            WindowSize.d(view, floating, N0)
            WindowSize.f(floating, title, 1)
        }
        floating.setOnFocusListener(ExplorerFocusResizeListener(this, view))
    }

    override fun onDestroy() {
        super.onDestroy()
    }

    override fun onDetach() {
        A()
        super.onDetach()
    }

    fun A() {
        U0.clear()
        V0.clear()
        H0 = null
        O0?.setOnEmptyPressListener(null)
        O0?.setOnEmptyLongPressListener(null)
        E0?.let {
            it.E = null
            it.F = null
        }
        if (f1) {
            val group = J0?.i0()
            val overlay = group?.findViewWithTag<View>("overlay_picker")
            if (overlay != null) group.removeView(overlay)
        }
        Clipboards.f4922a.clear()
    }

    // --- Public/state methods ---

    fun A0(i2: Int) {
        E0?.K(W0, i2, null)
        O0?.let {
            it.u1.clear()
            it.t1.clear()
            it.p1 = false
            it.o1 = false
        }
        x0?.setText(R.string.explorer_str_inaccessible)
        x0?.visibility = View.VISIBLE
        o1 = false
    }

    fun B0(file: File) {
        G0 = file
        U0.push(file)
        Q0?.isEnabled = true
        R0?.isEnabled = false
        if (H0 != null) {
            S0?.isEnabled = file.name != H0?.name
        }
        val string = file.toString()
        a1 = string
        Y0?.post(ExplorerRunnable(this, 12, pathString = string))
    }

    fun C0() {
        O0?.visibility = View.INVISIBLE
        P0?.visibility = View.VISIBLE
        if (x0?.visibility == View.VISIBLE) x0?.visibility = View.GONE
        Q0?.isEnabled = false
        S0?.isEnabled = false
        selectNav(7)
        val str = c1
        a1 = str
        b1 = str
        Y0?.setText(str)
        if (X0.isEmpty()) {
            AppExecutors.a().execute(ExplorerRunnable(this, 3))
            return
        }
        l1?.a(-1, m1)
    }

    fun D0() {
        O0?.visibility = View.VISIBLE
        P0?.visibility = View.INVISIBLE
    }

    override fun b(): Boolean {
        if (U0.isEmpty()) {
            J0?.A(tag ?: "")
            return true
        }
        t0()
        return true
    }

    override fun f0(): Boolean = e1

    override fun h0(i2: Int, keyEvent: KeyEvent) {
        val zIsCtrlPressed = keyEvent.isCtrlPressed
        val zIsShiftPressed = keyEvent.isShiftPressed
        O0?.setShiftPressed(zIsShiftPressed)
        val fileAdapter = E0 ?: return
        if (!zIsCtrlPressed) return
        val obj = FileAdapter.L
        val hashSet = fileAdapter.I
        when (i2) {
            29 -> { // KEYCODE_A
                hashSet.clear()
                for (item in fileAdapter.H) hashSet.add(item.file)
                fileAdapter.notifyItemRangeChanged(0, fileAdapter.itemCount, obj)
            }
            50 -> { // KEYCODE_V
                val file = G0 ?: return
                Paste.a(v0 ?: return, file.absolutePath, fileAdapter)
            }
            52 -> { // KEYCODE_X
                if (hashSet.isEmpty()) return
                fileAdapter.G = true
                fileAdapter.J.clear()
                fileAdapter.J.addAll(hashSet)
                fileAdapter.notifyItemRangeChanged(0, fileAdapter.itemCount, obj)
                ContextMenuFE.b(hashSet)
            }
            31 -> { // KEYCODE_C
                if (hashSet.isEmpty()) return
                ContextMenuFE.a(hashSet)
            }
            32 -> { // KEYCODE_D
                if (hashSet.isEmpty()) return
                hashSet.clear()
                fileAdapter.notifyItemRangeChanged(0, fileAdapter.itemCount, obj)
            }
        }
    }

    override fun j0(z: Boolean) {
        B0?.setFocusState(z)
        e1 = z
        if (z) Windows.f4883f = this
    }

    override fun k0(str: String?) {
        if (str == null) return
        if (str.startsWith(GUEST_PREFIX)) {
            val view = c0 ?: return
            installGuest(view, str)
            view.bringToFront()
            B0?.setFocusState(true)
            return
        }
        val file = G0
        if (file == null || file.absolutePath != str) {
            y0(str)
        }
        c0?.bringToFront()
        B0?.setFocusState(true)
    }

    override fun o0() {
        B0?.invalidate()
    }

    fun p0() {
        // The shell X button must really close every Explorer/Files window,
        // not just hide it and leave a dead taskbar entry and stale focus behind.
        J0?.closeWindow(this)
        if (Windows.f4883f == this) Windows.f4883f = null
    }

    fun q0() {
        A0?.let {
            it.w.visibility = View.GONE
            it.x.visibility = View.GONE
        }
        y0?.let { stub ->
            stub.setOnInflateListener(ExplorerInflateListener(this, 0))
            stub.inflate()
        }
    }

    fun s0(file: File) {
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

    fun t0() {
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
    fun openEditor(file: File) {
        val runtime = (v0?.applicationContext as? App)?.runtime ?: return
        runtime.edit(runtime.proot.guestPath(file) ?: file.absolutePath)
    }

    fun u0(fileMeta: FileMeta) {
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

    fun v0(str: String) {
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

    fun w0(str: String?) {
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

    fun x0(i2: Int) {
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

    fun y0(str: String) {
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

    fun z0(file: File) {
        x0?.text = null
        x0?.visibility = View.VISIBLE
        val i2 = if (Files.f4677a == file.absolutePath) Files.f4678d else 0
        g1 = file
        o1 = false
        val runnable = ExplorerRunnable(this, 0)
        i1 = runnable
        j1.postDelayed(runnable, 800L)
        AppExecutors.b().execute(ExplorerLoadRunnable(this, file, i2))
    }
}
