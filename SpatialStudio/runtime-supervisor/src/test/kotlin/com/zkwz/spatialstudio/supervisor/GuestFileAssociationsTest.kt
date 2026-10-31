package com.zkwz.spatialstudio.supervisor

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import org.junit.Assert.*
import org.junit.Test

class GuestFileAssociationsTest {
    private fun response(mime: String = "text/plain", default: String = "编辑器.desktop", ids: List<String> = listOf(default)): ByteArray = ByteArrayOutputStream().also { buffer ->
        DataOutputStream(buffer).use { out ->
            out.writeInt(0x53464131); out.writeByte(0); out.writeLong(3)
            fun string(s: String) { val bytes = s.toByteArray(); out.writeShort(bytes.size); out.write(bytes) }
            string(mime); string(default); out.writeShort(ids.size); ids.forEach(::string)
        }
    }.toByteArray()
    @Test fun `typed response preserves unicode IDs and monitor generation`() {
        val result = GuestFileAssociations.parse(response())!!
        assertEquals("text/plain", result.mimeType); assertEquals("编辑器.desktop", result.desktopId)
        assertEquals(setOf("编辑器.desktop"), result.availableDesktopIds); assertEquals(3, result.generation)
    }
    @Test fun `absent default is allowed`() { assertNull(GuestFileAssociations.parse(response(default = "", ids = emptyList()))!!.desktopId) }
    @Test fun `malformed truncated oversized and traversing metadata are rejected`() {
        val valid = response()
        assertNull(GuestFileAssociations.parse(valid.copyOf(valid.size - 1)))
        assertNull(GuestFileAssociations.parse(valid + byteArrayOf(1)))
        assertNull(GuestFileAssociations.parse(valid.copyOf().apply { this[0] = 0 }))
        assertNull(GuestFileAssociations.parse(response(default = "../bad.desktop")))
        assertNull(GuestFileAssociations.parse(response(mime = "bad")))
        assertNull(GuestFileAssociations.parse(response(ids = listOf("x".repeat(300) + ".desktop"))))
    }
}
