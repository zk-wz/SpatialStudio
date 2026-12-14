package com.zkwz.spatialstudio.rootfs

import com.zkwz.spatialstudio.runtime.api.GuestAccount
import org.apache.commons.codec.digest.Sha2Crypt
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class NewGuestAccountTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun `fresh identity replaces upstream UID and authenticates with independent hashes`() {
        assertFreshIdentity("fixture-2026")
    }

    @Test fun `empty password still installs independently salted user and root credentials`() {
        assertFreshIdentity("")
    }

    private fun assertFreshIdentity(secret: String) {
        val root = temporary.newFolder("root")
        val homes = temporary.newFolder("homes")
        val etc = File(root,"etc").apply { mkdirs() }
        File(etc,"passwd").writeText("root:x:0:0::/root:/bin/bash\nalarm:x:1000:1000::/home/alarm:/bin/bash\n")
        File(etc,"group").writeText("root:x:0:\nalarm:x:1000:\nvideo:x:985:alarm\nrender:x:989:\naudio:x:990:\ninput:x:991:\n")
        File(etc,"shadow").writeText("root:!:0:0:99999:7:::\nalarm:!:0:0:99999:7:::\n")
        File(etc,"gshadow").writeText("root:!::\nalarm:!::\nvideo:!::alarm\nrender:!::\n")
        File(etc,"skel").mkdirs()
        File(etc,"skel/.bashrc").writeText("# test\n")
        NewGuestAccount.create("Custom42", secret).install(root, homes)
        val account = requireNotNull(GuestAccount.read(root))
        assertEquals(GuestAccount("Custom42",1000,1000,"/home/Custom42","/bin/bash"),account)
        assertTrue(File(homes,"Custom42/.bashrc").isFile)
        for (folder in listOf("Desktop", "Documents", "Downloads", "Music", "Pictures", "Videos", "Projects"))
            assertTrue(File(homes, "Custom42/$folder").isDirectory)
        assertFalse(File(etc,"passwd").readText().contains("alarm:"))
        assertTrue(File(etc,"group").readText().contains("video:x:985:Custom42"))
        val hashes = File(etc,"shadow").readLines().associate { it.substringBefore(':') to it.split(':')[1] }
        assertNotEquals(hashes.getValue("root").substringBeforeLast('$'), hashes.getValue("Custom42").substringBeforeLast('$'))
        for (hash in hashes.values) {
            assertTrue(hash.startsWith("\$6\$"))
            assertTrue(Sha2Crypt.sha512Crypt(secret.toByteArray(), hash) == hash)
            assertFalse(Sha2Crypt.sha512Crypt("wrong".toByteArray(), hash) == hash)
        }
        File(etc,"passwd").writeText("root:x:0:0::/root:/bin/bash\nRenamed:x:1000:1000::/home/Renamed:/bin/zsh\n")
        val renamed = requireNotNull(GuestAccount.read(root))
        assertEquals("Renamed",renamed.environment["USER"])
        assertEquals(File(homes,"Renamed"),renamed.hostHome(root,homes))
    }

    @Test fun `only English letters and digits are accepted as initial names`() {
        assertTrue(NewGuestAccount.validName("Alice42"))
        assertFalse(NewGuestAccount.validName("alice-home"))
        assertFalse(NewGuestAccount.validName("用户"))
        assertFalse(NewGuestAccount.validName(""))
    }
}
