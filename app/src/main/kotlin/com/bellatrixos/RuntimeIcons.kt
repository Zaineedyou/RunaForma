package com.bellatrixos

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import com.bellatrixos.ui.Palette
import com.bellatrixos.widgets.runtime.NotificationDots
import com.bellatrixos.widgets.Shortcut
import com.bellatrixos.widgets.WidgetSpec
import com.bellatrixos.widgets.app
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A pinned app's icon as the drawer shows it, or its silhouette; null until loaded, or if it has none. */
fun Runtime.shortcutIcon(
    shortcut: Shortcut,
    mono: Boolean,
): ImageBitmap? {
    androidKeyOf(shortcut)?.let { return if (mono) androidApps.masks[it] else androidApps.icons[it] }
    shortcut.owl?.let { file -> return widgets.specs.app(file)?.let { owlIcon(it, mono) } }
    val id = shortcut.linux?.id ?: return null
    return if (mono) linuxApps.masks[id] else linuxApps.icons[id]
}

/**
 * An owl app's icon, or its silhouette; null if it has none. An SVG is drawn with `currentColor` in the theme's
 * accent, an asset's image (a PNG) as it is.
 */
fun Runtime.owlIcon(
    spec: WidgetSpec,
    mono: Boolean,
): ImageBitmap? {
    val program = spec.program ?: return null
    val key = program.iconKey ?: return null
    val accent = Palette.accent.toArgb()
    val drawn =
        owlIcons[key to accent] ?: run {
            // Drawn off the main thread, as Android's icons are: an SVG is slow to draw, and a theme change drew all of them in one frame.
            if (owlIconsAsked.add(key to accent)) {
                scope.launch {
                    val icon = withContext(Dispatchers.Default) { drawOwlIcon(program, accent) } ?: return@launch
                    owlIcons[key to accent] = icon
                    owlIcons.keys.removeAll { it.first == key && it.second != accent }
                    owlIconsAsked.removeAll { it.first == key && it.second != accent }
                }
            }
            // Until then, the one drawn in the accent before.
            owlIcons.entries.firstOrNull { it.key.first == key }?.value
        }
    return if (mono) drawn?.second else drawn?.first
}

/** Draws [specs]' icons in the accent now, all at once off the main thread: at start, so home and the recent apps have them from the first frame. */
suspend fun Runtime.drawOwlIcons(specs: List<WidgetSpec>) {
    val accent = Palette.accent.toArgb()
    val programs = specs.mapNotNull { it.program }.filter { p -> p.iconKey.let { it != null && owlIconsAsked.add(it to accent) } }
    val drawn = withContext(Dispatchers.Default) { programs.map { p -> async { p.iconKey!! to drawOwlIcon(p, accent) } }.awaitAll() }
    for ((key, icon) in drawn) if (icon != null) owlIcons[key to accent] = icon
}

/**
 * A pinned app's name as the drawer shows it, so it follows the phone's language and the app's updates; the name
 * it was pinned with while its app is gone or not listed yet, and for Linux apps. An owl app's follows its file's name.
 */
fun Runtime.shortcutLabel(shortcut: Shortcut) =
    androidKeyOf(shortcut)?.let { androidApps.labels[it] }
        ?: shortcut.owl?.let { widgets.specs.app(it)?.name }
        ?: shortcut.label

/** Whether a pinned Android app or shortcut has a notification dot. */
fun Runtime.hasDot(shortcut: Shortcut) =
    shortcut.component?.let { NotificationDots.has(it.packageName, shortcut.profile) }
        ?: shortcut.androidShortcut?.let { NotificationDots.has(it.packageName, shortcut.profile, it.id) }
        ?: false
