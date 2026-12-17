package com.zkwz.spatialstudio.platform

import android.content.Context
import android.graphics.Bitmap
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.android.apksig.ApkSigner
import com.android.apksig.KeyConfig
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Only strings in the aapt2 manifest vary. Resource IDs and DEX stay unchanged. */
private fun shortcutManifest(xml: ByteArray, replacements: Map<String, String>): ByteArray {
    val buffer = ByteBuffer.wrap(xml).order(ByteOrder.LITTLE_ENDIAN)
    val pool = buffer.getShort(2).toInt()
    val end = pool + buffer.getInt(pool + 4)
    val offsets = pool + buffer.getShort(pool + 2)
    val data = pool + buffer.getInt(pool + 20)
    val appended = ByteArrayOutputStream()
    // aapt2 writes a UTF-16 string pool for AndroidManifest.xml. Keep every existing index.
    repeat(buffer.getInt(pool + 8)) { index ->
        val slot = offsets + 4 * index
        val start = data + buffer.getInt(slot)
        val key = String(xml, start + 2, 2 * buffer.getShort(start), Charsets.UTF_16LE)
        val value = replacements[key] ?: return@repeat
        buffer.putInt(slot, end - data + appended.size())
        fun word(n: Int) { appended.write(n); appended.write(n ushr 8) }
        if (value.length >= 0x8000) word(0x8000 or (value.length ushr 16))
        word(value.length)
        appended.write(value.toByteArray(Charsets.UTF_16LE))
        word(0)
    }
    while (appended.size() % 4 != 0) appended.write(0)
    buffer.putInt(4, xml.size + appended.size())
    buffer.putInt(pool + 4, end - pool + appended.size())
    return xml.copyOfRange(0, end) + appended.toByteArray() + xml.copyOfRange(end, xml.size)
}

private const val SIGNER = "spatialstudio.shortcut"

private fun shortcutSigner(): ApkSigner.SignerConfig {
    val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    if (!store.containsAlias(SIGNER)) {
        KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").apply {
            initialize(KeyGenParameterSpec.Builder(SIGNER, KeyProperties.PURPOSE_SIGN)
                .setDigests(KeyProperties.DIGEST_SHA256).build())
            generateKeyPair()
        }
    }
    return ApkSigner.SignerConfig.Builder("shortcut", KeyConfig.Jca(store.getKey(SIGNER, null) as PrivateKey),
        listOf(store.getCertificate(SIGNER) as X509Certificate)).build()
}

internal fun buildShortcutApk(context: Context, packageName: String, id: String, name: String, icon: Bitmap?, dir: File): File {
    val unsigned = File(dir, "unsigned.apk")
    val signed = File(dir, "shortcut.apk")
    val strings = mapOf(
        "com.zkwz.shortcut.template" to packageName,
        "ShortcutHost" to context.packageName,
        "ShortcutEntry" to id,
        "ShortcutLabel" to name,
    )
    val entries = linkedMapOf<ZipEntry, ByteArray>()
    ZipInputStream(context.assets.open("shortcut-template.zip")).use { template ->
        while (true) {
            val entry = template.nextEntry ?: break
            entries[entry] = template.readBytes()
        }
    }
    ZipOutputStream(unsigned.outputStream().buffered()).use { out ->
        // Stored table starts at byte 44 (30-byte header + 14-byte name), aligned to four bytes.
        for ((entry, bytes) in entries.entries.sortedByDescending { it.key.name == "resources.arsc" }) {
            val path = entry.name
            out.putNextEntry(if (path == "resources.arsc") ZipEntry(entry).apply { extra = null } else ZipEntry(path))
            when {
                path == "AndroidManifest.xml" -> out.write(shortcutManifest(bytes, strings))
                icon != null && path.endsWith("/icon.png") -> icon.compress(Bitmap.CompressFormat.PNG, 100, out)
                else -> out.write(bytes)
            }
            out.closeEntry()
        }
        out.putNextEntry(ZipEntry("classes.dex"))
        context.assets.open("shortcut.dex").use { it.copyTo(out) }
        out.closeEntry()
    }
    ApkSigner.Builder(listOf(shortcutSigner())).setInputApk(unsigned).setOutputApk(signed)
        .setMinSdkVersion(35).setV1SigningEnabled(false).setV2SigningEnabled(true)
        .setV3SigningEnabled(false).setV4SigningEnabled(false).build().sign()
    return signed
}
