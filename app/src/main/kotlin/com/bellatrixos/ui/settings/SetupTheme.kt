package com.bellatrixos.ui.settings
import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.stringResource
import com.bellatrixos.R
import com.bellatrixos.linux.AGENTS
import com.bellatrixos.linux.Agent
import com.bellatrixos.linux.Distro
import androidx.compose.runtime.rememberCoroutineScope
import com.bellatrixos.Runtime
import com.bellatrixos.installLinux
import com.bellatrixos.linux.LinuxState
import com.bellatrixos.linux.Stage
import com.bellatrixos.system.hasPermission
import com.bellatrixos.theme.BundledTheme
import com.bellatrixos.theme.ThemeStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.bellatrixos.ui.BracketAction
import com.bellatrixos.ui.Glyph
import com.bellatrixos.ui.Mono
import com.bellatrixos.ui.Palette
import com.bellatrixos.ui.Symbol
import com.bellatrixos.ui.TextSize
import com.bellatrixos.ui.bleed
import com.bellatrixos.ui.focusFromKey
import com.bellatrixos.ui.frame
import com.bellatrixos.ui.hexColor
import com.bellatrixos.ui.holdsKeys
import com.bellatrixos.ui.passesKeys
import com.bellatrixos.ui.takesPassedKeys

/**
 * RunaForma's themes as swatches in a horizontal row; tapping one recolors everything right away.
 * [gutter] is the parent's side padding, which the row scrolls under. By default a pick only
 * recolors, for setup where the full themes aren't downloaded yet. With [onBrowse], the row
 * ends in a tile that opens the community themes.
 */
@Composable
internal fun ThemeStrip(
    themes: ThemeStore,
    gutter: Dp = Gutter,
    onPick: (BundledTheme) -> Unit = themes::pick,
    onBrowse: (() -> Unit)? = null,
    pickOnFocus: Boolean = false,
    /** Gives keys the picked theme's swatch. */
    pickedFocus: FocusRequester? = null,
) {
    RescanThemes(themes)
    val list = themes.choices
    if (list.isEmpty()) return
    Column {
        Row {
            Label(stringResource(R.string.linux_theme_label))
            Spacer(Modifier.weight(1f))
            BasicText(
                list.firstOrNull { it.name == themes.picked }?.title?.lowercase().orEmpty(),
                style = Mono.copy(color = Subtle, fontSize = TextSize.Small),
            )
        }
        Spacer(Modifier.height(12.dp))
        val start = list.indexOfFirst { it.name == themes.picked }.coerceAtLeast(0)
        LazyRow(
            // Scrolls under the gutters to the screen edges, starting aligned with the text above.
            Modifier.bleed(gutter),
            state = rememberLazyListState(initialFirstVisibleItemIndex = start),
            contentPadding = PaddingValues(horizontal = gutter),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(list, key = { it.name }) { theme ->
                val selected = theme.name == themes.picked
                ThemeSwatch(theme, selected, pickOnFocus, pickedFocus) { onPick(theme) }
            }
            if (onBrowse != null) item(key = "browse") { BrowseSwatch(onBrowse) }
        }
    }
}

/** A theme drawn in its own colors: its background, name and a row of its accents. */
@Composable
private fun ThemeSwatch(
    theme: BundledTheme,
    selected: Boolean,
    pickOnFocus: Boolean,
    /** The picked theme's swatch, which keys start on. */
    picked: FocusRequester?,
    onClick: () -> Unit,
) {
    val view = LocalView.current
    fun color(key: String) = hexColor(theme.colors[key]) ?: Color.Gray
    val border by animateColorAsState(if (selected) Palette.accent else Palette.border, label = "swatch")
    Column(
        Modifier
            .width(112.dp)
            .frame(if (selected) 2.dp else 1.dp, border, color("background"), radius = 12.dp)
            .then(if (selected && picked != null) Modifier.focusRequester(picked) else Modifier)
            .onFocusChanged {
                if (!pickOnFocus || !it.isFocused || selected) return@onFocusChanged
                // Only as keys move it: as setup first shows, Android gives the strip's first swatch focus by itself,
                // which goes on to the picked one for keys to start on.
                if (focusFromKey()) onClick() else view.post { picked?.requestFocus() }
            }
            .clickable(onClick = onClick)
            .padding(10.dp),
    ) {
        BasicText(theme.title.lowercase(), style = Mono.copy(color = color("foreground"), fontSize = TextSize.Small), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            for (key in listOf("accent", "red", "yellow", "green", "magenta")) {
                Box(Modifier.size(width = 14.dp, height = 6.dp).background(color(key)))
            }
        }
    }
}

/** The strip's last tile, shaped like a [ThemeSwatch]: opens the community themes. */
@Composable
private fun BrowseSwatch(onClick: () -> Unit) {
    Column(
        Modifier
            .width(112.dp)
            .frame(1.dp, Palette.border, Palette.control, radius = 12.dp)
            .clickable(onClick = onClick)
            .padding(10.dp),
    ) {
        BasicText(stringResource(R.string.linux_more_themes), style = Mono.copy(color = Palette.accent, fontSize = TextSize.Small), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            repeat(5) { Box(Modifier.size(width = 14.dp, height = 6.dp).background(Palette.border)) }
        }
    }
}
