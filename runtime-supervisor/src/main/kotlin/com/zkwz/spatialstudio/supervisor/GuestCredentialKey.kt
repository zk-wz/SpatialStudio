package com.zkwz.spatialstudio.supervisor

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Per installation key, sealed by Android Keystore; never backed up with guest HOME. */
internal class GuestCredentialKey(context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "guest-credentials-v1.sealed"))
    private val alias = "spatialstudio.guest-credentials.v1"
    private val aad = "SpatialStudio.GuestKeyring.v1".toByteArray(Charsets.US_ASCII)

    @Synchronized fun loadOrCreate(): ByteArray {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = store.getKey(alias, null) as? SecretKey
        if (file.baseFile.exists() || File(file.baseFile.path + ".bak").exists()) {
            // A missing/invalidated key must not silently replace credentials.
            check(existing != null) { "credential wrapping key unavailable" }
            val packed = file.readFully()
            require(packed.size == 96)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, existing, GCMParameterSpec(128, packed.copyOfRange(0, 12)))
            cipher.updateAAD(aad)
            return cipher.doFinal(packed.copyOfRange(12, packed.size)).also(CredentialProtocol::validateKey)
        }
        val key = existing ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setUserAuthenticationRequired(false).setRandomizedEncryptionRequired(true).build())
        }.generateKey()
        val record = UUID.randomUUID().toString().toByteArray(Charsets.US_ASCII) + ByteArray(32).also(SecureRandom()::nextBytes)
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key)
            cipher.updateAAD(aad)
            val packed = cipher.iv + cipher.doFinal(record)
            val output = file.startWrite()
            try { output.write(packed); file.finishWrite(output) }
            catch (failure: Throwable) { file.failWrite(output); throw failure }
            return record.copyOf()
        } finally { record.fill(0) }
    }
}
