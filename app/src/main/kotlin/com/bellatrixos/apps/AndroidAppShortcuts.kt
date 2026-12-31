package com.bellatrixos.apps

import android.content.pm.LauncherApps
import android.content.pm.LauncherApps.ShortcutQuery
import android.content.pm.ShortcutInfo
import android.os.Process
import android.os.UserHandle
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import com.bellatrixos.apps.AndroidAppCatalog.Companion.TAG
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext


/**
 * Pins the shortcut an app asked to put on the home screen, once the user agreed, and returns it; null when it
 * can't be pinned anymore (the request was answered already, or this isn't the default home app now).
 */
fun AndroidAppCatalog.accept(request: LauncherApps.PinItemRequest): AndroidShortcut? {
    val info = request.shortcutInfo ?: return null
    // Throws if it was accepted already.
    val pinned = runCatching { request.isValid && request.accept() }.onFailure { Log.w(TAG, "cannot pin ${info.id} of ${info.`package`}", it) }.getOrDefault(false)
    if (!pinned) return null
    reload()
    val user = info.userHandle
    val profile = serialOf(user)
    return AndroidShortcut(shortcutLabel(info), ShortcutRef(info.`package`, info.id), user, profile, cloned(profile))
}

/**
 * The shortcuts [app] offers in its long-press menu, with their icons; none while this isn't the default home app,
 * or [app]'s profile is paused or locked. Blocks: call off the main thread.
 */
fun AndroidAppCatalog.offered(app: AndroidApp): List<OfferedShortcut> {
    if (!listsShortcuts || paused(app.profile)) return emptyList()
    val query =
        ShortcutQuery()
            .setPackage(app.component.packageName)
            .setActivity(app.component)
            .setQueryFlags(ShortcutQuery.FLAG_MATCH_MANIFEST or ShortcutQuery.FLAG_MATCH_DYNAMIC)
    val infos =
        runCatching { launcherApps.getShortcuts(query, app.user) }
            .onFailure { Log.w(TAG, "cannot list the shortcuts of ${app.component}", it) }
            .getOrNull()
            .orEmpty()
            .filter { it.isEnabled }
    val density = context.resources.displayMetrics.densityDpi
    return offeredOrder(infos, { it.isDynamic }, { it.rank }).map { info ->
        val icon =
            runCatching { launcherApps.getShortcutIconDrawable(info, density)?.let { render(it, app.profile, app.clone) } }
                .onFailure { Log.w(TAG, "cannot load the icon of ${info.id}", it) }
                .getOrNull()
        OfferedShortcut(shortcutLabel(info), ShortcutRef(info.`package`, info.id), app.user, icon?.first, icon?.second)
    }
}

/** Opens a shortcut from an app's long-press menu, as [open] does a pinned one. */
fun AndroidAppCatalog.open(shortcut: OfferedShortcut) = open(shortcut.ref, shortcut.user)

/**
 * Pins a shortcut from an app's long-press menu, so it's listed and opens like one the app asked to pin, then
 * hands it to [onPinned]; not if it can't be pinned (this isn't the default home app anymore).
 */
fun AndroidAppCatalog.pin(
    shortcut: OfferedShortcut,
    onPinned: (AndroidShortcut) -> Unit,
) {
    scope.launch {
        val pinned =
            withContext(Dispatchers.IO) {
                runCatching {
                    // Pinning sets all of an app's shortcuts at once: keep the ones pinned already.
                    val query = ShortcutQuery().setPackage(shortcut.ref.packageName).setQueryFlags(ShortcutQuery.FLAG_MATCH_PINNED)
                    val ids = launcherApps.getShortcuts(query, shortcut.user).orEmpty().map { it.id }
                    launcherApps.pinShortcuts(shortcut.ref.packageName, pinnedIds(ids, shortcut.ref.id), shortcut.user)
                }.onFailure { Log.w(TAG, "cannot pin shortcut ${shortcut.ref}", it) }
            }
        if (pinned.isFailure) return@launch
        // The shortcut callback lists it in the drawer and draws its icon.
        val profile = serialOf(shortcut.user)
        onPinned(AndroidShortcut(shortcut.label, shortcut.ref, shortcut.user, profile, cloned(profile)))
    }
}

/** Unpins [shortcut]: it leaves the drawer, and is gone unless its app keeps it for itself. */
fun AndroidAppCatalog.remove(shortcut: AndroidShortcut) {
    scope.launch {
        withContext(Dispatchers.IO) {
            runCatching {
                // Pinning sets all of an app's shortcuts at once: keep its others, also turned-off ones the drawer leaves out.
                val query = ShortcutQuery().setPackage(shortcut.ref.packageName).setQueryFlags(ShortcutQuery.FLAG_MATCH_PINNED)
                val others = launcherApps.getShortcuts(query, shortcut.user).orEmpty().map { it.id }.filter { it != shortcut.ref.id }
                launcherApps.pinShortcuts(shortcut.ref.packageName, others, shortcut.user)
            }.onFailure { Log.w(TAG, "cannot remove shortcut ${shortcut.ref}", it) }
        }
        reload()
    }
}

/** The icon of a shortcut an app asks to pin, as the drawer will show it; it isn't listed before it's pinned. Blocks: call off the main thread. */
fun AndroidAppCatalog.iconOf(info: ShortcutInfo): ImageBitmap? =
    runCatching {
        val profile = serialOf(info.userHandle)
        launcherApps.getShortcutIconDrawable(info, context.resources.displayMetrics.densityDpi)?.let { render(it, profile, cloned(profile)).first }
    }.onFailure { Log.w(TAG, "cannot load the icon of ${info.id}", it) }
        .getOrNull()

/** Lists shortcuts once this became the default home app, and drops them once it isn't anymore; checked as home shows. */
fun AndroidAppCatalog.checkShortcutAccess() {
    scope.launch {
        if (withContext(Dispatchers.IO) { canListShortcuts() } != listsShortcuts) reload()
    }
}

internal fun AndroidAppCatalog.canListShortcuts() = runCatching { launcherApps.hasShortcutHostPermission() }.getOrDefault(false)
