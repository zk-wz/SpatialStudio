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
            assertEquals(900f, model.state.value.widthDp)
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
