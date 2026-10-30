package com.zkwz.spatialstudio.files

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FileRepositoryTest {
    @get:Rule val temp = TemporaryFolder()
    private fun repository(): Pair<FileRepository, File> {
        val home = temp.newFolder(); return FileRepository(home) to home
    }
    @Test fun `virtual ancestors and source aliases share one actual namespace`() {
        val home = temp.newFolder(); val shared = temp.newFolder()
        File(shared, "视频 $;%.mp4").writeBytes(byteArrayOf(1))
        val repo = FileRepository(home, listOf(shared))
        assertEquals("/home", repo.parent(repo.homePath)); assertNull(repo.parent("/"))
        assertEquals(repo.homePath, repo.normalize("~/Videos/.."))
        assertEquals("/", repo.normalize("../../../../"))
        for (path in listOf("/mnt/shared", "/sdcard", "/storage/self/primary", shared.path)) {
            assertEquals(File(shared, "视频 $;%.mp4"), repo.resolve(repo.list(path).entries.single().path))
        }
        assertFalse(repo.list("/home").writable)
        assertThrows(IllegalArgumentException::class.java) { repo.directory("/home") }
        assertThrows(IllegalArgumentException::class.java) { repo.list("/data") }
    }
    @Test fun `filter retains directories and bounds results while supporting hidden entries`() {
        val (repo, home) = repository()
        File(home, "folder").mkdir(); File(home, ".hidden").mkdir()
        File(home, "a.PNG").writeBytes(byteArrayOf(1)); File(home, "b.mp4").writeBytes(byteArrayOf(1))
        assertEquals(listOf("folder", "a.PNG"), repo.list(repo.homePath, setOf("png")).entries.map { it.name })
        assertEquals(4, repo.list(repo.homePath, showHidden = true).entries.size)
        assertTrue(repo.list(repo.homePath, limit = 1).truncated)
    }
    @Test fun `symbolic links are refused for browsing saving and destructive operations`() {
        val (repo, home) = repository(); val outside = temp.newFolder()
        File(outside, "data").writeText("sentinel")
        File(home, "real").mkdir()
        Files.createSymbolicLink(File(home, "link").toPath(), outside.toPath())
        Files.createSymbolicLink(File(home, "inside").toPath(), File(home, "real").toPath())
        assertEquals(listOf("real"), repo.list(repo.homePath).entries.map { it.name })
        for (name in listOf("link", "inside")) {
            assertThrows(IllegalArgumentException::class.java) { repo.directory("${repo.homePath}/$name") }
            assertThrows(IllegalArgumentException::class.java) { repo.target("${repo.homePath}/$name", "test") }
            assertThrows(IllegalArgumentException::class.java) { repo.delete("${repo.homePath}/$name") }
        }
        assertThrows(IllegalArgumentException::class.java) { repo.validateTarget(File(home, "inside/test.png")) }
        assertEquals("sentinel", File(outside, "data").readText())
    }
    @Test fun `save target validates filenames and optional extension without overwriting`() {
        val (repo, home) = repository()
        assertEquals(File(home, "保存.png"), repo.target(repo.homePath, "保存", "png"))
        for (name in listOf("", "..", "a/b", "a\\b", "x\n", "x".repeat(256))) {
            assertThrows(IllegalArgumentException::class.java) { repo.target(repo.homePath, name) }
        }
        Files.createSymbolicLink(File(home, "redirect.png").toPath(), File(home, "missing").toPath())
        assertThrows(IllegalArgumentException::class.java) { repo.target(repo.homePath, "redirect.png") }
    }
    @Test fun `copy rename move and delete preserve payloads and reject collisions or source descendants`() {
        val (repo, home) = repository()
        repo.createDirectory(repo.homePath, "source"); repo.createDirectory(repo.homePath, "destination")
        File(home, "source/a.txt").writeText("fixture")
        repo.transfer("${repo.homePath}/source", "${repo.homePath}/destination", false)
        assertEquals("fixture", File(home, "destination/source/a.txt").readText())
        assertThrows(IllegalArgumentException::class.java) { repo.transfer("${repo.homePath}/source", "${repo.homePath}/destination", false) }
        assertThrows(IllegalArgumentException::class.java) { repo.transfer("${repo.homePath}/source", "${repo.homePath}/source", false) }
        repo.rename("${repo.homePath}/destination/source", "renamed")
        repo.transfer("${repo.homePath}/destination/renamed/a.txt", repo.homePath, true)
        assertFalse(File(home, "destination/renamed/a.txt").exists()); assertEquals("fixture", File(home, "a.txt").readText())
        repo.delete("${repo.homePath}/destination"); assertFalse(File(home, "destination").exists())
        assertThrows(IllegalArgumentException::class.java) { repo.delete(repo.homePath) }
        assertThrows(IllegalArgumentException::class.java) { repo.rename(repo.homePath, "other") }
        assertEquals("fixture", File(home, "source/a.txt").readText())
    }
    @Test fun `recursive destructive traversal is preflighted before any removal or copy`() {
        val (repo, home) = repository(); val outside = temp.newFolder()
        File(home, "folder").mkdir(); File(home, "folder/keep").writeText("fixture")
        Files.createSymbolicLink(File(home, "folder/link").toPath(), outside.toPath())
        assertThrows(IllegalArgumentException::class.java) { repo.delete("${repo.homePath}/folder") }
        assertTrue(File(home, "folder/keep").exists())
        File(home, "out").mkdir()
        assertThrows(IllegalArgumentException::class.java) { repo.transfer("${repo.homePath}/folder", "${repo.homePath}/out", false) }
        assertTrue(File(home, "out").list()!!.isEmpty())
    }
    @Test fun `new files are empty exclusive and stay within the directory`() {
        val (repo, home) = repository()
        repo.createFile(repo.homePath, "new.txt")
        assertEquals(0L, File(home, "new.txt").length())
        File(home, "new.txt").writeText("preserve")
        assertThrows(java.nio.file.FileAlreadyExistsException::class.java) { repo.createFile(repo.homePath, "new.txt") }
        assertEquals("preserve", File(home, "new.txt").readText())
        assertThrows(IllegalArgumentException::class.java) { repo.createFile(repo.homePath, "../escape") }
    }
    @Test fun `duplicate keeps contents extensions hidden names and existing siblings`() {
        val (repo, home) = repository()
        File(home, "video.mp4").writeBytes(byteArrayOf(1,2,3))
        File(home, "video - copy.mp4").writeText("existing")
        val duplicate = repo.duplicate("${repo.homePath}/video.mp4", "copy")
        assertEquals("video - copy (2).mp4", duplicate.substringAfterLast('/'))
        assertArrayEquals(byteArrayOf(1,2,3), repo.resolve(duplicate).readBytes())
        assertEquals("existing", File(home,"video - copy.mp4").readText())
        File(home,".viminfo").writeText("hidden")
        assertEquals(".viminfo - copy", repo.duplicate("${repo.homePath}/.viminfo","copy").substringAfterLast('/'))
    }
    @Test fun `directory duplicate checks descendants before writing and refuses mount roots`() {
        val (repo, home) = repository(); val source = File(home,"folder").apply { mkdir() }
        File(source,"child").writeText("original")
        val destination = repo.duplicate("${repo.homePath}/folder", "copy")
        assertEquals("original", File(repo.resolve(destination),"child").readText())
        val outside = temp.newFolder()
        Files.createSymbolicLink(File(source,"link").toPath(),outside.toPath())
        assertThrows(IllegalArgumentException::class.java) { repo.duplicate("${repo.homePath}/folder","copy") }
        assertFalse(File(home,"folder - copy (2)").exists())
        assertThrows(IllegalArgumentException::class.java) { repo.duplicate(repo.homePath,"copy") }
    }

}
