package com.zkwz.spatialstudio.supervisor

import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.security.KeyStore
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Runs under the library test UID; never touches the product's key or HOME. */
@RunWith(AndroidJUnit4::class)
class GuestCredentialKeyDeviceTest {
    @Test fun persistedKeyIsSealedAndTamperingOrMissingKeystoreKeyFailsClosed() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val folder = File(base.cacheDir, "credential-key-fixture")
        check(!folder.exists()); check(folder.mkdir())
        val context = object : ContextWrapper(base) { override fun getNoBackupFilesDir(): File = folder }
        val file = File(folder, "guest-credentials-v1.sealed")
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val alias = "spatialstudio.guest-credentials.v1"
        check(!store.containsAlias(alias))
        var first: ByteArray? = null
        var restored: ByteArray? = null
        try {
            first = GuestCredentialKey(context).loadOrCreate()
            restored = GuestCredentialKey(context).loadOrCreate()
            assertArrayEquals("same installation restores the same key", first, restored)
            val encrypted = file.readBytes()
            assertEquals("fixed AES GCM envelope", 96, encrypted.size)
            assertFalse("plaintext key is absent", encrypted.toList().windowed(32).any { it == first!!.takeLast(32) })
            val tampered = encrypted.copyOf().apply { this[lastIndex] = (this[lastIndex].toInt() xor 1).toByte() }
            file.writeBytes(tampered)
            assertThrows(Exception::class.java) { GuestCredentialKey(context).loadOrCreate() }
            assertArrayEquals("failed decryption does not replace data", tampered, file.readBytes())
            file.writeBytes(encrypted)
            store.deleteEntry(alias)
            assertThrows(IllegalStateException::class.java) { GuestCredentialKey(context).loadOrCreate() }
            assertArrayEquals("missing wrapping key preserves the ciphertext", encrypted, file.readBytes())
            assertFalse("missing key is not silently replaced", store.containsAlias(alias))
        } finally {
            first?.fill(0); restored?.fill(0)
            store.deleteEntry(alias)
            folder.deleteRecursively()
        }
    }
}
