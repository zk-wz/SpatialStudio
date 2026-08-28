package com.zkwz.spatialstudio.supervisor

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UserApplicationAudioPolicyTest {
    @Test
    fun `application starts only after shared audio is ready`() = runBlocking {
        val calls = mutableListOf<String>()

        val result = launchWithRequiredAudio(
            ensureAudio = {
                calls += "audio"
                true
            },
            launch = {
                calls += "application"
                "launch-id"
            },
        )

        assertEquals("launch-id", result)
        assertEquals(listOf("audio", "application"), calls)
    }

    @Test
    fun `application is refused when shared audio cannot start`() = runBlocking {
        val calls = mutableListOf<String>()

        val result = launchWithRequiredAudio<String>(
            ensureAudio = {
                calls += "audio"
                false
            },
            launch = {
                calls += "application"
                "launch-id"
            },
        )

        assertNull(result)
        assertEquals(listOf("audio"), calls)
    }
}
