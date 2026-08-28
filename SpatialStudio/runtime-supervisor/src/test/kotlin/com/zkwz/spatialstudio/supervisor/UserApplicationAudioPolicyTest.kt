package com.zkwz.spatialstudio.supervisor

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class UserApplicationAudioPolicyTest {
    @Test
    fun `application starts after shared audio attempt`() = runBlocking {
        val calls = mutableListOf<String>()

        val result = launchAfterAudioStartAttempt(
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
    fun `application still starts when shared audio cannot start`() = runBlocking {
        val calls = mutableListOf<String>()

        val result = launchAfterAudioStartAttempt(
            ensureAudio = {
                calls += "audio"
                false
            },
            onAudioUnavailable = { calls += "degraded" },
            launch = {
                calls += "application"
                "launch-id"
            },
        )

        assertEquals("launch-id", result)
        assertEquals(listOf("audio", "degraded", "application"), calls)
    }
}
