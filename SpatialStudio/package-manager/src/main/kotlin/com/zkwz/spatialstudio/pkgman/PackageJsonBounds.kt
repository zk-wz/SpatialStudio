package com.zkwz.spatialstudio.pkgman

import java.io.IOException

/** Nonrecursive framing/depth guard before either platform's recursive JSON parser. */
internal object PackageJsonBounds {
    const val MAX_DEPTH = 32

    fun check(line: String) {
        val stack = CharArray(MAX_DEPTH)
        var depth = 0
        var quoted = false
        var escaped = false
        var started = false
        var ended = false
        for (char in line) {
            if (quoted) {
                if (char.code < 32) invalid("control character in JSON string")
                if (escaped) {
                    if (char !in "\"\\/bfnrtu") invalid("invalid JSON escape")
                    escaped = false
                } else when (char) {
                    '\\' -> escaped = true
                    '"' -> quoted = false
                }
                continue
            }
            if (char in " \t\r\n") continue
            if (ended) invalid("trailing JSON content")
            if (!started) {
                if (char != '{') invalid("package response must be an object")
                started = true
            }
            when (char) {
                '"' -> quoted = true
                '{', '[' -> {
                    if (depth == MAX_DEPTH) invalid("package JSON exceeds depth limit")
                    stack[depth++] = if (char == '{') '}' else ']'
                }
                '}', ']' -> {
                    if (depth == 0 || stack[depth - 1] != char) invalid("unbalanced JSON structure")
                    depth--
                    if (depth == 0) ended = true
                }
                else -> if (char !in ":,0123456789.-+Ee truefalsn") invalid("unsupported JSON syntax")
            }
        }
        if (!ended || quoted || escaped || depth != 0) invalid("incomplete JSON structure")
    }

    private fun invalid(message: String): Nothing = throw IOException(message)
}
