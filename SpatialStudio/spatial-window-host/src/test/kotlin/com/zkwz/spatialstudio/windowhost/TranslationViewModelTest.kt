package com.zkwz.spatialstudio.windowhost

import android.graphics.Bitmap
import com.zkwz.spatialstudio.translation.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TranslationViewModelTest {
    @Test fun explicitOperationsRequestFocusOnceAndNeverDuringSourceReadOrCapture() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val model = TranslationViewModel(Backend(), MutableStateFlow(TranslationPreferences()))
            runCurrent(); model.open()
            val first = model.state.value.inputFocusRequest
            assertTrue(first > 0)
            model.edit("draft"); model.resize(400f, 500f)
            assertEquals(first, model.state.value.inputFocusRequest)
            model.open()
            assertTrue(model.state.value.inputFocusRequest > first)
            model.selection { delay(100); "selected" }
            runCurrent()
            assertEquals(0L, model.state.value.inputFocusRequest)
            advanceUntilIdle()
            assertTrue(model.state.value.inputFocusRequest > first)
            model.prepareCapture(true)
            assertEquals(0L, model.state.value.inputFocusRequest)
            model.close(); model.open()
            assertTrue(model.state.value.inputFocusRequest > first)
            model.close()
        } finally { Dispatchers.resetMain() }
    }
    @Test fun repeatedShortcutsReplaceContentWithoutResettingGeometryOrLanguages() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val settings = MutableStateFlow(TranslationPreferences(defaultSource = TranslationLanguage.JAPANESE, defaultTarget = TranslationLanguage.FRENCH))
            val model = TranslationViewModel(Backend(), settings)
            runCurrent(); model.open()
            assertEquals(TranslationLanguage.JAPANESE, model.state.value.source)
            assertEquals(TranslationLanguage.FRENCH, model.state.value.target)
            model.resize(407f, 603f)
            model.languages(TranslationLanguage.KOREAN, TranslationLanguage.GERMAN)
            model.edit("old"); model.translate(); runCurrent()
            model.open()
            fun retained() {
                assertTrue(model.state.value.visible)
                assertEquals(407f, model.state.value.widthDp)
                assertEquals(603f, model.state.value.heightDp)
                assertEquals(TranslationLanguage.KOREAN, model.state.value.source)
                assertEquals(TranslationLanguage.GERMAN, model.state.value.target)
            }
            retained()
            assertTrue(model.state.value.text.isEmpty())
            assertTrue(model.state.value.results.isEmpty())
            assertTrue(model.state.value.expanded.isEmpty())
            model.selection { delay(100); "new" }
            runCurrent(); retained(); assertTrue(model.state.value.text.isEmpty())
            advanceUntilIdle(); retained()
            assertEquals("new", model.state.value.text)
            assertEquals(TranslationResult.Text("translated:new"), model.state.value.results[TranslationProvider.BING])
            model.prepareCapture(true); retained()
            assertTrue(model.state.value.text.isEmpty())
            assertTrue(model.state.value.results.isEmpty())
            assertTrue(model.state.value.ocrOnly)
            settings.value = settings.value.copy(defaultTarget = TranslationLanguage.SPANISH)
            runCurrent(); retained()
            model.close(); model.open()
            assertEquals(320f, model.state.value.widthDp)
            assertNull(model.state.value.heightDp)
            assertEquals(TranslationLanguage.SPANISH, model.state.value.target)
            model.close()
        } finally { Dispatchers.resetMain() }
    }

    @Test fun selectionReadsSourceBeforeShowingANewTargetAndDoesNotFlashAnExistingTarget() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val model = TranslationViewModel(Backend(), MutableStateFlow(TranslationPreferences()))
            runCurrent()
            model.selection { delay(100); null }
            runCurrent(); assertFalse(model.state.value.visible)
            advanceUntilIdle(); assertTrue(model.state.value.visible)
            assertNull(model.state.value.failure)
            assertTrue(model.state.value.text.isEmpty())
            model.selection { delay(100); null }
            runCurrent(); assertTrue(model.state.value.visible)
            model.close(); advanceUntilIdle(); assertFalse(model.state.value.visible)
        } finally { Dispatchers.resetMain() }
    }

    @Test fun inputShortcutAndToolbarToggleTheSamePanelAndFreshPanelsStartCollapsed() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val model = TranslationViewModel(Backend(), MutableStateFlow(TranslationPreferences()))
            runCurrent()
            model.togglePanel()
            assertTrue(model.state.value.visible)
            assertEquals(320f, model.state.value.widthDp)
            assertTrue(model.state.value.expanded.isEmpty())
            model.toggle(TranslationProvider.BING)
            model.togglePanel()
            assertFalse(model.state.value.visible)
            model.togglePanel()
            assertTrue(model.state.value.expanded.isEmpty())
            model.close()
        } finally { Dispatchers.resetMain() }
    }
    @Test fun togglingClosedCancelsAnUnfinishedSelectionAndDoesNotReopenLater() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val model = TranslationViewModel(Backend(), MutableStateFlow(TranslationPreferences()))
            runCurrent(); model.togglePanel()
            model.selection { delay(100); "late result" }
            runCurrent()
            model.togglePanel()
            advanceUntilIdle()
            assertFalse(model.state.value.visible)
            assertTrue(model.state.value.text.isEmpty())
            assertTrue(model.state.value.results.isEmpty())
            model.togglePanel()
            assertTrue(model.state.value.visible)
            assertTrue(model.state.value.text.isEmpty())
            model.close()
        } finally { Dispatchers.resetMain() }
    }

    private class Backend : TranslationBackend {
        val requests = mutableListOf<Pair<TranslationProvider, String>>()
        override suspend fun recognize(bitmap: Bitmap) = ""
        override suspend fun translate(provider: TranslationProvider, text: String, direction: TranslationDirection): String {
            requests += provider to text
            delay(if (text == "old") 500 else 20)
            if (provider == TranslationProvider.DEEPSEEK) throw TranslationException(TranslationFailure.KEY_REQUIRED)
            return "translated:$text"
        }
    }
    @Test fun providerFailureDoesNotBlockOtherResultsAndEditingInvalidatesOldRequests() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val backend = Backend()
            val preferences = MutableStateFlow(TranslationPreferences())
            val model = TranslationViewModel(backend, preferences)
            model.open(); model.edit("old"); model.translate(); runCurrent()
            model.edit("new"); model.translate(); advanceUntilIdle()
            assertEquals(TranslationResult.Text("translated:new"), model.state.value.results[TranslationProvider.BING])
            assertEquals(TranslationResult.Text("translated:new"), model.state.value.results[TranslationProvider.GOOGLE])
            assertEquals(TranslationResult.Failed(TranslationFailure.KEY_REQUIRED), model.state.value.results[TranslationProvider.DEEPSEEK])
            model.close()
            assertFalse(model.state.value.visible)
            assertTrue(model.state.value.results.isEmpty())
        } finally { Dispatchers.resetMain() }
    }
    @Test fun onlyExplicitInputSendsTextAndDisableClosesThePanel() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val backend = Backend()
            val preferences = MutableStateFlow(TranslationPreferences(providers = setOf(TranslationProvider.BING)))
            val model = TranslationViewModel(backend, preferences)
            runCurrent(); model.open(); model.edit("hello"); advanceUntilIdle()
            assertTrue(backend.requests.isEmpty())
            model.translate(); advanceUntilIdle()
            assertEquals(listOf(TranslationProvider.BING to "hello"), backend.requests)
            preferences.value = preferences.value.copy(enabled = false); runCurrent()
            assertFalse(model.state.value.visible)
            model.close()
        } finally { Dispatchers.resetMain() }
    }
    @Test fun lateSelectionCannotReopenClosedPanel() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val backend = Backend()
            val model = TranslationViewModel(backend, MutableStateFlow(TranslationPreferences()))
            runCurrent()
            model.selection { delay(100); "selected" }; runCurrent()
            model.close(); advanceUntilIdle()
            assertFalse(model.state.value.visible)
            assertTrue(backend.requests.isEmpty())
            model.open()
            assertEquals(TranslationLanguage.AUTO, model.state.value.source)
            assertTrue(model.state.value.text.isEmpty())
            model.resize(2000f, 50f)
            assertEquals(450f, model.state.value.widthDp)
            assertEquals(240f, model.state.value.heightDp)
            model.close()
        } finally { Dispatchers.resetMain() }
    }
    @Test fun ocrOnlyExpandsAndRequestsOneProviderAndCachesCompletedResult() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val backend = Backend()
            val model = TranslationViewModel(backend, MutableStateFlow(TranslationPreferences()))
            runCurrent(); model.open(onlyRecognize = true); model.edit("recognized")
            advanceUntilIdle()
            assertTrue(model.state.value.ocrOnly)
            assertTrue(model.state.value.expanded.isEmpty())
            assertTrue(backend.requests.isEmpty())
            model.toggle(TranslationProvider.BING); advanceUntilIdle()
            assertEquals(listOf(TranslationProvider.BING to "recognized"), backend.requests)
            assertEquals(setOf(TranslationProvider.BING), model.state.value.expanded)
            assertEquals(setOf(TranslationProvider.BING), model.state.value.results.keys)
            model.toggle(TranslationProvider.BING); model.toggle(TranslationProvider.BING); advanceUntilIdle()
            assertEquals(1, backend.requests.size)
            model.translate(); advanceUntilIdle()
            assertFalse(model.state.value.ocrOnly)
            assertEquals(TranslationProvider.entries.toSet(), model.state.value.expanded)
            model.close()
        } finally { Dispatchers.resetMain() }
    }
    @Test fun collapsingPendingProviderCancelsItWithoutBlockingOtherProviders() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val backend = Backend()
            val model = TranslationViewModel(backend, MutableStateFlow(TranslationPreferences()))
            runCurrent(); model.open(); model.edit("old"); model.translate(); runCurrent()
            model.toggle(TranslationProvider.GOOGLE); advanceUntilIdle()
            assertFalse(TranslationProvider.GOOGLE in model.state.value.results)
            assertEquals(TranslationResult.Text("translated:old"), model.state.value.results[TranslationProvider.BING])
            model.toggle(TranslationProvider.GOOGLE); advanceUntilIdle()
            assertEquals(TranslationResult.Text("translated:old"), model.state.value.results[TranslationProvider.GOOGLE])
            model.close()
        } finally { Dispatchers.resetMain() }
    }
}
