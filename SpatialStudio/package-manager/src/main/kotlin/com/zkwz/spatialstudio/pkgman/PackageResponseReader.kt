package com.zkwz.spatialstudio.pkgman

import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

/** Matches the service's 65536-byte buffer including LF and trailing C NUL. */
internal class PackageResponseReader(input: InputStream) {
    private val input = BufferedInputStream(input)
    private val bytes = ByteArray(MAX_PAYLOAD_BYTES)

    fun readLine(): String? {
        var length = 0
        while (true) {
            val next = input.read()
            if (next == -1) {
                if (length == 0) return null
                throw IOException("unterminated package response")
            }
            if (next == '\n'.code) {
                return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes, 0, length)).toString()
            }
            if (length == MAX_PAYLOAD_BYTES) throw IOException("package response exceeds byte limit")
            bytes[length++] = next.toByte()
        }
    }

    companion object {
        const val MAX_PAYLOAD_BYTES = 65534
    }
}
