@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package com.zkwz.spatialstudio.translation

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.zkwz.spatialstudio.windowhost.TranslationViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** No windows, network or user credentials: verify OCR/submit/cancellation with owned image fixtures. */
@RunWith(AndroidJUnit4::class)
class TranslationImageModelDeviceTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private fun main(block: () -> Unit) = instrumentation.runOnMainSync(block)
    private fun await(label: String, check: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 5000
        while (SystemClock.uptimeMillis() < end) {
            var ready = false
            main { ready = check() }
            if (ready) return
            Thread.sleep(20)
        }
        fail(label)
    }
    private class Backend : TranslationBackend {
        val recognized = CompletableDeferred<String>()
        val finished = CompletableDeferred<Unit>()
        val requests = mutableListOf<String>()
        var ignoreCancellation = false
        override suspend fun recognize(bitmap: Bitmap): String = try {
            if (ignoreCancellation) withContext(NonCancellable) { recognized.await() } else recognized.await()
        } finally { bitmap.recycle(); finished.complete(Unit) }
        override suspend fun translate(provider: TranslationProvider, text: String, direction: TranslationDirection): String {
            requests += text
            return "fixture result"
        }
    }
    private fun createModel(store: ViewModelStore, backend: Backend): TranslationViewModel {
        val value = TranslationViewModel(backend, MutableStateFlow(TranslationPreferences(providers = setOf(TranslationProvider.BING))))
        store.put("image-fixture", value)
        return value
    }
    @Test fun pasteRecognizesImmediatelyAndOnlyEnterSendsRecognizedText() {
        val backend = Backend(); val store = ViewModelStore()
        lateinit var model: TranslationViewModel
        try {
            main {
                model = createModel(store, backend)
                model.open()
                model.pasteClipboard { Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888) }
            }
            await("paste starts OCR") { model.state.value.recognizing && model.state.value.image != null }
            main { model.submit(); assertTrue(model.state.value.recognizing); assertTrue(backend.requests.isEmpty()) }
            main { backend.recognized.complete("fixture text") }
            await("recognized text waits for Enter") { !model.state.value.recognizing && model.state.value.text == "fixture text" }
            main {
                assertTrue(model.state.value.ocrOnly); assertTrue(backend.requests.isEmpty())
                model.clearImage()
                assertNull(model.state.value.image); assertEquals("fixture text", model.state.value.text)
                model.submit()
            }
            await("Enter sends the recognized text") { backend.requests == listOf("fixture text") }
        } finally { main { backend.recognized.complete(""); store.clear() } }
    }
    @Test fun emptyOcrKeepsItsSpecificMessageAndEnterNeverStartsTranslation() {
        val backend = Backend(); val store = ViewModelStore()
        lateinit var model: TranslationViewModel
        try {
            main {
                model = createModel(store, backend); model.open()
                model.pasteClipboard { Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888) }
            }
            await("OCR is active") { model.state.value.recognizing }
            main { backend.recognized.complete(" \n ") }
            await("empty OCR is distinguished from missing input") { model.state.value.failure?.name == "OCR_EMPTY" }
            main {
                repeat(2) { model.submit() }
                assertEquals("OCR_EMPTY", model.state.value.failure?.name)
                assertTrue(model.state.value.text.isEmpty()); assertTrue(model.state.value.ocrOnly)
                assertTrue(backend.requests.isEmpty()); assertTrue(model.state.value.results.isEmpty())
                model.clearImage(); assertNull(model.state.value.failure); assertNull(model.state.value.image)
            }
        } finally { main { backend.recognized.complete(""); store.clear() } }
    }
    @Test fun removingAnImageRejectsLateOcrCompletion() {
        val backend = Backend().apply { ignoreCancellation = true }; val store = ViewModelStore()
        lateinit var model: TranslationViewModel
        try {
            main {
                model = createModel(store, backend); model.open()
                model.pasteClipboard { Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888) }
            }
            await("OCR is active") { model.state.value.recognizing && model.state.value.image != null }
            main { model.clearImage(); backend.recognized.complete("late text") }
            await("late OCR has completed after removal") { backend.finished.isCompleted }
            instrumentation.waitForIdleSync()
            main {
                assertNull(model.state.value.image); assertFalse(model.state.value.recognizing)
                assertTrue(model.state.value.text.isEmpty()); assertTrue(backend.requests.isEmpty())
            }
        } finally { main { backend.recognized.complete(""); store.clear() } }
    }
}
