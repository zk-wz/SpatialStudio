package com.zkwz.spatialstudio.supervisor

import java.io.File
import java.nio.file.Files
import java.nio.file.Paths
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GuestProgramPathTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun executable(root: File, path: String): File = File(root, path).apply {
        parentFile?.mkdirs()
        writeText("#!/bin/sh\nexit 0\n")
        assertTrue(setExecutable(true))
    }

    private fun link(root: File, path: String, target: String) {
        val file = File(root, path).toPath()
        Files.createDirectories(file.parent)
        Files.createSymbolicLink(file, Paths.get(target))
    }

    @Test fun smallScriptBehindAbsoluteGuestLinkIsAnInstalledProgram() {
        val root = tmp.newFolder("root")
        val script = executable(root, "usr/lib/office/soffice")
        link(root, "usr/bin/office", "/usr/lib/office/soffice")
        assertFalse(File(root, "usr/bin/office").isFile)
        assertEquals(script, guestProgramFile(root, "/usr/bin/office"))
    }

    @Test fun relativeDirectoryLinksAndProgramLinksResolveTogether() {
        val root = tmp.newFolder("root")
        val script = executable(root, "usr/lib/office/program")
        link(root, "usr/tools", "lib/office")
        link(root, "usr/bin/app", "../tools/program")
        assertEquals(script, guestProgramFile(root, "/usr/bin/app"))
    }

    @Test fun prootLink2SymlinkTargetWithinRootfsIsSupported() {
        val root = tmp.newFolder("root")
        val program = executable(root, "usr/bin/program")
        link(root, "usr/bin/alias", program.absolutePath)
        assertEquals(program, guestProgramFile(root, "/usr/bin/alias"))
    }

    @Test fun missingOrNonExecutableTargetsAreNotInstalledPrograms() {
        val root = tmp.newFolder("root")
        link(root, "usr/bin/app", "/usr/lib/missing")
        assertNull(guestProgramFile(root, "/usr/bin/app"))
        val file = executable(root, "usr/bin/data")
        assertTrue(file.setExecutable(false, false))
        assertNull(guestProgramFile(root, "/usr/bin/data"))
        assertNull(guestProgramFile(root, "/usr/bin"))
    }

    @Test fun loopsAndTraversalNeverResolveToHostPrograms() {
        val root = tmp.newFolder("root")
        val outside = executable(tmp.root, "outside")
        link(root, "host", outside.absolutePath)
        link(root, "escape", "../outside")
        link(root, "loop-a", "loop-b")
        link(root, "loop-b", "loop-a")
        assertNull(guestProgramFile(root, "/host"))
        assertNull(guestProgramFile(root, "/escape"))
        assertNull(guestProgramFile(root, "/loop-a"))
        assertNull(guestProgramFile(root, "/../outside"))
    }
}
