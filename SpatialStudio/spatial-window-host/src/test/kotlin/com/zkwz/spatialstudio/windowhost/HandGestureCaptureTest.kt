package com.zkwz.spatialstudio.windowhost

import java.util.zip.GZIPInputStream
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class HandGestureCaptureTest {
    @Test fun allDirectionsPreserveFullJointsContinuousMotionAndCueBoundariesWithoutModelScores() {
        val joints = (0 until 26).map { HandJointRecording("joint-$it", HandMotionPoint(it * .01f, .2f, -.1f), listOf(0f, 0f, 0f, 1f)) }
        // Shape changes while positions continue moving; no synthetic stationary/open interval.
        val frames = (0 until 8).map { i -> GestureMotionFrame(1_950_000_000L + i * 20_000_000L,
            1_945_000_000L + i * 20_000_000L, HandMotionPoint(i * .03f, .5f + i * .02f, -.4f),
            HandMotionPoint(1f, 0f, 0f), 65f, HandPinchEvidence(.8f - i * .1f, .3f + i * .1f, .4f + i * .07f),
            HandMotionPoint(.1f, -.4f, -.3f), joints) }
        for (direction in GestureDirection.entries) {
            val case = GestureRecordedCase("continuous-$direction", direction, 2_000_000_000L, 5_000_000_000L, frames)
            val encoded = GestureProfileCodec.caseJson(case)
            assertEquals(case, GestureProfileCodec.readCase(JSONObject(encoded.toString())))
            assertEquals("RIGHT", encoded.getString("hand"))
            assertEquals(HandGestureCapture.PROTOCOL, encoded.getString("protocol"))
            assertFalse(encoded.getBoolean("target_model_available"))
            assertTrue(encoded.isNull("model_id"))
            assertFalse(encoded.has("recorded_model"))
        }
    }
    @Test fun recordedModelAndManipulationRemainAttachedToTheirActualCapture() {
        val frame = GestureMotionFrame(25L,20L,HandMotionPoint(.1f,.2f,-.3f),HandMotionPoint(1f,0f,0f),
            60f,HandPinchEvidence(.8f,.3f,.5f),null,null,manipulation=true)
        val value=GestureRecordedCase("trained",GestureDirection.RIGHT,10L,50L,listOf(frame),RightGestureWeights.ID)
        val json=GestureProfileCodec.caseJson(value)
        assertTrue(json.getBoolean("target_model_available"))
        assertEquals(value,GestureProfileCodec.readCase(json))
        assertTrue(GestureProfileCodec.readCase(json).frames.single().manipulation)
    }
    @Test fun missingTrackingAndShapeStayUnknownAcrossStorage() {
        val frame = GestureMotionFrame(25L, 20L, null, null, null, null, null, null)
        val original = GestureRecordedCase("missing", GestureDirection.DOWN, 10L, 50L, listOf(frame))
        val decoded = GestureProfileCodec.readCase(GestureProfileCodec.caseJson(original))
        assertNull(decoded.frames.single().point)
        assertNull(decoded.frames.single().pinch?.fingerExtension)
        assertNull(decoded.frames.single().joints)
        assertEquals(25L, decoded.frames.single().observedNs)
    }

    @Test fun compactArchiveRoundTripKeepsMotionAndModelFeatures() {
        val fingers = GestureFingerExtensions(.45f, .55f, -1f, .85f)
        val frame = GestureMotionFrame(25L, 20L, HandMotionPoint(.1f, .2f, -.3f), HandMotionPoint(1f, 0f, 0f),
            60f, HandPinchEvidence(.8f, .3f), HandMotionPoint(.4f, .1f, -.5f), null, true, fingers)
        val original = GestureRecordedCase("compact", GestureDirection.DOWN, 10L, 50L, listOf(frame), RightGestureWeights.ID)
        val json = GZIPInputStream(GestureProfileCodec.compress(original).inputStream()).bufferedReader().use { it.readText() }
        val decoded = GestureProfileCodec.readCase(JSONObject(json))
        assertEquals(original, decoded)
        assertArrayEquals(fingers.toArray(), RightGestureFeatures.fingerShape(decoded.frames.single()), 0f)
    }
}
