package com.bellatrixos.ui.voice

import android.Manifest
import android.content.Intent
import android.graphics.BitmapFactory
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.max as maxDp
import androidx.compose.ui.unit.min as minDp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.bellatrixos.system.AppLanguage
import com.bellatrixos.R
import com.bellatrixos.linux.LinuxState
import com.bellatrixos.linux.JobState
import com.bellatrixos.Runtime
import com.bellatrixos.voice.VoiceSession
import com.bellatrixos.voice.VoiceSession.Phase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.min
import com.bellatrixos.system.hasPermission
import com.bellatrixos.ui.BelowAnchorStart
import com.bellatrixos.ui.BracketAction
import com.bellatrixos.ui.ChoicePopup
import com.bellatrixos.ui.CodeBlock
import com.bellatrixos.ui.DialogFrame
import com.bellatrixos.ui.Icons
import com.bellatrixos.ui.JobLog
import com.bellatrixos.ui.LauncherStyle
import com.bellatrixos.ui.Mono
import com.bellatrixos.ui.Palette
import com.bellatrixos.ui.TextSize
import com.bellatrixos.ui.card
import com.bellatrixos.ui.home.MicIcon
import com.bellatrixos.ui.home.VoiceIcon

/** Voice settings sheet: language, voice, speed and approvals. */
/**
 * The language Voice listens and reads aloud in, the voice it reads in and how fast: each pick plays a sample. The
 * languages are the text-to-speech engine's (and the launcher's), the voices its own for the language picked.
 */
@Composable
internal fun VoiceSettings(
    session: VoiceSession,
    speaker: Speaker,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val resources = LocalResources.current
    // Again on each return: the phone's text-to-speech engine may have been changed, or a voice installed, meanwhile.
    var returns by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        speaker.warmUp()
        returns++
        onPauseOrDispose {}
    }
    // Read again once the engine is up (before, it can't say what it has) and on each return.
    val ready = speaker.ready
    val language = session.language
    val launcher = configuration.locales[0]
    val shown = language ?: launcher.language
    val languages =
        remember(ready, returns) {
            (speaker.languages() + AppLanguage.supported.map { Locale.forLanguageTag(it).language })
                .distinct()
                .sortedBy { AppLanguage.name(it).lowercase(launcher) }
        }
    val voices = remember(ready, shown, returns) { speaker.voices(shown) }

    /** A sentence in the language replies are read in: its own words when the launcher has them, else its name. */
    fun sample() {
        val locale = speaker.locale
        val text = AppLanguage.stringIn(context, locale, R.string.voice_sample) ?: AppLanguage.name(locale.toLanguageTag())
        speaker.stop()
        speaker.speak(text)
    }

    fun use(
        language: String? = session.language,
        voice: String? = session.voice,
        rate: Float = session.rate,
    ) {
        session.useVoice(language, voice, rate)
        sample()
    }

    DialogFrame(onDismiss) {
        BasicText(stringResource(R.string.voice_voice), style = Mono.copy(color = Palette.accent, fontSize = TextSize.Title))

        var pickLanguage by remember { mutableStateOf(false) }
        Setting(stringResource(R.string.voice_language)) {
            Box {
                Pick(if (language == null) stringResource(R.string.voice_language_launcher, AppLanguage.name(launcher.language)) else AppLanguage.name(language)) { pickLanguage = true }
                if (pickLanguage) {
                    ChoicePopup(
                        options = listOf<String?>(null) + languages,
                        selected = language,
                        position = BelowAnchorStart,
                        onDismiss = { pickLanguage = false },
                        // Another language's voices are other voices.
                        onPick = { use(language = it, voice = null) },
                        label = { it?.let(AppLanguage::name) ?: resources.getString(R.string.voice_language_launcher, AppLanguage.name(launcher.language)) },
                    )
                }
            }
        }

        if (voices.isNotEmpty()) {
            var pickVoice by remember { mutableStateOf(false) }
            // Numbered in each region: the engine's names (de-de-x-deb-local) say nothing to most. A voice and its
            // online twin (de-de-x-deb-network) share the number.
            val labels =
                remember(voices) {
                    val numbers = HashMap<String, Int>()
                    val count = HashMap<String, Int>()
                    voices.associate { v ->
                        val region = v.locale.getDisplayCountry(launcher).ifEmpty { AppLanguage.name(v.locale.language) }
                        val twin = region + "|" + v.name.substringAfter("-x-", v.name).substringBeforeLast('-')
                        val n = numbers.getOrPut(twin) { (count[region] ?: 0).plus(1).also { count[region] = it } }
                        v.name to (if (v.isNetworkConnectionRequired) "$region $n · ${resources.getString(R.string.voice_online)}" else "$region $n")
                    }
                }
            val current = voices.firstOrNull { it.name == session.voice }
            // With none picked, the one the engine chose, as the list names it; else its region, for a stand-in
            // like Google's "de-DE-language" that the list leaves out.
            val chosen =
                remember(voices, current, session.language) {
                    if (current != null) return@remember null
                    val v = speaker.current() ?: return@remember null
                    labels[v.name] ?: v.locale.getDisplayCountry(launcher).ifEmpty { null }
                }
            val default = chosen?.let { stringResource(R.string.voice_default_named, it) } ?: stringResource(R.string.voice_default)
            Setting(stringResource(R.string.voice_voice)) {
                Box {
                    Pick(current?.let { labels[it.name] } ?: default) { pickVoice = true }
                    if (pickVoice) {
                        ChoicePopup(
                            options = listOf<android.speech.tts.Voice?>(null) + voices,
                            selected = current,
                            position = BelowAnchorStart,
                            onDismiss = { pickVoice = false },
                            onPick = { use(voice = it?.name) },
                            label = { v -> v?.let { labels[it.name] } ?: default },
                            sublabel = { v -> v?.name.orEmpty() },
                        )
                    }
                }
            }
        }

        Setting(stringResource(R.string.voice_speed)) {
            Row {
                for (r in RATES) {
                    Chip("${r.toString().removeSuffix(".0")}×", if (r == session.rate) Palette.accent else Palette.muted) { use(rate = r) }
                }
            }
        }

        if (!speaker.reads(speaker.locale)) {
            BasicText(stringResource(R.string.voice_no_voice, AppLanguage.name(speaker.locale.language)), style = Mono.copy(color = Palette.red, fontSize = TextSize.Small))
        }
        // The engine, its voices' downloads and its own defaults. Back or a tap outside closes this.
        BracketAction(stringResource(R.string.voice_tts_settings), Palette.accent) {
            val settings = Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(settings) }.onFailure { context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }
}

/** How fast replies can be read; 1 is the engine's normal speed. */
private val RATES = listOf(0.8f, 1f, 1.25f, 1.5f)

/** A setting in [VoiceSettings]: its name, and what it's set to. */
@Composable
private fun Setting(
    name: String,
    value: @Composable () -> Unit,
) = Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
    BasicText(name, style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
    value()
}

/** What a setting is set to; a tap picks another. */
@Composable
private fun Pick(
    text: String,
    onClick: () -> Unit,
) = BasicText(
    "$text ▾",
    Modifier.clip(LauncherStyle.shape(8.dp)).clickable(onClick = onClick).padding(vertical = 6.dp),
    style = Mono.copy(color = Palette.foreground, fontSize = TextSize.Item),
)

/** The status line's room under the orb. */
internal val CAPTION = 28.dp

/** The conversation's widest, its 16dp padding in: 560dp of text, as the approval card, a readable line on a tablet. */
internal val CONVERSATION = 592.dp

/** One of the approval card's three answers, all the same size: [filled] for the one most taps want. */
@Composable
internal fun RowScope.Answer(
    label: String,
    color: Color,
    filled: Boolean = false,
    onClick: () -> Unit,
) = Box(
    Modifier
        .weight(1f)
        .clip(LauncherStyle.shape(8.dp))
        .then(if (filled) Modifier.background(color) else Modifier.border(1.dp, color.copy(alpha = 0.6f), LauncherStyle.shape(8.dp)))
        .clickable(onClick = onClick)
        .padding(vertical = 12.dp),
    contentAlignment = Alignment.Center,
) { BasicText(label, style = Mono.copy(color = if (filled) Palette.background else color)) }
