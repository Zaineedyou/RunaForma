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

internal enum class StageStatus { Done, Running, Failed, Pending }

@Composable
internal fun StageRow(
    label: String,
    status: StageStatus,
    detail: String?,
    progress: Float?,
) {
    Row {
        Box(Modifier.width(28.dp)) {
            when (status) {
                StageStatus.Done -> Symbol(Glyph.Check, Palette.green)
                StageStatus.Running -> Spinner()
                StageStatus.Failed -> Symbol(Glyph.Close, Palette.red)
                StageStatus.Pending -> BasicText("·", style = Mono.copy(color = Palette.border))
            }
        }
        Column(Modifier.weight(1f)) {
            BasicText(
                label,
                style =
                    Mono.copy(
                        fontSize = TextSize.Body,
                        color =
                            when (status) {
                                StageStatus.Pending -> Subtle
                                StageStatus.Done -> Palette.foreground.copy(alpha = 0.7f)
                                else -> Palette.foreground
                            },
                    ),
            )
            if (detail != null && status != StageStatus.Done) {
                BasicText(
                    detail,
                    Modifier.padding(top = 4.dp),
                    style = Mono.copy(color = if (status == StageStatus.Failed) Palette.red else Subtle, fontSize = TextSize.Small),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (progress != null && status == StageStatus.Running) {
                val shown by animateFloatAsState(progress.coerceIn(0f, 1f), label = "progress")
                Box(Modifier.padding(top = 8.dp).fillMaxWidth().height(4.dp).background(Palette.control)) {
                    Box(Modifier.fillMaxWidth(shown).height(4.dp).background(Palette.accent))
                }
            }
        }
    }
}

/** A braille spinner, as terminal apps draw them. */
@Composable
internal fun Spinner() {
    val frames = "⠋⠙⠹⠸⠼⠴⠦⠧⠇⠏"
    var i by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(80)
            i = (i + 1) % frames.length
        }
    }
    BasicText(frames[i].toString(), style = Mono.copy(color = Palette.accent, fontWeight = FontWeight.Bold))
}

/** The last lines of setup's output; tap for more. */
@Composable
internal fun LogTail(
    log: List<String>,
    expandedByDefault: Boolean,
) {
    if (log.isEmpty()) return
    var expanded by remember(expandedByDefault) { mutableStateOf(expandedByDefault) }
    Column(
        Modifier
            .fillMaxWidth()
            .frame(1.dp, Palette.border, Palette.control, radius = 10.dp)
            .clickable { expanded = !expanded }
            .padding(12.dp),
    ) {
        Row {
            Label(stringResource(R.string.linux_output))
            Spacer(Modifier.weight(1f))
            BasicText(stringResource(if (expanded) R.string.linux_output_less else R.string.linux_output_more), style = Mono.copy(color = Palette.accent, fontSize = TextSize.Small))
        }
        Spacer(Modifier.height(6.dp))
        for (line in log.takeLast(if (expanded) 40 else 3)) {
            BasicText(line, style = Mono.copy(color = Subtle, fontSize = TextSize.Small), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
