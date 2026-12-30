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
        val home = temp.newFolder(); return FileRepository(home, homePath = "/home/Tester42") to home
    }
    @Test fun `virtual ancestors and source aliases share one actual namespace`() {
        val home = temp.newFolder(); val shared = temp.newFolder()
        File(shared, "视频 $;%.mp4").writeBytes(byteArrayOf(1))
        val repo = FileRepository(home, listOf(shared), "/home/Tester42")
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
    @Test fun `symbolic links are visible and opening stays within authorized roots`() {
        val (repo, home) = repository(); val outside = temp.newFolder()
        File(outside, "data").writeText("sentinel")
        File(home, "real").mkdir()
        Files.createSymbolicLink(File(home, "link").toPath(), outside.toPath())
        Files.createSymbolicLink(File(home, "inside").toPath(), File(home, "real").toPath())
        val listed = repo.list(repo.homePath).entries.associateBy { it.name }
        assertEquals(setOf("real", "inside", "link"), listed.keys)
        assertEquals(outside.path, listed.getValue("link").linkTarget)
        assertTrue(listed.getValue("inside").directory)
        assertEquals("${repo.homePath}/real", repo.openEntry("${repo.homePath}/inside").path)
        assertThrows(IllegalArgumentException::class.java) { repo.openPath("${repo.homePath}/link") }
        Files.createSymbolicLink(File(home, "loop").toPath(), java.nio.file.Path.of("loop"))
        assertThrows(IllegalArgumentException::class.java) { repo.openPath("${repo.homePath}/loop") }
        assertEquals(File(home, "real"), repo.directory("${repo.homePath}/inside"))
        assertEquals(File(home, "real/new.txt"), repo.target("${repo.homePath}/inside", "new.txt"))
        File(home, "real/keep.txt").writeText("keep")
        assertEquals("${repo.homePath}/inside/keep.txt", repo.list("${repo.homePath}/inside").entries.single().path)
        repo.createFile("${repo.homePath}/inside", "created.txt")
        repo.delete("${repo.homePath}/inside/created.txt")
        for (name in listOf("link", "inside", "loop")) {
            repo.delete("${repo.homePath}/$name")
            assertFalse(Files.exists(File(home, name).toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS))
        }
        assertEquals("keep", File(home, "real/keep.txt").readText())
        File(home, "containing").mkdir()
        Files.createSymbolicLink(File(home, "containing/link").toPath(), outside.toPath())
        repo.delete("${repo.homePath}/containing")
        assertFalse(File(home, "containing").exists())
        assertEquals("sentinel", File(outside, "data").readText())
    }
    @Test fun `published SRT home file can be picked opened and copied by its guest name`() {
        val home = temp.newFolder("home", "Tester42")
        val repo = FileRepository(home, homePath = "/home/Tester42")
        val middle = temp.newFolder("home.srt-links").resolve(".l2s.srt0001")
        val data = File("$middle.0001").apply { writeText("log") }
        Files.createSymbolicLink(middle.toPath(), data.toPath())
        Files.createSymbolicLink(home.resolve("final.txt").toPath(), middle.toPath())
        val path = "${repo.homePath}/final.txt"
        assertEquals(FileEntry(path, "final.txt", false, 3), repo.openEntry(path))
        assertEquals(repo.openEntry(path), repo.list(repo.homePath, setOf("txt")).entries.single())
        assertEquals("log", repo.resolve(path).readText())
        assertEquals("log", repo.resolve(repo.duplicate(path)).readText())
        repo.rename(path, "renamed.txt")
        assertEquals("log", repo.resolve("~/renamed.txt").readText())
        assertTrue(Files.isSymbolicLink(home.resolve("renamed.txt").toPath()))
    }
    @Test fun `deleting SRT home names updates the count and releases the last backing file`() {
        val target = temp.root.resolve("target")
        val runtime = target.resolve("debug/examples/home_links")
        val compile = ProcessBuilder(
            "cargo", "build", "--locked", "--manifest-path", "../../native/crates/spatial-runtime/Cargo.toml",
            "--features", "linux-fixture", "--example", "home_links", "--target-dir", target.path,
        )
        assertEquals(0, compile.inheritIO().start().waitFor())
        assertEquals(0, ProcessBuilder(runtime.path).directory(temp.root).inheritIO().start().waitFor())
        val home = temp.root.resolve("home")
        val repo = FileRepository(home, runtime = runtime)
        val final = home.resolve("final.txt")
        val middle = Files.readSymbolicLink(final.toPath())
        assertEquals("0002", Files.readSymbolicLink(middle).toString().takeLast(4))
        repo.delete("/home/sub")
        assertEquals("0001", Files.readSymbolicLink(middle).toString().takeLast(4))
        assertTrue(repo.resolve("/home/final.txt").isFile)
        repo.delete("/home/final.txt")
        assertFalse(Files.isSymbolicLink(final.toPath()))
        assertTrue(temp.root.resolve("home.srt-links").list()!!.isEmpty())
    }
    @Test fun `SRT backing store is not a mount and other symlinks cannot redirect it`() {
        val home = temp.newFolder("home", "Tester42")
        val shared = temp.newFolder("shared")
        val repo = FileRepository(home, listOf(shared), "/home/Tester42")
        val middle = temp.newFolder("home.srt-links").resolve(".l2s.srt0001")
        val data = File("$middle.0001")
        val outside = temp.newFile("outside")
        Files.createSymbolicLink(middle.toPath(), data.toPath())
        Files.createSymbolicLink(data.toPath(), outside.toPath())
        Files.createSymbolicLink(home.resolve("alias").toPath(), middle.toPath())
        assertThrows(IllegalArgumentException::class.java) { repo.openEntry("~/alias") }
        Files.delete(middle.toPath())
        val other = temp.newFile("home.srt-links/1234")
        Files.createSymbolicLink(middle.toPath(), other.toPath())
        assertThrows(IllegalArgumentException::class.java) { repo.openEntry("~/alias") }
        Files.delete(middle.toPath())
        Files.createSymbolicLink(middle.toPath(), data.toPath())
        Files.delete(data.toPath())
        data.writeText("log")
        Files.createSymbolicLink(home.resolve("direct").toPath(), data.toPath())
        Files.createSymbolicLink(shared.resolve("external").toPath(), middle.toPath())
        for (path in listOf("~/direct", "/mnt/shared/external", data.path, middle.path))
            assertThrows(IllegalArgumentException::class.java) { repo.openEntry(path) }
        repo.delete("~/direct")
        assertThrows(IllegalArgumentException::class.java) { repo.transfer("~/alias", "/mnt/shared", true) }
        val copy = repo.resolve(repo.transfer("~/alias", "/mnt/shared", false))
        assertFalse(Files.isSymbolicLink(copy.toPath()))
        assertEquals("log", copy.readText())
        assertEquals("log", data.readText())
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
        repo.transfer("${repo.homePath}/source", "${repo.homePath}/destination", false)
        assertEquals("fixture", File(home, "destination/source - Copy/a.txt").readText())
        assertThrows(IllegalArgumentException::class.java) { repo.transfer("${repo.homePath}/source", "${repo.homePath}/source", false) }
        repo.rename("${repo.homePath}/destination/source", "renamed")
        repo.transfer("${repo.homePath}/destination/renamed/a.txt", repo.homePath, true)
        assertFalse(File(home, "destination/renamed/a.txt").exists()); assertEquals("fixture", File(home, "a.txt").readText())
        repo.delete("${repo.homePath}/destination"); assertFalse(File(home, "destination").exists())
        assertThrows(IllegalArgumentException::class.java) { repo.delete(repo.homePath) }
        assertThrows(IllegalArgumentException::class.java) { repo.rename(repo.homePath, "other") }
        assertEquals("fixture", File(home, "source/a.txt").readText())
    }
    @Test fun `recursive deletion unlinks descendants while copy refuses linked descendants`() {
        val (repo, home) = repository(); val outside = temp.newFolder()
        File(home, "folder").mkdir(); File(home, "folder/keep").writeText("fixture")
        Files.createSymbolicLink(File(home, "folder/link").toPath(), outside.toPath())
        File(outside, "keep").writeText("outside")
        File(home, "out").mkdir()
        assertThrows(IllegalArgumentException::class.java) { repo.transfer("${repo.homePath}/folder", "${repo.homePath}/out", false) }
        assertTrue(File(home, "out").list()!!.isEmpty())
        repo.delete("${repo.homePath}/folder")
        assertFalse(File(home, "folder").exists())
        assertEquals("outside", File(outside, "keep").readText())
    }
    @Test fun `paste collisions keep both directory trees and increment sibling copy names`() {
        val (repo, home) = repository()
        File(home, "folder/child").apply { parentFile.mkdirs(); writeText("source") }
        repeat(2) { repo.transfer("${repo.homePath}/folder", repo.homePath, false) }
        for (name in listOf("folder", "folder - Copy", "folder - Copy (2)"))
            assertEquals("source", File(home, "$name/child").readText())
        File(home, "destination/folder/keep").apply { parentFile.mkdirs(); writeText("existing") }
        repo.transfer("${repo.homePath}/folder", "${repo.homePath}/destination", false)
        assertEquals("existing", File(home, "destination/folder/keep").readText())
        assertFalse(File(home, "destination/folder/child").exists())
        assertEquals("source", File(home, "destination/folder - Copy/child").readText())
        assertThrows(IllegalArgumentException::class.java) { repo.transfer("${repo.homePath}/folder", "${repo.homePath}/destination", true) }
        assertTrue(File(home, "folder/child").exists())
    }
    @Test fun `file paste preserves extensions hidden names and foreign collision entries`() {
        val (repo, home) = repository()
        File(home, "file.txt").writeText("source")
        File(home, "file - Copy.txt").mkdir()
        Files.createSymbolicLink(File(home, "file - Copy (2).txt").toPath(), File(home, "absent").toPath())
        repo.transfer("${repo.homePath}/file.txt", repo.homePath, false)
        assertEquals("source", File(home, "file - Copy (3).txt").readText())
        assertTrue(Files.isSymbolicLink(File(home, "file - Copy (2).txt").toPath()))
        File(home, ".hidden").writeText("hidden")
        repo.transfer("${repo.homePath}/.hidden", repo.homePath, false)
        assertEquals("hidden", File(home, ".hidden - Copy").readText())
        File(home, "target").mkdir()
        Files.createSymbolicLink(File(home, "target/file.txt").toPath(), File(home, "absent").toPath())
        repo.transfer("${repo.homePath}/file.txt", "${repo.homePath}/target", false)
        assertEquals("source", File(home, "target/file - Copy.txt").readText())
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
