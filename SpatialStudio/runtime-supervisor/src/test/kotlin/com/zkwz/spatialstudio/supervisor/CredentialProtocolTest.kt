package com.zkwz.spatialstudio.supervisor

import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import org.junit.Assert.*
import org.junit.Test

class CredentialProtocolTest {
    private fun frame(magic: Int, status: Int): DataInputStream {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).apply { writeInt(magic); writeByte(status) }
        return DataInputStream(ByteArrayInputStream(bytes.toByteArray()))
    }
    @Test fun `legacy locked is distinct from ready and unavailable`() {
        assertEquals(CredentialReadiness.READY, CredentialProtocol.read(frame(CredentialProtocol.MAGIC, 0)))
        assertEquals(CredentialReadiness.UNAVAILABLE, CredentialProtocol.read(frame(CredentialProtocol.MAGIC, 1)))
        assertEquals(CredentialReadiness.LEGACY_LOCKED, CredentialProtocol.read(frame(CredentialProtocol.MAGIC, 2)))
    }
    @Test fun `wrong version and unknown status cannot pass readiness`() {
        for (input in listOf(frame(0, 0), frame(CredentialProtocol.MAGIC, 3), frame(CredentialProtocol.MAGIC, 255))) {
            assertThrows(java.io.IOException::class.java) { CredentialProtocol.read(input) }
        }
    }
    @Test fun `truncated frames cannot pass readiness`() {
        for (length in 0..4) assertThrows(java.io.IOException::class.java) {
            CredentialProtocol.read(DataInputStream(ByteArrayInputStream(ByteArray(length))))
        }
    }
    @Test fun `key records require a canonical installation identity and exact length`() {
        val valid = "abfe0621-64f9-4fa4-acd3-1ab62a2064c0".toByteArray(Charsets.US_ASCII) + ByteArray(32) { 127 }
        CredentialProtocol.validateKey(valid)
        for (invalid in listOf(valid.copyOf(67), valid.copyOf(69), ByteArray(68),
            "1-1-1-1-1                           ".toByteArray() + ByteArray(32))) {
            assertThrows(IllegalArgumentException::class.java) { CredentialProtocol.validateKey(invalid) }
        }
    }
}
