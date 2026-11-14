package com.zkwz.spatialstudio.rootfs

import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest

class SharedFontProvisionerTest {
    private val root = Files.createTempDirectory("shared-font-test").toFile()
    private val files = linkedMapOf(
        "NotoColorEmoji.ttf" to "synthetic font".toByteArray(),
        "LICENSE.txt" to "synthetic license".toByteArray(),
        "NotoSansCJKsc-Regular.otf" to "synthetic CJK font".toByteArray(),
        "OFL-NotoSansCJK.txt" to "synthetic CJK license".toByteArray(),
        "NotoSansSymbols2-Regular.ttf" to "synthetic symbols font".toByteArray(),
        "OFL-NotoSansSymbols2.txt" to "synthetic symbols license".toByteArray(),
    )
    private val spec = JSONObject().put("schemaVersion", 1).put("files", JSONArray(files.map { (name, body) ->
        JSONObject().put("name", name).put("bytes", body.size).put("sha256", hash(body))
    }))
    private val opened = mutableListOf<String>()
    private val installer = SharedFontProvisioner { name ->
        opened.add(name)
        (if (name == "manifest.json") spec.toString().toByteArray() else files.getValue(name)).inputStream()
    }

    private fun hash(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 255) }
    private fun target(name: String = "NotoColorEmoji.ttf") = File(root, SharedFontProvisioner.DIRECTORY + "/" + name)

    @After fun cleanup() { root.deleteRecursively() }

    @Test fun freshAndExistingEnvironmentsGetIdenticalAssetsWithoutRewriting() {
        val unrelated = File(root, "usr/local/share/fonts/personal.ttf")
        unrelated.parentFile!!.mkdirs()
        unrelated.writeText("personal font")
        installer.ensureInstalled(root)
        assertArrayEquals(files.getValue("NotoColorEmoji.ttf"), target().readBytes())
        assertArrayEquals(files.getValue("LICENSE.txt"), target("LICENSE.txt").readBytes())
        assertEquals("personal font", unrelated.readText())
        val before = Files.getLastModifiedTime(target().toPath())
        opened.clear()
        installer.ensureInstalled(root)
        assertEquals(listOf("manifest.json"), opened)
        assertEquals(before, Files.getLastModifiedTime(target().toPath()))
    }

    @Test fun fontLengthFailuresPreservePreviousFontAndAllowRetry() {
        target().parentFile!!.mkdirs()
        target().writeText("previous version")
        val correct = files.getValue("NotoColorEmoji.ttf")
        for (badSize in listOf(correct.size - 1, correct.size + 1)) {
            files["NotoColorEmoji.ttf"] = ByteArray(badSize) { 1 }
            assertThrows(IllegalArgumentException::class.java) { installer.ensureInstalled(root) }
            assertEquals("previous version", target().readText())
            assertFalse(target().parentFile!!.list()!!.any { it.startsWith(".font-") })
        }
        files["NotoColorEmoji.ttf"] = correct
        installer.ensureInstalled(root)
        assertArrayEquals(correct, target().readBytes())
    }

    @Test fun legacyDigestDoesNotRejectFontBytesOrInvalidateSizeMatchedCache() {
        val replacement = ByteArray(files.getValue("NotoColorEmoji.ttf").size) { 1 }
        files["NotoColorEmoji.ttf"] = replacement
        installer.ensureInstalled(root)
        assertArrayEquals(replacement, target().readBytes())
        files["NotoColorEmoji.ttf"] = ByteArray(replacement.size) { 2 }
        opened.clear()
        installer.ensureInstalled(root)
        assertEquals(listOf("manifest.json"), opened)
        assertArrayEquals(replacement, target().readBytes())
    }

    @Test fun emojiOnlyEnvironmentReceivesAdditionalFontsAndLicenses() {
        for (name in listOf("NotoColorEmoji.ttf", "LICENSE.txt")) {
            target(name).parentFile!!.mkdirs()
            target(name).writeBytes(files.getValue(name))
        }
        val emojiModified = Files.getLastModifiedTime(target().toPath())
        installer.ensureInstalled(root)
        assertEquals(emojiModified, Files.getLastModifiedTime(target().toPath()))
        assertFalse(opened.contains("NotoColorEmoji.ttf"))
        for ((name, body) in files) assertArrayEquals(body, target(name).readBytes())
    }

    @Test fun incompleteOrDuplicateAssetsAreRejectedBeforeWriting() {
        val entries = spec.getJSONArray("files")
        val removed = entries.remove(entries.length() - 1)
        assertThrows(IllegalArgumentException::class.java) { installer.ensureInstalled(root) }
        assertFalse(File(root, "usr").exists())
        entries.put(removed)
        entries.getJSONObject(2).put("name", "NotoColorEmoji.ttf")
        assertThrows(IllegalArgumentException::class.java) { installer.ensureInstalled(root) }
        assertFalse(File(root, "usr").exists())
    }

    @Test fun symlinkedFontCannotOverwriteAnotherFile() {
        val victim = File(root, "personal").also { it.writeText("keep") }
        target().parentFile!!.mkdirs()
        Files.createSymbolicLink(target().toPath(), victim.toPath())
        assertThrows(IllegalArgumentException::class.java) { installer.ensureInstalled(root) }
        assertEquals("keep", victim.readText())
    }

    @Test fun symlinkedAncestorCannotRedirectProvisioning() {
        val outside = File(root, "outside").also { it.mkdirs() }
        Files.createSymbolicLink(File(root, "usr").toPath(), outside.toPath())
        assertThrows(IllegalArgumentException::class.java) { installer.ensureInstalled(root) }
        assertEquals(0, outside.list()!!.size)
    }

    @Test fun manifestRejectsPathTraversalBeforeWriting() {
        spec.getJSONArray("files").getJSONObject(0).put("name", "../personal")
        assertThrows(IllegalArgumentException::class.java) { installer.ensureInstalled(root) }
        assertFalse(File(root, "usr").exists())
    }
}
