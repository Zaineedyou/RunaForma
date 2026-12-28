package com.bellatrixos.widgets.lang

import java.util.Base64
import kotlin.reflect.KMutableProperty0

internal fun Compiler.since(
    feature: String,
    pos: Int,
) {
    val v = SINCE[feature] ?: return
    if (v > (needs?.first ?: 1)) needs = Triple(v, feature, pos)
}

internal fun Compiler.fail(
    msg: String,
    pos: Int,
): Nothing = throw CompileError(msg, pos)

/** Declared, so a launcher too old for a feature says "update the launcher" instead of failing on an unknown name. */
/** Checks what can only be told once the whole file is compiled: the level it declares, and a web(...) with no page to steer. */
internal fun Compiler.finish(level: Int) {
    needs?.let { (v, feature, pos) -> if (level < v) fail("$feature needs owl $v: add meta { owl: $v }", pos) }
    webAt?.let { if (!browser) fail("web(...) steers this file's Browser, and it has none: add Browser { url: \"https://host/page\" }", it) }
}
