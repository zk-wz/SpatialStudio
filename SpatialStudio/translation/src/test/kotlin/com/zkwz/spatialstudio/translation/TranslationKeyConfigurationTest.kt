package com.zkwz.spatialstudio.translation

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class TranslationKeyConfigurationTest {
    @Test fun editsAreStoredWithoutAuthenticationAndOnlyPreviewIsPublished() = runTest {
        var stored: String? = null
        val value = "not valid header\n9876"
        val configuration = TranslationKeyConfiguration({ stored }, { stored = it })
        assertTrue(configuration.save(value))
        assertEquals(value, stored)
        assertEquals("not ********9876", configuration.state.value.preview)
        assertFalse(configuration.state.value.toString().contains(value))
        val reopened = TranslationKeyConfiguration({ stored }, { stored = it })
        reopened.load()
        assertEquals(configuration.state.value.preview, reopened.state.value.preview)
        assertEquals(TranslationFailure.AUTH, TranslationKeyConfiguration.failureForTranslation(value))
    }

    @Test fun failedPersistenceKeepsPreviousKeyAndPreview() = runTest {
        val stored = "sk-original-secret-1234"
        val configuration = TranslationKeyConfiguration({ stored }, { throw java.io.IOException() })
        configuration.load()
        assertFalse(configuration.save("new value"))
        assertEquals("sk-o********1234", configuration.state.value.preview)
        assertEquals(TranslationFailure.SERVICE, configuration.state.value.failure)
        assertFalse(configuration.state.value.saving)
    }

    @Test fun storageOnlyLimitsLengthAndValidationWaitsForTranslation() = runTest {
        var stored: String? = null
        val configuration = TranslationKeyConfiguration({ stored }, { stored = it })
        for (value in listOf("", "sk-e********9876", "key\nheader", "key with space")) {
            assertTrue(configuration.save(value))
            assertEquals(value, stored)
        }
        assertFalse(configuration.save("x".repeat(513)))
        assertEquals("key with space", stored)
        assertEquals(TranslationFailure.KEY_REQUIRED, TranslationKeyConfiguration.failureForTranslation(""))
        assertEquals(TranslationFailure.AUTH, TranslationKeyConfiguration.failureForTranslation("key with space"))
        assertEquals(TranslationFailure.AUTH, TranslationKeyConfiguration.failureForTranslation("sk-e********9876"))
        assertNull(TranslationKeyConfiguration.failureForTranslation("sk-example-secret-1234"))
        assertEquals("********", TranslationKeyConfiguration.mask("short"))
    }

    @Test fun pendingEditsAndReloadAreSerializedWithoutDroppingLaterInput() = runTest {
        val pending = CompletableDeferred<Unit>()
        var stored: String? = null
        val configuration = TranslationKeyConfiguration({ stored }, { if (it.contains("first")) pending.await(); stored = it })
        val first = launch { assertTrue(configuration.save("sk-first-secret-1111")) }
        runCurrent()
        assertTrue(configuration.state.value.saving)
        val second = launch { assertTrue(configuration.save("sk-second-secret-2222")) }
        val reload = launch { configuration.load() }
        pending.complete(Unit)
        first.join(); second.join(); reload.join()
        assertEquals("sk-second-secret-2222", stored)
        assertEquals("sk-s********2222", configuration.state.value.preview)
    }
}
