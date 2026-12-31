package com.bellatrixos.widgets.render

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.sp
import com.bellatrixos.ui.LauncherStyle
import com.bellatrixos.ui.NerdSymbols
import com.bellatrixos.ui.Palette
import com.bellatrixos.widgets.lang.Builtins
import com.bellatrixos.widgets.lang.Obj
import com.bellatrixos.widgets.lang.Str
import com.bellatrixos.widgets.lang.Value
import com.bellatrixos.widgets.lang.num
import com.bellatrixos.widgets.lang.text
import com.bellatrixos.widgets.lang.textOrNull
import com.bellatrixos.widgets.runtime.WidgetInstance
import com.bellatrixos.widgets.runtime.font

/** A Text's `spans`: each piece text, or a map of its text and how it differs from the rest (owl 10). Canvas text takes them too. */
internal fun spans(
    v: Value,
    inst: WidgetInstance,
): AnnotatedString =
    buildAnnotatedString {
        for (piece in Builtins.iterable(v)) {
            val f = (piece as? Obj)?.fields
            if (f == null) {
                append(piece.spanText())
                continue
            }
            val style =
                SpanStyle(
                    color = f["color"]?.let { c -> Builtins.argb(c, inst)?.let(::Color) } ?: Color.Unspecified,
                    fontFamily = f["font"]?.let { fontFamily(it, inst) },
                    fontSize = textUnit(f["fontSize"]) ?: androidx.compose.ui.unit.TextUnit.Unspecified,
                    fontWeight = weight(f["fontWeight"]) ?: if (f["bold"]?.truthy == true) FontWeight.Bold else null,
                    fontStyle = if (f["italic"]?.truthy == true) FontStyle.Italic else null,
                    letterSpacing = textUnit(f["letterSpacing"]) ?: androidx.compose.ui.unit.TextUnit.Unspecified,
                )
            withStyle(style) { append(f["text"]?.spanText().orEmpty()) }
        }
    }

/** A span's text as written: the spaces at its ends are what part it from the next, unlike a command's trailing newline. */
private fun Value.spanText() = if (this is Str) v else text()

/**
 * A `font`: one of the words, or a font file of the widget's own (an asset, a file or a URL, owl 10), which
 * shows the launcher's font until it has loaded. Null is the launcher's font.
 */
internal fun fontFamily(
    v: Value?,
    inst: WidgetInstance,
): FontFamily =
    when (val name = v.textOrNull()) {
        null, "mono" -> LauncherStyle.font
        "sans" -> FontFamily.SansSerif
        "serif" -> FontFamily.Serif
        "icon" -> NerdSymbols
        else -> if (inst.program.level >= 10) inst.font(name) ?: LauncherStyle.font else LauncherStyle.font
    }

/** A font weight, 100 (thin) to 900 (black); the font shows the nearest one it has. */
internal fun weight(v: Value?) = v?.num()?.takeIf { it.isFinite() }?.let { FontWeight(it.toInt().coerceIn(1, 1000)) }

/** A size or spacing in sp, within bounds: a NaN one (sqrt of a negative, "NaN" from a command) throws as text is laid out. */
internal fun textUnit(v: Value?) = v?.num()?.takeIf { it.isFinite() }?.coerceIn(-1000.0, 1000.0)?.sp

@Composable
internal fun TextNode(
    p: Props,
    mod: Modifier,
    /** As wide as its text, in a Row or Flow, unless it's sized. */
    hug: Boolean,
) {
    val style = p.observe("style")?.toString()
    val base =
        when (style) {
            "huge" -> WidgetMono.copy(fontSize = 44.sp)
            "title" -> WidgetMono.copy(fontSize = 20.sp)
            "small", "label" -> WidgetMono.copy(fontSize = 11.sp)
            else -> WidgetMono
        }
    val defaultColor: () -> Color = if (style == "muted" || style == "label") ({ Palette.muted }) else ({ Palette.foreground })
    val color = p.color("color", defaultColor)
    val textStyle =
        TextStyle(
            fontFamily = fontFamily(p.observe("font"), p.inst),
            fontSize = textUnit(p.observe("fontSize")) ?: base.fontSize,
            fontWeight = weight(p.observe("fontWeight")) ?: if (p.observe("bold")?.truthy == true) FontWeight.Bold else null,
            letterSpacing = textUnit(p.observe("letterSpacing")) ?: androidx.compose.ui.unit.TextUnit.Unspecified,
            fontStyle = if (p.observe("italic")?.truthy == true) FontStyle.Italic else null,
            textAlign =
                when (p.observe("align")?.toString()) {
                    "center" -> TextAlign.Center
                    "end" -> TextAlign.End
                    else -> TextAlign.Start
                },
        )
    val pieces = p.observe("spans")
    // Big text stays on one line in narrow tiles instead of breaking mid-word.
    val maxLines = p.observe("maxLines")?.num()?.toInt()?.coerceAtLeast(1) ?: if (style == "huge" || style == "title") 1 else Int.MAX_VALUE
    BasicText(
        if (pieces != null) spans(pieces, p.inst) else AnnotatedString(p.observe("text")?.text().orEmpty()),
        if (p.has("width") || p.has("weight") || p.has("fill") || hug) mod else mod.fillMaxWidth(),
        style = textStyle,
        maxLines = maxLines,
        // As tall as that many lines at any font size, where a height in dp would cut the last off with larger text.
        minLines = p.observe("minLines")?.num()?.toInt()?.coerceIn(1, maxLines) ?: 1,
        overflow = TextOverflow.Ellipsis,
        color = ColorProducer { color() },
    )
}
