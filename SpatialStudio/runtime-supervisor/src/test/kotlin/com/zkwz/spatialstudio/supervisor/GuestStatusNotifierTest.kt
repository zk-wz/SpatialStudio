package com.zkwz.spatialstudio.supervisor

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class GuestStatusNotifierTest {
    private fun TraySession.event(token: Int, capabilities: Int?) = read(DataInputStream(ByteArrayOutputStream().apply {
        DataOutputStream(this).use { out ->
            out.writeByte(if (capabilities == null) 2 else 1)
            out.writeInt(token)
            if (capabilities != null) {
                out.writeInt(317); out.writeByte(capabilities)
                for (field in listOf("编辑器", "editor")) {
                    val bytes = field.toByteArray()
                    out.writeInt(bytes.size); out.write(bytes)
                }
            }
        }
    }.toByteArray().inputStream()))

    @Test fun `an old exit action never reaches a replacement or a new session reusing its token`() = runBlocking {
        val first = TraySession("first")
        val original = first.event(1, 3).single()
        assertEquals("编辑器", original.name)
        val noExit = first.event(1, 1).single()
        assertFalse(first.request(original, quit = true))
        assertFalse(first.request(noExit, quit = true))
        assertTrue(first.event(1, null).isEmpty())
        val replacement = first.event(2, 3).single()
        assertFalse(first.request(original, quit = true))
        assertTrue(first.request(replacement, quit = true))
        first.close()
        val output = ByteArrayOutputStream()
        first.writeCommands(DataOutputStream(output))
        assertArrayEquals(byteArrayOf(2, 0, 0, 0, 2), output.toByteArray())
        val second = TraySession("second")
        second.event(1, 3)
        assertFalse(second.request(original, quit = true))
        second.close()
    }
}
