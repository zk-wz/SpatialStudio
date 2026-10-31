package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.files.FileRepository
import kotlinx.coroutines.test.*
import kotlinx.coroutines.delay
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class FileBrowserModelTest {
    @get:Rule val temp = TemporaryFolder()
    @Test fun `loading publishes an immutable directory snapshot`() = runTest {
        val home = temp.newFolder(); File(home, "a.png").writeBytes(byteArrayOf(1))
        val repo = FileRepository(home); val model = FileBrowserModel(repo, this, StandardTestDispatcher(testScheduler))
        model.load(repo.homePath, null, false)
        assertTrue(model.state.value.loading); advanceUntilIdle()
        assertEquals("a.png", model.state.value.listing!!.entries.single().name)
        assertFalse(model.state.value.failed)
    }
    @Test fun `new navigation retires a pending old listing`() = runTest {
        val home = temp.newFolder(); File(home, "a").mkdir()
        val repo = FileRepository(home); val model = FileBrowserModel(repo, this, StandardTestDispatcher(testScheduler))
        model.load(repo.homePath, null, false); model.load("${repo.homePath}/a", null, false); advanceUntilIdle()
        assertTrue(model.state.value.listing!!.entries.isEmpty())
    }
    @Test fun `bad directory produces a visible retryable error`() = runTest {
        val repo = FileRepository(temp.newFolder()); val model = FileBrowserModel(repo, this, StandardTestDispatcher(testScheduler))
        model.load("/unavailable", null, false); advanceUntilIdle(); assertTrue(model.state.value.failed)
        model.load(repo.homePath, null, false); advanceUntilIdle(); assertFalse(model.state.value.failed)
    }
    @Test fun `file type and hidden choices control the shared listing`() = runTest {
        val home = temp.newFolder(); File(home, ".hidden.png").writeBytes(byteArrayOf(1)); File(home, "video.mp4").writeBytes(byteArrayOf(1))
        val repo = FileRepository(home); val model = FileBrowserModel(repo, this, StandardTestDispatcher(testScheduler))
        model.load(repo.homePath, setOf("png"), false); advanceUntilIdle(); assertTrue(model.state.value.listing!!.entries.isEmpty())
        model.load(repo.homePath, setOf("png"), true); advanceUntilIdle(); assertEquals(".hidden.png", model.state.value.listing!!.entries.single().name)
        model.close()
    }
    @Test fun `fast navigation retains the prior list without flashing a loading hint`() = runTest {
        val home = temp.newFolder(); File(home, "child").mkdir()
        val repo = FileRepository(home)
        val model = FileBrowserModel(repo, this, readListing = { path, extensions, hidden ->
            delay(100); repo.list(path, extensions, hidden)
        })
        model.load(repo.homePath, null, false); advanceUntilIdle()
        val previous = model.state.value.listing
        model.load("${repo.homePath}/child", null, false)
        assertSame(previous, model.state.value.listing)
        assertEquals(repo.homePath, model.state.value.listingPath)
        assertFalse(model.state.value.showLoading)
        advanceTimeBy(100); runCurrent()
        assertFalse(model.state.value.loading)
        assertFalse(model.state.value.showLoading)
        assertTrue(model.state.value.listing!!.entries.isEmpty())
        assertEquals("${repo.homePath}/child", model.state.value.listingPath)
        model.load(repo.homePath, null, false)
        assertEquals("${repo.homePath}/child", model.state.value.listingPath)
        advanceTimeBy(100); runCurrent()
        assertEquals(repo.homePath, model.state.value.listingPath)
    }
    @Test fun `only a still pending read shows a hint after two seconds`() = runTest {
        val repo = FileRepository(temp.newFolder())
        val model = FileBrowserModel(repo, this, readListing = { path, extensions, hidden ->
            delay(3000); repo.list(path, extensions, hidden)
        })
        model.load(repo.homePath, null, false)
        advanceTimeBy(1999); runCurrent(); assertFalse(model.state.value.showLoading)
        advanceTimeBy(1); runCurrent(); assertTrue(model.state.value.showLoading)
        advanceTimeBy(1000); runCurrent()
        assertFalse(model.state.value.loading); assertFalse(model.state.value.showLoading)
    }
    @Test fun `new navigation cancels the old loading timer and stale results`() = runTest {
        val home = temp.newFolder(); File(home, "child").mkdir()
        val repo = FileRepository(home)
        val model = FileBrowserModel(repo, this, readListing = { path, extensions, hidden ->
            delay(if (path == repo.homePath) 3000 else 100)
            repo.list(path, extensions, hidden)
        })
        model.load(repo.homePath, null, false); advanceTimeBy(1900)
        model.load("${repo.homePath}/child", null, false); advanceUntilIdle()
        assertEquals("${repo.homePath}/child", model.state.value.path)
        assertFalse(model.state.value.showLoading); assertFalse(model.state.value.loading)
    }
}
