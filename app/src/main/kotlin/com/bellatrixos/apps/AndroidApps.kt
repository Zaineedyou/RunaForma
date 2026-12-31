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

data class AndroidApp(
    val label: String,
    val component: ComponentName,
    /** The profile it's installed in: the launcher's own, or one beside it like a work profile, where the same app can be installed again. */
    val user: UserHandle,
    /** [user]'s serial number, unlike its id never reused; null for the launcher's own profile. */
    val profile: Long? = null,
    /** Preinstalled and never updated-in-place away from that: can't be uninstalled, only disabled. */
    val system: Boolean = false,
    /** [user] is a clone profile, holding a second copy of an app the owner has too, rather than a work profile. */
    val clone: Boolean = false,
) {
    /** Stable across restarts and unique across profiles; icons, usage and pinned apps go by it. */
    val key get() = androidAppKey(component, profile)

    /** What screen readers say: "Work WhatsApp" or "Clone WhatsApp" beside "WhatsApp". */
    val spoken get() = spokenLabel(label, profile, clone)

    /** In a work profile: neither the launcher's own nor a clone. */
    val work get() = profile != null && !clone
}

/** [label] as screen readers say it, worded as Android's own badged labels; [profile] and [clone] as in [AndroidApp]. */
fun spokenLabel(
    label: String,
    profile: Long?,
    clone: Boolean = false,
) = when {
    profile == null -> label
    clone -> "Clone $label"
    else -> "Work $label"
}

/** The activity alone in the launcher's own profile, as keys were before other profiles were listed; `@serial` in any other. */
fun androidAppKey(
    component: ComponentName,
    profile: Long?,
) = component.flattenToShortString() + (profile?.let { "@$it" } ?: "")

/** One of the shortcuts an app made: the app's package, and the shortcut's id there. */
data class ShortcutRef(
    val packageName: String,
    val id: String,
)

/**
 * A shortcut an app put on the home screen once the user agreed (ShortcutManager.requestPinShortcut): a website
 * installed from a browser, a chat, a contact. Listed and opened like an app until it's removed, or its app is.
 */
data class AndroidShortcut(
    val label: String,
    val ref: ShortcutRef,
    /** As in [AndroidApp.user]: the profile of the app that made it. */
    val user: UserHandle,
    /** As in [AndroidApp.profile]. */
    val profile: Long? = null,
    /** As in [AndroidApp.clone]. */
    val clone: Boolean = false,
) {
    /** As [AndroidApp.key]: icons, usage and pinned tiles go by it. */
    val key get() = androidShortcutKey(ref, profile)

    val spoken get() = spokenLabel(label, profile, clone)

    /** As in [AndroidApp.work]: on the drawer's work tab. */
    val work get() = profile != null && !clone
}

/**
 * The package first, as in an app's key, so an update of the app reloads these icons along with its own. The profile
 * comes before the id, which may hold any character, so no two shortcuts share a key.
 */
fun androidShortcutKey(
    ref: ShortcutRef,
    profile: Long?,
) = "${ref.packageName}/#${profile ?: ""}#${ref.id}"

/**
 * App labels by package, looked up once each: the lookup is a binder call. A package that isn't installed (any more)
 * is called by its name. Not thread-safe; each owner reads it from one thread at a time.
 */
class AppLabels(
    private val context: Context,
) {
    private val labels = HashMap<String, String>()

    operator fun get(pkg: String): String =
        labels.getOrPut(pkg) {
            runCatching {
                val pm = context.packageManager
                pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
            }.getOrDefault(pkg)
        }
}

/** What a shortcut is called on home and in the drawer. */
fun shortcutLabel(info: ShortcutInfo) = (info.shortLabel ?: info.longLabel)?.toString()?.takeIf { it.isNotBlank() } ?: info.id

/**
 * A shortcut an app offers in its long-press menu (Maps' "Navigate home", a chat): opened from there, or pinned
 * to become an [AndroidShortcut]. Only kept while the menu shows.
 */
class OfferedShortcut(
    val label: String,
    val ref: ShortcutRef,
    /** As in [AndroidApp.user]. */
    val user: UserHandle,
    /** Its icon and silhouette, badged as its app's; null if it has none. */
    val icon: ImageBitmap?,
    val mask: ImageBitmap?,
)

/**
 * Which of an app's shortcuts its long-press menu shows, as Launcher3 picks them: those from its manifest before
 * those it adds as it runs (recent chats), each by the rank the app gave it, at most [MAX_OFFERED].
 */
fun <T> offeredOrder(
    shortcuts: List<T>,
    dynamic: (T) -> Boolean,
    rank: (T) -> Int,
): List<T> = shortcuts.sortedWith(compareBy(dynamic, rank)).take(MAX_OFFERED)

/** How many shortcuts an app's long-press menu shows at most, as on stock launchers. */
const val MAX_OFFERED = 4

/** An app's pinned shortcut ids once [id] is pinned too: Android sets them all at once, and drops any left out. */
fun pinnedIds(
    pinned: List<String>,
    id: String,
) = (pinned + id).distinct()
