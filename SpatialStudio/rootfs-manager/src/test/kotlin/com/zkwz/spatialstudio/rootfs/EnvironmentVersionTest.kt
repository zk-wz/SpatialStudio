package com.zkwz.spatialstudio.rootfs

import org.junit.Assert.*
import org.junit.Test

class EnvironmentVersionTest {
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
        for (invalid in listOf(text.replace("请不要", "不要"), text.replace("\n", "\r\n"), "\uFEFF$text", text + "\n", text.trimEnd())) {
            assertNull(EnvironmentVersion.parseVersionFile(invalid.toByteArray()))
        }
        assertNull(EnvironmentVersion.parseVersionFile(byteArrayOf(0xFF.toByte())))
    }
}
