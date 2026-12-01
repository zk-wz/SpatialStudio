package com.zkwz.spatialstudio.settings

import com.zkwz.spatialstudio.windowhost.DesktopPreferences
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DesktopDistancePreferencesTest {
    @Test fun dragSnapDefaultsOnAndRoundTripsBothStates() {
        assertTrue(DesktopPreferencesCodec.decode(JSONObject(), emptyList()).value.snapFreeWindows)
        val previous = JSONObject("""{"shell.desktop":{"future":23}}""")
        assertTrue(DesktopPreferencesCodec.decode(previous, emptyList()).value.snapFreeWindows)
        for (enabled in listOf(true, false)) {
            val encoded = DesktopPreferencesCodec.encode(DesktopPreferences(snapFreeWindows = enabled), previous)
            val document = JSONObject().put("shell.desktop", encoded)
            assertEquals(enabled, DesktopPreferencesCodec.decode(document, emptyList()).value.snapFreeWindows)
            assertEquals(23, encoded.getInt("future"))
        }
    }

    @Test fun canopyTotalAngleDefaultsToOneHundredAndIsIndependentOfTheTrackAngleAndOldMultiplier() {
        val previous=JSONObject("""{"shell.desktop":{"future":23,"verticalCurvature":0.8,"canopyVerticalCurvature":6}}""")
        val before=previous.toString()
        assertEquals(100f,DesktopPreferencesCodec.decode(previous,emptyList()).value.canopyVerticalBendDegrees,0f)
        assertEquals(before,previous.toString())
        for(degrees in listOf(100f,110f,150f,200f)) {
            val encoded=DesktopPreferencesCodec.encode(DesktopPreferences(verticalBendDegrees=12.5f,
                canopyVerticalBendDegrees=degrees),previous)
            val decoded=DesktopPreferencesCodec.decode(JSONObject().put("shell.desktop",encoded),emptyList()).value
            assertEquals(degrees,decoded.canopyVerticalBendDegrees,0f)
            assertEquals(12.5f,decoded.verticalBendDegrees,0f)
            assertEquals(23,encoded.getInt("future"))
            assertEquals(.8,encoded.getDouble("verticalCurvature"),1e-9)
            assertEquals(6,encoded.getInt("canopyVerticalCurvature"))
        }
    }

    @Test fun theExplicitNewCanopyAngleRangeBoundsOnlyItsOwnLegacyValue() {
        for((stored,expected) in listOf(1000f to 200f,0f to 100f,1f to 100f,99f to 100f,150f to 150f)) {
            val document=JSONObject("""{"shell.desktop":{"canopyVerticalBendDegrees":$stored,"verticalBendDegrees":12.5,"verticalBendDefaultApplied":true,"future":23}}""")
            val before=document.toString()
            val decoded=DesktopPreferencesCodec.decode(document,emptyList()).value
            assertEquals(expected,decoded.canopyVerticalBendDegrees,0f)
            assertEquals(12.5f,decoded.verticalBendDegrees,0f)
            assertEquals(before,document.toString())
            assertEquals(23,DesktopPreferencesCodec.encode(decoded,document).getInt("future"))
        }
    }

    @Test fun perTrackBendDefaultsToTenDegreesAndSurvivesSavingWithinTheNewRange() {
        val previous = JSONObject("""{"shell.desktop":{"future":23,"verticalCurvature":0.8}}""")
        assertEquals(10f, DesktopPreferencesCodec.decode(previous, emptyList()).value.verticalBendDegrees, 0f)
        for (bend in listOf(10f, 12.5f, 15f, 25f, 30f)) {
            val encoded = DesktopPreferencesCodec.encode(DesktopPreferences(verticalBendDegrees = bend), previous)
            val decoded = DesktopPreferencesCodec.decode(JSONObject().put("shell.desktop", encoded), emptyList())
            assertEquals(bend, decoded.value.verticalBendDegrees, 0f)
            assertEquals(9f, decoded.value.distanceM, 0f)
            assertEquals(23, encoded.getInt("future"))
            assertEquals(.8, encoded.getDouble("verticalCurvature"), 1e-9)
        }
    }
    @Test fun theTrackAngleRangeBoundsOnlyItsOwnLegacyValue() {
        for ((stored, expected) in listOf(0f to 10f, 9f to 10f, 12.5f to 12.5f, 40f to 30f)) {
            val document = JSONObject("""{"shell.desktop":{"verticalBendDegrees":$stored,"verticalBendDefaultApplied":true,"canopyVerticalBendDegrees":150,"future":23}}""")
            val before = document.toString()
            val decoded = DesktopPreferencesCodec.decode(document, emptyList()).value
            assertEquals(expected, decoded.verticalBendDegrees, 0f)
            assertEquals(150f, decoded.canopyVerticalBendDegrees, 0f)
            assertEquals(before, document.toString())
        }
    }

    @Test fun legacyNearDistanceUsesTheNewBaselineWithoutChangingOtherParametersOrWritingOnRead() {
        val document = JSONObject("""{"shell.desktop":{"distanceM":1.75,"verticalBendDegrees":2,"horizontalCurvature":0.4,"reducedMotion":true,"future":23}}""")
        val before = document.toString()
        val decoded = DesktopPreferencesCodec.decode(document, emptyList()).value
        assertEquals(9f, decoded.distanceM, 0f)
        assertEquals(10f, decoded.verticalBendDegrees, 0f)
        val saved = DesktopPreferencesCodec.encode(decoded, document)
        assertEquals(.4, saved.getDouble("horizontalCurvature"), 1e-6)
        assertTrue(decoded.reducedMotion)
        assertEquals(before, document.toString())
    }

    @Test fun anExplicitDistanceSurvivesSavingAndReopeningAfterTheBaselineChange() {
        val previous = JSONObject("""{"shell.desktop":{"future":23}}""")
        val encoded = DesktopPreferencesCodec.encode(DesktopPreferences(distanceM = 2.5f), previous)
        assertTrue(encoded.getBoolean("centralDistanceDefaultApplied"))
        val decoded = DesktopPreferencesCodec.decode(JSONObject().put("shell.desktop", encoded), emptyList())
        assertEquals(2.5f, decoded.value.distanceM, 0f)
        assertEquals(23, encoded.getInt("future"))
        assertNull(decoded.issue)
    }

    @Test fun canopyDistanceDefaultsIndependentlyAndRoundTripsBothLimits() {
        val legacy = JSONObject("""{"shell.desktop":{"distanceM":15,"centralDistanceDefaultApplied":true}}""")
        assertEquals(9f, DesktopPreferencesCodec.decode(legacy, emptyList()).value.canopyDistanceM, 0f)
        for (distance in listOf(5f, 12f)) {
            val value = DesktopPreferences(distanceM = 15f, canopyDistanceM = distance)
            assertTrue(value.valid())
            val document = JSONObject().put("shell.desktop", DesktopPreferencesCodec.encode(value, legacy))
            val decoded = DesktopPreferencesCodec.decode(document, emptyList()).value
            assertEquals(distance, decoded.canopyDistanceM, 0f)
            assertEquals(15f, decoded.distanceM, 0f)
        }
        assertFalse(DesktopPreferences(canopyDistanceM = 4f).valid())
        assertFalse(DesktopPreferences(canopyDistanceM = 13f).valid())
    }

    @Test fun defaultNineAndMaximumFifteenMetresAreAcceptedAndSurviveStorage() {
        assertTrue(DesktopPreferences().valid())
        assertEquals(9f, DesktopPreferences().distanceM, 0f)
        assertEquals(15f, DesktopPreferences.MAX_DISTANCE_M, 0f)
        for (distance in listOf(9f, 15f)) {
            val value = DesktopPreferences(distanceM = distance)
            assertTrue(value.valid())
            val encoded = DesktopPreferencesCodec.encode(value, JSONObject())
            val decoded = DesktopPreferencesCodec.decode(JSONObject().put("shell.desktop", encoded), emptyList())
            assertEquals(distance, decoded.value.distanceM, 0f)
            assertNull(decoded.issue)
        }
    }
}
