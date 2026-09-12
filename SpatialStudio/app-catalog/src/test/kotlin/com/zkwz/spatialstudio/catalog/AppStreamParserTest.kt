package com.zkwz.spatialstudio.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.GZIPOutputStream

class AppStreamParserTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `parses representative desktop applications and drops addons`() {
        val parsed = AppStreamParser.parseGzipFile(fixture("extra-fixture.xml.gz"))
        assertNull(parsed.error)
        val byId = parsed.components.groupBy { it.componentId }

        val mousepad = byId.getValue("org.xfce.mousepad").single()
        assertEquals(setOf("mousepad"), mousepad.packageNames)
        assertEquals(setOf("org.xfce.mousepad.desktop"), mousepad.launchableDesktopIds)
        assertEquals("Mousepad", mousepad.names.resolve("zh_CN"))
        assertTrue(mousepad.summaries.resolve("zh_CN").contains("文本"))
        assertTrue(mousepad.iconRefs.any { it.kind == IconKind.CACHED && it.origin == "archlinux-arch-extra" })
        assertEquals(StoreCategory.TOOLS, StoreCategory.map(mousepad.categories))

        val thunar = byId.getValue("org.xfce.thunar").single()
        val bulk = byId.getValue("thunar-bulk-rename.desktop").single()
        assertEquals(setOf("thunar"), thunar.packageNames)
        assertEquals(setOf("thunar"), bulk.packageNames)
        assertEquals("thunar.desktop", thunar.launchableDesktopIds.single())
        assertEquals("thunar-bulk-rename.desktop", bulk.launchableDesktopIds.single())

        val gimp = byId.getValue("org.gimp.GIMP").single()
        assertEquals("GNU 图像处理程序", gimp.names.resolve("zh_CN"))
        assertTrue(gimp.descriptionHtml.resolve("en").contains("<p>"))
        assertFalse(gimp.descriptionHtml.resolve("en").contains("<script"))

        val office = listOf(
            "libreoffice-writer.desktop",
            "libreoffice-calc.desktop",
            "libreoffice-impress.desktop",
        ).map { byId.getValue(it).single() }
        assertEquals(3, office.size)
        assertTrue(office.all { it.packageNames == setOf("libreoffice-fresh") })
        assertEquals(StoreCategory.OFFICE, StoreCategory.map(office[0].categories))

        assertEquals("mpv", byId.getValue("io.mpv.mpv").single().names.resolve("zh_CN"))
        assertEquals("chromium", byId.getValue("chromium.desktop").single().packageNames.single())
        assertEquals("foot", byId.getValue("foot.desktop").single().packageNames.single())

        val acme = byId.getValue("acme.desktop").single()
        assertEquals("Acme", acme.names.resolve("zh_CN"))
        assertFalse(acme.names.resolve("zh_CN").contains("文本"))

        assertTrue(byId.containsKey("org.blender.Blender"))
        val emacs = byId.getValue("org.gnu.emacs")
        assertEquals(2, emacs.size)
        assertEquals(setOf("emacs", "emacs-nox"), emacs.flatMap { it.packageNames }.toSet())

        assertFalse(parsed.components.any { it.componentId == "codeblocks-contrib" })
        assertTrue(parsed.components.all { it.type == "desktop-application" })
    }

    @Test
    fun `xxe does not leak passwd`() {
        val parsed = AppStreamParser.parseGzipFile(fixture("xxe.xml.gz"))
        val blob = buildString {
            append(parsed.error.orEmpty())
            parsed.components.forEach { component ->
                append(component.names.values.values.joinToString())
                append(component.summaries.values.values.joinToString())
            }
        }
        assertFalse(blob.contains("root:"))
        assertFalse(blob.contains("/etc/passwd"))
        parsed.components.forEach { component ->
            assertFalse(component.names.resolve("C").contains("root:"))
        }
        assertNotNull(parsed)
    }

    @Test
    fun `limits return empty plus error`() {
        val over = AppStreamParser.parseGzipFile(
            fixture("extra-fixture.xml.gz"),
            maxComponents = 2,
        )
        assertTrue(over.components.isEmpty())
        assertNotNull(over.error)

        val xml = """
            <?xml version="1.0"?>
            <components version="1.0" origin="t">
            <component type="desktop-application">
              <id>x.desktop</id>
              <name>X</name>
              <pkgname>foot</pkgname>
              <description><p>${"a".repeat(70_000)}</p></description>
            </component>
            </components>
        """.trimIndent()
        val gz = tmp.newFile("huge.xml.gz")
        GZIPOutputStream(gz.outputStream()).use { it.write(xml.toByteArray()) }
        val desc = AppStreamParser.parseGzipFile(gz, maxDescriptionBytes = 64)
        assertTrue(desc.components.isEmpty())
        assertNotNull(desc.error)
    }

    private fun fixture(name: String): File {
        val dest = tmp.newFile(name)
        javaClass.classLoader.getResourceAsStream("appstream/$name")!!.use { input ->
            dest.outputStream().use { input.copyTo(it) }
        }
        return dest
    }
}
