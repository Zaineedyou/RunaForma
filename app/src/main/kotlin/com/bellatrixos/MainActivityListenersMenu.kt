package com.bellatrixos

import android.content.Context
import android.content.DialogInterface
import android.content.pm.PackageManager
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import android.widget.TextClock
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.ActivityResultCallback
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.core.graphics.Insets
import androidx.core.view.OnApplyWindowInsetsListener
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.RecyclerView
import com.bellatrixos.app_installer.Installer
import com.bellatrixos.context_menu.UIContextMenu
import com.bellatrixos.context_menu.UIMenuItem
import com.bellatrixos.desktop.DesktopAdapter
import com.bellatrixos.desktop.DesktopDB
import com.bellatrixos.desktop.DesktopItem
import com.bellatrixos.interfaces.MainActivityIn
import com.bellatrixos.searchapp.OnSettingsItemClickListener
import com.bellatrixos.startmenu.StartMenuAdapter
import com.bellatrixos.startmenu.StartMenuItem
import com.bellatrixos.startmenu.listeners.StartMenuTextWatcher
import com.bellatrixos.startmenu.StartMenuViews
import com.bellatrixos.startmenu.interfaces.OnStartMenuItemClickListener
import com.bellatrixos.taskbar.TaskBarAdapter
import com.bellatrixos.taskbar.center_action.ActionCenter
import com.bellatrixos.taskbar.center_more_icons.DialogMoreIcons
import com.bellatrixos.taskbar.utils.ObservableList
import com.bellatrixos.taskbar.TaskBarItem
import com.bellatrixos.variables.Global
import com.bellatrixos.widgets.FilesRecyclerView
import com.bellatrixos.widgets.TaskbarBtn
import com.bellatrixos.widgets.UIProgressCircular
import com.bellatrixos.windows.InsetManager
import com.bellatrixos.windows.dialogs.UIDialog
import com.bellatrixos.windows.dialogs.UIDialogNative
import com.bellatrixos.windows.dialogs.UIDialogProperties
import com.bellatrixos.windows.drivers.Printer
import com.bellatrixos.windows.drivers.battery.Battery
import com.bellatrixos.windows.drivers.battery.BatteryReceiver
import com.bellatrixos.windows.drivers.battery.BatteryState
import com.bellatrixos.windows.drivers.network.NetworkMonitor
import com.bellatrixos.windows.files.FileExtensions
import com.bellatrixos.windows.files.FileIntent
import com.bellatrixos.windows.files.clipboard.ClipboardItem
import com.bellatrixos.windows.files.clipboard.Clipboards
import com.bellatrixos.windows.icons.IconEngine
import com.bellatrixos.windows.installed_apps.AppsDatabase
import com.bellatrixos.windows.installed_apps.InstalledAppsDB
import com.bellatrixos.windows.installed_apps.IntentSites
import com.google.android.material.bottomsheet.BottomSheetBehavior
import java.io.File

/** Desktop context-menu helpers for [MainActivityListeners]. */
internal fun MainActivityListeners.isImageFile(str: String?): Boolean {
    if (str == null) return false
    val length = str.length
    val start = FileExtensions.b(str, length)
    if (start == -1) return false
    return FileExtensions.a(start, length, str, "jpg") ||
        FileExtensions.a(start, length, str, "jpeg") ||
        FileExtensions.a(start, length, str, "png") ||
        FileExtensions.a(start, length, str, "gif") ||
        FileExtensions.a(start, length, str, "webp")
}

internal fun MainActivityListeners.isPrintableFile(str: String?): Boolean {
    if (str == null) return false
    val length = str.length
    val start = FileExtensions.b(str, length)
    return FileExtensions.a(start, length, str, "txt") ||
        FileExtensions.a(start, length, str, "jpg") ||
        FileExtensions.a(start, length, str, "jpeg") ||
        FileExtensions.a(start, length, str, "png") ||
        FileExtensions.a(start, length, str, "webp")
}

internal fun MainActivityListeners.selectRenameText(editText: EditText?, name: String?) {
    if (editText == null) return
    val value = name.orEmpty()
    editText.setText(value)
    val selectName = Runnable {
        editText.setSelection(0, FileExtensions.b(value, value.length).coerceAtLeast(0))
    }
    editText.onFocusChangeListener = View.OnFocusChangeListener { _, hasFocus ->
        if (hasFocus) editText.post(selectName)
    }
    editText.setOnLongClickListener(com.bellatrixos.startmenu.StartMenuLongClick(1, selectName))
}


/** Listener menu konteks desktop; blok ini dipakai di dua cabang. */
internal fun MainActivityListeners.desktopMenuListener(
    mainActivityIn: MainActivityIn,
    mainActivity2: Context,
    desktopItem: DesktopItem,
    desktopAdapter: DesktopAdapter,
    taskBarAdapter: TaskBarAdapter,
    iC: Int,
    strA: String,
    strB: String
): UIContextMenu.OnMenuItemClickListener = UIContextMenu.OnMenuItemClickListener { _, i4 ->
    val desktopItem2 = desktopItem
    val strA2 = desktopItem2.a()
    var zA = false
    val z = strA2 != null && strA2.contains("Bellatrix/Desktop")
    if (i4 == 0) {
        mainActivityIn.n0(desktopItem2)
        return@OnMenuItemClickListener
    }
    if (i4 == 1) {
        if (strA2 != null) FileIntent.a(mainActivity2, File(strA2))
        return@OnMenuItemClickListener
    }
    if (i4 == 2) {
        IntentSites.d(mainActivity2, File(strA))
        return@OnMenuItemClickListener
    }
    if (i4 != 3) {
        val str3 = strB
        when (i4) {
            5 -> {
                if (isImageFile(str3)) {
                    Printer.a(mainActivityIn.f() ?: mainActivity2, File(strA))
                    return@OnMenuItemClickListener
                }
                if (str3 != null) {
                    val length = str3.length
                    zA = FileExtensions.a(FileExtensions.b(str3, length), length, str3, "txt")
                }
                if (zA) {
                    Printer.c(mainActivityIn.f() ?: mainActivity2, File(strA))
                }
                return@OnMenuItemClickListener
            }
            7 -> {
                Clipboards.f4922a.clear()
                Clipboards.f4922a.add(ClipboardItem(iC, strA, str3))
                Clipboards.b = true
                return@OnMenuItemClickListener
            }
            26 -> {
                // Rebuild the map: the cached one may be stale, and -1 must never be indexed or saved.
                desktopAdapter.B()
                val index =
                    desktopAdapter.E.indexOfFirst { it === desktopItem2 }
                        .takeIf { it >= 0 }
                        ?: (if (strA2 == null) -1 else desktopAdapter.F[strA2] ?: -1)
                if (index !in desktopAdapter.E.indices) return@OnMenuItemClickListener
                if (z) {
                    val file = File(strA2)
                    val uIDialog = UIDialog(mainActivity2, mainActivity2.getString(R.string.context_menu_rename), null)
                    uIDialog.z = mainActivity2.getString(R.string.dialog_app_editor_btn_update)
                    uIDialog.y = file.name
                    uIDialog.x = mainActivity2.getString(R.string.files_file_name)
                    uIDialog.G = false
                    uIDialog.C = com.bellatrixos.windows.files.operations.DeleteConfirmClick(
                        mainActivity2, file, uIDialog, desktopAdapter, index
                    )
                    uIDialog.setCanceledOnTouchOutside(true)
                    uIDialog.show()
                    selectRenameText(uIDialog.w, file.name)
                    return@OnMenuItemClickListener
                }
                val strB2 = desktopItem2.b()
                val uIDialog2 = UIDialog(mainActivity2, mainActivity2.getString(R.string.context_menu_rename), null)
                uIDialog2.z = mainActivity2.getString(R.string.dialog_app_editor_btn_update)
                uIDialog2.y = strB2
                uIDialog2.x = mainActivity2.getString(R.string.files_file_name)
                uIDialog2.G = false
                uIDialog2.C = DialogInterface.OnClickListener { _, _ ->
                    val string2 = uIDialog2.w?.text?.toString().orEmpty()
                    val desktopItem3 = desktopAdapter.E[index]
                    desktopItem3.e(string2)
                    desktopAdapter.notifyItemChanged(index)
                    DesktopDB.b(index, desktopItem3)
                    uIDialog2.dismiss()
                }
                uIDialog2.setCanceledOnTouchOutside(true)
                uIDialog2.show()
                selectRenameText(uIDialog2.w, strB2)
                return@OnMenuItemClickListener
            }
            1099 -> {
                // Cabang ini dipakai untuk "properties" dari shortcut.
            }
            9 -> {
                val uIDialogNative = UIDialogNative(
                    mainActivity2,
                    mainActivity2.getString(
                        if (z) R.string.context_menu_delete_folder
                        else R.string.context_menu_delete_shortcut_title
                    ),
                    mainActivity2.getString(
                        if (z) R.string.context_menu_delete_folder_permanent_subtitle
                        else R.string.context_menu_delete_shortcut_subtitle
                    ),
                    str3,
                    if (desktopItem2.c() == 3) R.drawable.img_folder_default else FileExtensions.e(str3)
                )
                uIDialogNative.D = com.bellatrixos.app_settings.fragments.SettingsDialogClick(
                    mainActivityIn, 1, desktopItem2
                )
                uIDialogNative.setCanceledOnTouchOutside(false)
                uIDialogNative.show()
                IconEngine.b(mainActivity2).c(
                    strA,
                    object : IconEngine.Callback {
                        override fun i(bitmap: android.graphics.Bitmap?) {}
                    }
                )
                return@OnMenuItemClickListener
            }
            10 -> {
                val uIDialogProperties = UIDialogProperties(mainActivity2, File(strA))
                uIDialogProperties.setCanceledOnTouchOutside(false)
                uIDialogProperties.show()
                return@OnMenuItemClickListener
            }
            else -> {
                when (i4) {
                    15 -> {
                        if (!InstalledAppsDB.b.containsKey(strA)) {
                            IntentSites.a(mainActivity2, strA)
                        } else {
                            mainActivityIn.s(strA)
                        }
                    }
                    16 -> taskBarAdapter.a(strA)
                    17 -> taskBarAdapter.e(strA)
                }
                return@OnMenuItemClickListener
            }
        }
        if (i4 == 1099) {
            mainActivityIn.c0("UISettings", "15")
            return@OnMenuItemClickListener
        }
    } else {
        val iLastIndexOf = strA.lastIndexOf("/")
        if (iLastIndexOf == -1) return@OnMenuItemClickListener
        mainActivityIn.c0("UIExplorer", strA.substring(0, iLastIndexOf))
        return@OnMenuItemClickListener
    }
    mainActivityIn.c0("UISettings", "15")
}
