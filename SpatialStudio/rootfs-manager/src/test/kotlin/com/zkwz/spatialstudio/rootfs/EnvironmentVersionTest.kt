package com.zkwz.spatialstudio.rootfs

import org.junit.Assert.*
import org.junit.Test

class EnvironmentVersionTest {
    @Test fun capabilityQueriesAndEditsOnlyInterpretTheirOwnVersionLine() {
        val bytes = EnvironmentVersion.parse("261105").versionFileBytes() + "wine=261111\n".toByteArray()
        assertEquals("261111", EnvironmentVersion.parseVersionFile(bytes, EnvironmentCapability.WINE)?.value)
        val changed = EnvironmentVersion.updateVersionLine(bytes, EnvironmentCapability.GENERAL, EnvironmentVersion.parse("261112"))
        assertEquals("261112", EnvironmentVersion.parseVersionFile(changed)?.value)
        assertTrue(changed.toString(Charsets.UTF_8).endsWith("wine=261111\n"))
        val badWine = bytes.toString(Charsets.UTF_8).replace("wine=261111", "wine=custom").toByteArray()
        assertEquals("261105", EnvironmentVersion.parseVersionFile(badWine)?.value)
        assertNull(EnvironmentVersion.parseVersionFile(badWine, EnvironmentCapability.WINE))
        val generalUpdate = EnvironmentVersion.updateVersionLine(badWine, EnvironmentCapability.GENERAL, EnvironmentVersion.parse("261113"))
        assertTrue(generalUpdate.toString(Charsets.UTF_8).endsWith("wine=custom\n"))
        val badGeneral = bytes.toString(Charsets.UTF_8).replace("261105\n", "\n").toByteArray()
        assertEquals("261111", EnvironmentVersion.parseVersionFile(badGeneral, EnvironmentCapability.WINE)?.value)
        val wineUpdate = EnvironmentVersion.updateVersionLine(badGeneral, EnvironmentCapability.WINE, EnvironmentVersion.parse("261114"))
        assertTrue(wineUpdate.toString(Charsets.UTF_8).contains("\n\nwine=261114\n"))
        val removedGeneral = bytes.toString(Charsets.UTF_8).replace("261105\n", "").toByteArray()
        assertEquals("261111", EnvironmentVersion.parseVersionFile(removedGeneral, EnvironmentCapability.WINE)?.value)
        val removedWine = bytes.toString(Charsets.UTF_8).replace("wine=261111", "").toByteArray()
        assertEquals("261105", EnvironmentVersion.parseVersionFile(removedWine)?.value)
    }
    @Test fun ordersDatesAndSameDayNumericSuffixes() {
        val input = listOf("261102-10", "261103", "261102-2", "261102", "261102-1")
        assertEquals(listOf("261102", "261102-1", "261102-2", "261102-10", "261103"),
            input.map(EnvironmentVersion::parse).sorted().map { it.value })
        assertTrue(EnvironmentVersion.parse("261231-99") < EnvironmentVersion.parse("270101"))
        assertEquals("240229", EnvironmentVersion.parse("240229").value)
    }

    @Test fun validatesCanonicalDateVersionAndExactFileContents() {
        val version = EnvironmentVersion.parse("261102-1")
        val bytes = version.versionFileBytes()
        assertEquals(version, EnvironmentVersion.parseVersionFile(bytes))
        val text = bytes.toString(Charsets.UTF_8)
        assertEquals("261102-1", text.split('\n')[2])
        for (invalid in listOf("0", "3", "260229", "261132", "261102-0", "261102-01", "261102 ", "２６１１０２")) {
            try { EnvironmentVersion.parse(invalid); fail("must reject invalid version") } catch (_: RuntimeException) { }
            assertNull(EnvironmentVersion.parseVersionFile(text.replace("261102-1", invalid).toByteArray()))
        }
        for (invalid in listOf(text.replace("请不要", "不要"), text.replace("\n", "\r\n"), "\uFEFF$text", text.trimEnd())) {
            assertNull(EnvironmentVersion.parseVersionFile(invalid.toByteArray()))
        }
        assertEquals(version, EnvironmentVersion.parseVersionFile((text + "\n").toByteArray()))
        assertNull(EnvironmentVersion.parseVersionFile(byteArrayOf(0xFF.toByte())))
    }
}
