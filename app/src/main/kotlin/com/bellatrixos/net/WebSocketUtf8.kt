package com.bellatrixos.net


/** Checks UTF-8 as it streams in, so a message split anywhere, even inside a character, is checked whole. */
internal class Utf8 {
    /** Continuation bytes still to come, and the range the next one must be in. */
    private var need = 0
    private var lo = 0x80
    private var hi = 0xbf

    val complete get() = need == 0

    fun reset() {
        need = 0
    }

    fun feed(
        b: ByteArray,
        n: Int,
    ): Boolean {
        for (i in 0 until n) {
            val c = b[i].toInt() and 0xff
            if (need > 0) {
                if (c < lo || c > hi) return false
                need--
                lo = 0x80
                hi = 0xbf
                continue
            }
            // Ranges that rule out overlong forms, surrogates and code points past U+10FFFF.
            when (c) {
                in 0x00..0x7f -> Unit
                in 0xc2..0xdf -> need = 1
                0xe0 -> start(2, 0xa0, 0xbf)
                0xed -> start(2, 0x80, 0x9f)
                in 0xe1..0xef -> need = 2
                0xf0 -> start(3, 0x90, 0xbf)
                in 0xf1..0xf3 -> need = 3
                0xf4 -> start(3, 0x80, 0x8f)
                else -> return false
            }
        }
        return true
    }

    private fun start(
        n: Int,
        first: Int,
        last: Int,
    ) {
        need = n
        lo = first
        hi = last
    }
}
