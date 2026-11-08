package com.zkwz.spatialstudio.windowhost

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.zkwz.spatialstudio.runtime.api.Ids
import com.zkwz.spatialstudio.translation.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TranslationSessionsTest {
    private fun sessions(): TranslationSessions = TranslationSessions(object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST") override fun <T : ViewModel> create(modelClass: Class<T>): T = TranslationViewModel(object : TranslationBackend {
            override suspend fun recognize(bitmap: Bitmap) = ""
            override suspend fun translate(provider: TranslationProvider, text: String, direction: TranslationDirection): String { delay(100); return "result" }
        }, MutableStateFlow(TranslationPreferences(providers = setOf(TranslationProvider.BING)))) as T
    })
    @Test fun detachTransfersStateAndInFlightRequestWithoutRestartingIt() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val sessions = sessions(); val source = Ids.newWindowId(); val detached = Ids.newWindowId()
            val model = sessions.model(source)
            runCurrent(); model.open(); model.edit("fixture"); model.translate(); runCurrent()
            sessions.transfer(source, detached)
            assertSame(model, sessions.model(detached))
            sessions.close(source)
            advanceUntilIdle()
            assertTrue(model.state.value.visible)
            assertEquals("fixture", model.state.value.text)
            assertEquals(TranslationResult.Text("result"), model.state.value.results[TranslationProvider.BING])
            val newSource = sessions.model(source)
            assertNotSame(model, newSource)
            sessions.close(source); sessions.close(detached)
            assertFalse(model.state.value.visible)
        } finally { Dispatchers.resetMain() }
    }
    @Test fun detachedAndClosedModelCannotStayOwnedByTheSourceCache() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val sessions = sessions(); val source = Ids.newWindowId(); val detached = Ids.newWindowId()
            val endpoint = Any()
            val cached = sessions.model(source, endpoint)
            runCurrent(); cached.open()
            sessions.transfer(source, detached)
            assertFalse(sessions.owns(source, cached))
            assertTrue(sessions.owns(detached, cached))
            val sourceModel = sessions.model(source, endpoint)
            assertNotSame(cached, sourceModel)
            sessions.close(detached)
            assertFalse(sessions.owns(detached, cached))
            sourceModel.open()
            assertTrue(sourceModel.state.value.visible)
            assertSame(sourceModel, sessions.model(source))
            sessions.release(source, endpoint)
        } finally { Dispatchers.resetMain() }
    }
    @Test fun existingLookupNeverCreatesAStoreAndShowKeepsRetainedContent() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val sessions = sessions(); val source = Ids.newWindowId(); val detached = Ids.newWindowId()
            assertNull(sessions.existing(source))
            val model = sessions.model(source)
            runCurrent(); model.open(); model.edit("kept"); model.resize(400f, 500f)
            assertSame(model, sessions.existing(source))
            sessions.transfer(source, detached)
            assertNull(sessions.existing(source))
            assertSame(model, sessions.existing(detached))
            model.show()
            assertTrue(model.state.value.visible)
            assertEquals("kept", model.state.value.text)
            assertEquals(400f, model.state.value.widthDp)
            assertEquals(500f, model.state.value.heightDp)
            sessions.close(detached)
        } finally { Dispatchers.resetMain() }
    }
    @Test fun oldActivityCannotReleaseReplacementOwnerAndCloseCancelsPendingWork() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val sessions = sessions(); val id = Ids.newWindowId(); val old = Any(); val current = Any()
            val model = sessions.model(id, old)
            runCurrent(); model.open(); model.edit("fixture"); model.translate(); runCurrent()
            assertSame(model, sessions.model(id, current))
            sessions.release(id, old)
            assertTrue(model.state.value.visible)
            sessions.release(id, current)
            advanceUntilIdle()
            assertFalse(model.state.value.visible)
            assertTrue(model.state.value.results.isEmpty())
        } finally { Dispatchers.resetMain() }
    }
}
