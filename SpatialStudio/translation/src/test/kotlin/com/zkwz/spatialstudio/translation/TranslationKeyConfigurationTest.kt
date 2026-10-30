package com.zkwz.spatialstudio.translation

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class TranslationKeyConfigurationTest {
    @Test fun successfulValidationSavesAndReloadsOnlyMaskedPreview() = runTest {
        var stored: String? = null
        val calls = mutableListOf<String>()
        val value = "sk-example-secret-9876"
        val configuration = TranslationKeyConfiguration({ stored }, { calls += "write"; stored = it }, { calls += "validate" })
        assertTrue(configuration.verifyAndSave(value))
        assertEquals(listOf("validate", "write"), calls)
        assertEquals("sk-e********9876", configuration.state.value.preview)
        assertFalse(configuration.state.value.toString().contains(value))
        val reopened = TranslationKeyConfiguration({ stored }, { stored = it }, {})
        reopened.load()
        assertEquals(configuration.state.value.preview, reopened.state.value.preview)
    }

    @Test fun failedAuthenticationKeepsSavedKeyAndPreview() = runTest {
        var stored = "sk-original-secret-1234"
        val configuration = TranslationKeyConfiguration({ stored }, { stored = it }, { throw TranslationException(TranslationFailure.AUTH) })
        configuration.load()
        assertFalse(configuration.verifyAndSave("sk-invalid-secret-9999"))
        assertEquals("sk-original-secret-1234", stored)
        assertEquals("sk-o********1234", configuration.state.value.preview)
        assertEquals(TranslationFailure.AUTH, configuration.state.value.failure)
        assertFalse(configuration.state.value.checking)
    }

    @Test fun maskedPreviewAndInvalidHeadersAreNeverSentAsCredentials() = runTest {
        var requests = 0
        val configuration = TranslationKeyConfiguration({ null }, { fail("unexpected save") }, { requests++ })
        for (value in listOf("", "sk-e********9876", "key\nheader", "key with space", "x".repeat(513))) {
            assertFalse(configuration.verifyAndSave(value))
        }
        assertEquals(0, requests)
        assertEquals("********", TranslationKeyConfiguration.mask("short"))
        assertEquals("", TranslationKeyConfiguration.mask(""))
    }

    @Test fun onlyOneValidationRunsAndReloadWaitsForIt() = runTest {
        val pending = CompletableDeferred<Unit>()
        var stored: String? = null
        var requests = 0
        val configuration = TranslationKeyConfiguration({ stored }, { stored = it }, { requests++; pending.await() })
        val first = launch { assertTrue(configuration.verifyAndSave("sk-first-secret-1111")) }
        runCurrent()
        assertTrue(configuration.state.value.checking)
        assertFalse(configuration.verifyAndSave("sk-second-secret-2222"))
        val reload = launch { configuration.load() }
        pending.complete(Unit)
        first.join(); reload.join()
        assertEquals(1, requests)
        assertEquals("sk-f********1111", configuration.state.value.preview)
    }
}
