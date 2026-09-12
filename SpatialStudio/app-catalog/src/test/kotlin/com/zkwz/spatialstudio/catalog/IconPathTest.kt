package com.zkwz.spatialstudio.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files

class IconPathTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `rejects path traversal and symlink escape`() {
        val metadata = tmp.newFolder("swcatalog").toPath()
        val origin = "archlinux-arch-extra"
        assertNull(IconPath.resolve(metadata, origin, 128, 128, "../passwd"))
        assertNull(IconPath.resolve(metadata, origin, 128, 128, ".."))
        assertNull(IconPath.resolve(metadata, "../etc", 128, 128, "x.jxl"))
        assertNull(IconPath.resolve(metadata, origin, 128, 128, "foo/../../etc/passwd"))

        val allowed = metadata.resolve("icons").resolve(origin).resolve("128x128")
        Files.createDirectories(allowed)
        val outside = tmp.newFolder("outside").toPath().resolve("secret")
        Files.write(outside, byteArrayOf(1, 2, 3))
        val link = allowed.resolve("escape.jxl")
        Files.createSymbolicLink(link, outside)
        assertNull(IconPath.resolve(metadata, origin, 128, 128, "escape.jxl"))

        val ok = allowed.resolve("mousepad_org.xfce.mousepad.jxl")
        Files.write(ok, byteArrayOf(9))
        val resolved = IconPath.resolve(metadata, origin, 128, 128, "mousepad_org.xfce.mousepad.jxl")
        assertEquals(ok.toAbsolutePath().normalize(), resolved)

        val preferred = IconPath.resolvePreferred(
            metadata,
            origin,
            "mousepad_org.xfce.mousepad.jxl",
            cardDp = 64,
            density = 2f,
        )
        assertEquals(ok.toAbsolutePath().normalize(), preferred)
        assertTrue(Files.isRegularFile(preferred!!))
    }
}
