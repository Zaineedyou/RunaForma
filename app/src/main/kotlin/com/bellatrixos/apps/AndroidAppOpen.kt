package com.bellatrixos.apps
import android.app.ActivityOptions
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.LauncherApps.ShortcutQuery
import android.content.pm.ShortcutInfo
import android.net.Uri
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.util.Log
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.PathParser
import com.bellatrixos.ui.iconMask
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.bellatrixos.system.registerNotExported

internal fun AndroidAppCatalog.open(app: AndroidApp) = open(app.component, app.user)

/** Opens a pinned app; [profile] as in [AndroidApp.profile]. */
internal fun AndroidAppCatalog.open(
    component: ComponentName,
    profile: Long?,
) {
    val user = userOf(profile)
    if (user == null) {
        Log.w(AndroidAppCatalog.TAG, "cannot open $component: its profile $profile is gone")
        return
    }
    open(component, user)
}

private fun AndroidAppCatalog.open(
    component: ComponentName,
    user: UserHandle,
) = open(component, user, null)

private fun AndroidAppCatalog.open(
    component: ComponentName,
    user: UserHandle,
    options: Bundle?,
) {
    if (resume(user)) return
    // Uninstalled or disabled since the list was loaded.
    runCatching {
        if (user == Process.myUserHandle()) {
            // As Launcher3 does for its own profile; only an intent can ask for no open-an-app animation.
            context.startActivity(
                Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_LAUNCHER)
                    .setComponent(component)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED or Intent.FLAG_ACTIVITY_NO_ANIMATION),
                options,
            )
        } else {
            launcherApps.startMainActivity(component, user, null, options)
        }
    }.onFailure { Log.w(AndroidAppCatalog.TAG, "cannot open $component in $user", it) }
}

/**
 * Opens an Android app in a system freeform window. Unlike owl and guest Linux apps, a third-party APK's
 * Activity cannot be hosted inside RunaForma's window layer, so Android draws the frame here; the system can
 * ignore the request when freeform windows are turned off for this user.
 */
internal fun AndroidAppCatalog.openInWindow(app: AndroidApp) = openInWindow(app.component, app.profile)

/** Opens a pinned Android app in a system freeform window; [profile] as in [AndroidApp.profile]. */
internal fun AndroidAppCatalog.openInWindow(
    component: ComponentName,
    profile: Long?,
) {
    val user = userOf(profile)
    if (user == null) {
        Log.w(AndroidAppCatalog.TAG, "cannot open $component in window: its profile $profile is gone")
        return
    }
    open(component, user, freeformOptions())
}

/** Opens an Android-made shortcut in a system freeform window. */
internal fun AndroidAppCatalog.openInWindow(shortcut: AndroidShortcut) = openInWindow(shortcut.ref, shortcut.profile)

/** Opens a pinned shortcut in a system freeform window; [profile] as in [AndroidShortcut.profile]. */
internal fun AndroidAppCatalog.openInWindow(
    ref: ShortcutRef,
    profile: Long?,
) {
    val user = userOf(profile)
    if (user == null) {
        Log.w(AndroidAppCatalog.TAG, "cannot open shortcut $ref in window: its profile $profile is gone")
        return
    }
    open(ref, user, freeformOptions())
}

internal fun AndroidAppCatalog.open(
    ref: ShortcutRef,
    user: UserHandle,
) = open(ref, user, null)

internal fun AndroidAppCatalog.open(
    ref: ShortcutRef,
    user: UserHandle,
    options: Bundle?,
) {
    if (resume(user)) return
    // Removed or turned off by its app since the list was loaded, or this isn't the default home app anymore.
    runCatching { launcherApps.startShortcut(ref.packageName, ref.id, null, options, user) }
        .onFailure { Log.w(AndroidAppCatalog.TAG, "cannot open shortcut $ref in $user", it) }
}

/** A centred, reusable freeform bounds; `setWindowMode` is @hide, so set it by reflection when it exists. */
private fun AndroidAppCatalog.freeformOptions(): Bundle? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
    val metrics = context.resources.displayMetrics
    val width = (metrics.widthPixels * 0.82f).toInt().coerceAtLeast(320)
    val height = (metrics.heightPixels * 0.72f).toInt().coerceAtLeast(320)
    val left = ((metrics.widthPixels - width) / 2).coerceAtLeast(0)
    val top = ((metrics.heightPixels - height) / 2).coerceAtLeast(0)
    val opts = ActivityOptions.makeBasic()
    opts.setLaunchBounds(Rect(left, top, left + width, top + height))
    // WindowConfiguration.WINDOWING_MODE_FREEFORM == 5; hidden from the SDK, and some builds ignore it.
    runCatching {
        opts.javaClass.getMethod("setWindowMode", Int::class.javaPrimitiveType).invoke(opts, 5)
    }.onFailure { Log.w(AndroidAppCatalog.TAG, "freeform window mode unavailable", it) }
    return opts.toBundle()
}

/** Opens [shortcut] through the app that made it; in a paused work profile, as [open] does for apps. */
internal fun AndroidAppCatalog.open(shortcut: AndroidShortcut) = open(shortcut.ref, shortcut.user)

/** Opens a pinned shortcut; [profile] as in [AndroidShortcut.profile]. */
internal fun AndroidAppCatalog.open(
    ref: ShortcutRef,
    profile: Long?,
) {
    val user = userOf(profile)
    if (user == null) {
        Log.w(AndroidAppCatalog.TAG, "cannot open shortcut $ref: its profile $profile is gone")
        return
    }
    open(ref, user)
}

/** The profile [profile] is the serial number of, as in [AndroidApp.profile]; null once it's gone. */
private fun AndroidAppCatalog.userOf(profile: Long?): UserHandle? = if (profile == null) Process.myUserHandle() else userManager.getUserForSerialNumber(profile)

/** True if [user] is a paused work profile: asks to turn work apps back on instead (the system may ask for the work PIN first). */
private fun AndroidAppCatalog.resume(user: UserHandle): Boolean {
    if (!userManager.isQuietModeEnabled(user)) return false
    runCatching { userManager.requestQuietModeEnabled(false, user) }.onFailure { Log.w(AndroidAppCatalog.TAG, "cannot resume profile $user", it) }
    return true
}
