package com.zkwz.spatialstudio.supervisor

import java.io.DataInputStream
import java.io.IOException
import java.util.UUID

enum class CredentialReadiness { READY, LEGACY_LOCKED, UNAVAILABLE }

internal object CredentialProtocol {
    const val MAGIC = 0x534b5231
    fun validateKey(bytes: ByteArray) {
        require(bytes.size == 68)
        val identifier = bytes.copyOfRange(0, 36).toString(Charsets.US_ASCII)
        require(UUID.fromString(identifier).toString() == identifier)
    }
    fun read(input: DataInputStream): CredentialReadiness {
        if (input.readInt() != MAGIC) throw IOException("credential protocol version")
        return when (input.readUnsignedByte()) {
            0 -> CredentialReadiness.READY
            1 -> CredentialReadiness.UNAVAILABLE
            2 -> CredentialReadiness.LEGACY_LOCKED
            else -> throw IOException("credential protocol status")
        }
    }
}
