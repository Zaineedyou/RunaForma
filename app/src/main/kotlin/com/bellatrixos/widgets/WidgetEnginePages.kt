package com.bellatrixos.widgets

import com.bellatrixos.widgets.lang.sha256Hex
import android.content.ComponentCallbacks
import android.content.Context
import android.content.res.Configuration
import android.os.FileObserver
import android.util.Log
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.bellatrixos.system.AppLanguage
import com.bellatrixos.BuildConfig
import com.bellatrixos.R
import com.bellatrixos.storage.LauncherData
import com.bellatrixos.Runtime
import com.bellatrixos.linux.Agent
import com.bellatrixos.linux.Proot
import com.bellatrixos.linux.Distro
import com.bellatrixos.linux.runJob
import com.bellatrixos.ui.Palette
import com.bellatrixos.theme.Style
import com.bellatrixos.theme.StyleStore
import com.bellatrixos.ui.nativeui.NativeScript
import com.bellatrixos.ui.nativeui.NativeUiSpec
import com.bellatrixos.ui.LauncherStyle
import com.bellatrixos.upgrade.Managed
import com.bellatrixos.upgrade.Policy
import com.bellatrixos.upgrade.writeAtomically
import com.bellatrixos.widgets.lang.CompileError
import com.bellatrixos.widgets.lang.Compiler
import com.bellatrixos.widgets.lang.Json
import com.bellatrixos.widgets.lang.OwlKind
import com.bellatrixos.widgets.lang.Program
import com.bellatrixos.widgets.lang.Source
import com.bellatrixos.widgets.lang.phoneLanguage
import com.bellatrixos.widgets.runtime.WidgetInstance
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/**
 * Home's items by page as [screen] has them, shown or not. For layout.toml, which holds every screen; home
 * draws from [itemsOn]. Widgets keep the spec object they were built with, so removal and recomposition
 * still compare by identity.
 */
fun WidgetEngine.itemsByPageOn(screen: Screen): Map<Int, List<HomeItem>> {
    if (screen == layout.screen) return itemsByPage
    val widgets = specs.filter(::onHome).map(::WidgetItem)
    return (widgets + shortcuts.onGrid(screen)).groupBy { it.page }
}

/** Widgets, pinned apps and folders on [page]. Wrappers compare by spec, so unchanged pages skip recomposition. */
fun WidgetEngine.itemsOn(page: Int): List<HomeItem> = itemsByPage[page].orEmpty()

/** Puts the widget or face in [fileName] on [page], loaded already or not. */
fun WidgetEngine.placeOnPage(
    fileName: String,
    page: Int,
) {
    val target = page.coerceAtLeast(1)
    setPage(fileName, target)
    val i = specs.indexOfFirst { it.file.name == fileName }
    if (i >= 0 && specs[i].page != target) specs[i] = specs[i].onPage(target)
}

/** Puts [item] on [page] of [screen] (the one shown unless said). */
fun WidgetEngine.moveToPage(
    item: HomeItem,
    page: Int,
    screen: Screen = layout.screen,
) {
    val target = page.coerceAtLeast(1)
    when (item) {
        is WidgetItem -> if (screen == layout.screen) placeOnPage(item.key, target) else layout.setPage(item.key, target, screen)
        is Shortcut, is Folder -> shortcuts.move(item.key, target, screen)
    }
}

/** Removing a page moves its items to the one before it, if any. */
fun WidgetEngine.removePage(page: Int) {
    if (pages.size <= 1 || page !in pages) return
    val target = pages.filter { it < page }.maxOrNull() ?: pages.first { it != page }
    for (item in itemsOn(page)) moveToPage(item, target)
    if (activePage == page) activePage = target
}

/** Pages stay in numeric order; the file's `[[page]]` order is what lays them out. */
fun WidgetEngine.arrangePages(order: List<Int>) = Unit

/** A new face starts on the page after the last one in use. */
fun WidgetEngine.newFacePage() = (pages.maxOrNull() ?: 0) + 1

/** Keeps [item] on its page, placing it at the least crowded spot there when the page is full. */
fun WidgetEngine.moveToFreePage(item: HomeItem): Int {
    val page = item.page.coerceAtLeast(1)
    moveToPage(item, page)
    return page
}

/**
 * The user put [item] on home: an app they pinned, or a widget given a cell on the phone (a store add, a share, a
 * drag). Its page is saved when it differs from the one its file asks for.
 */
fun WidgetEngine.placedOnPhone(item: HomeItem) = item !is WidgetItem || layout.chosenPage(item.key) != null

/**
 * Home moves to [screen] (a foldable's cover screen or unfolded inner screen, or back): the layout's cells are that
 * screen's from here on, and every widget stays on RunaForma's one page. No file is compiled again. The unfolded
 * screen, the first time it shows once the widgets have loaded, rescales the main page's cells onto its wider grid
 * (see [seedUnfolded]).
 */
fun WidgetEngine.show(screen: Screen) {
    val seeding = screen == Screen.UNFOLDED && loaded && !layout.has(screen)
    if (seeding) seedUnfoldedScreen()
    if (layout.screen == screen) {
        if (seeding) repage()
        return
    }
    layout.show(screen)
    repage()
}

internal fun WidgetEngine.seedUnfoldedScreen() {
    val main = itemsByPageOn(Screen.MAIN).values.flatten()
    val minWidth = main.associate { it.key to it.minSize.first }
    val seed =
        seedUnfolded(
            main.map { Triple(it.key, it.page, layout.cell(it.key, Screen.MAIN)) },
            layout.columnsOf(Screen.MAIN),
            layout.columnsOf(Screen.UNFOLDED),
        ) { minWidth[it] ?: 1 }
    layout.seed(Screen.UNFOLDED, seed)
}

/** Every widget onto the page the layout has for it on the screen shown, else its file's. */
internal fun WidgetEngine.repage() {
    for (i in specs.indices) {
        val spec = specs[i]
        val page = layout.pageOn(spec.file.name, spec.page)
        if (spec.page != page) specs[i] = spec.onPage(page)
    }
}

/** Saves the page a file or a drag chose for [fileName]. */
fun WidgetEngine.setPage(
    fileName: String,
    page: Int,
) = layout.setPage(fileName, page)
