package com.zkwz.spatialstudio.compositor

import java.io.File
import java.io.IOException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class XkbManagerTest {
    @get:Rule val temp = TemporaryFolder()

    private fun unpack(source: File, stage: File) {
        for (entry in listOf("rules/evdev", "symbols/us")) {
            val file = stage.resolve(entry)
            file.parentFile.mkdirs()
            source.copyTo(file)
        }
    }

    @Test fun activationRefreshesCachedKeymapsAndDropsObsoleteFiles() {
        val target = temp.root.resolve("xkb")
        val initial = temp.newFile("initial").apply { writeText("old") }
        prepareKeymapTree(target, initial, ::unpack)
        target.resolve("symbols/obsolete").writeText("old")
        prepareKeymapTree(target, initial) { _, _ -> fail("re-extracted active keymap") }
        val update = temp.newFile("update").apply { writeText("new") }
        prepareKeymapTree(target, update, ::unpack)
        assertEquals("new", target.resolve("symbols/us").readText())
        assertFalse(target.resolve("symbols/obsolete").exists())
    }

    @Test fun interruptedSwapAndBrokenArchiveKeepLastWorkingKeyboard() {
        val target = temp.root.resolve("xkb")
        prepareKeymapTree(target, temp.newFile("old").apply { writeText("running") }, ::unpack)
        assertTrue(target.renameTo(temp.root.resolve("xkb.old")))
        assertThrows(IOException::class.java) {
            prepareKeymapTree(target, temp.newFile("broken")) { _, stage -> stage.resolve("rules").mkdir() }
        }
        assertEquals("running", target.resolve("rules/evdev").readText())
        assertFalse(temp.root.resolve("xkb.partial").exists())
    }
}
