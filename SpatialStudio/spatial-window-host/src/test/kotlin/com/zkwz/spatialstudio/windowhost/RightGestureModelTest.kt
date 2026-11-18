package com.zkwz.spatialstudio.windowhost

import java.util.zip.GZIPInputStream
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class RightGestureModelTest {
    @Test fun bundledReferencesMatchDefaultsAndAreBalancedAcrossDirections() {
        val resource = javaClass.getResourceAsStream(RightGestureCalibration.REFERENCE)!!
        val rows = GZIPInputStream(resource).bufferedReader().use { JSONArray(it.readText()) }
        val counts = GestureDirection.entries.associateWith { 0 }.toMutableMap()
        val scores = IntArray(RightGestureCalibration.candidates.size)
        val weights = RightGestureWeights.trained
        for (i in 0 until rows.length()) {
            val recording = GestureProfileCodec.readCase(rows.getJSONObject(i))
            counts[recording.direction] = counts.getValue(recording.direction) + 1
            assertTrue(recording.frames.all { it.joints == null })
            val matched = RightGestureCalibration.evaluate(recording, weights)
            for (index in scores.indices) scores[index] += matched[index]
        }
        assertEquals(List(4) { 4 }, counts.values.toList())
        assertEquals(16, scores[0])
        val declared = javaClass.getResourceAsStream(RightGestureCalibration.MANIFEST)!!.bufferedReader().use {
            JSONObject(it.readText()).getJSONArray("candidate_matches")
        }
        assertArrayEquals(IntArray(declared.length()) { declared.getInt(it) }, scores)
    }

    @Test fun personalImprovementSelectsCandidateAndClearingRestoresDefault() {
        val calibration = RightGestureCalibration.bundled(RightGestureWeights.trained)
        val scores = IntArray(RightGestureCalibration.candidates.size)
        assertEquals(0, calibration.select(listOf(scores)))
        scores[1] = 2
        assertEquals(1, calibration.select(listOf(scores)))
        assertEquals(0, calibration.select(emptyList()))
    }

    @Test fun caseMatchingRejectsEventsInPreparationAndExtraEvents() {
        val case = GestureRecordedCase("example", GestureDirection.UP, 50_000_000, 100_000_000,
            listOf(tick(0, null).frame, tick(60, null).frame, tick(105, null).frame))
        assertTrue(case.matches { if (it == 1) GestureDirection.UP else null })
        assertFalse(case.matches { if (it < 2) GestureDirection.UP else null })
        assertFalse(case.matches { if (it > 0) GestureDirection.UP else null })
        assertFalse(case.matches { if (it == 1) GestureDirection.DOWN else null })
        assertFalse(case.matches { null })
    }

    @Test fun packedWeightsAgreeWithTrainingLibraryProbabilities() {
        val rows=javaClass.getResourceAsStream("/hand-gesture/right-weights-golden.json")!!.bufferedReader().use { JSONArray(it.readText()) }
        assertEquals(RightGestureWeights.ID,RightGestureWeights.trained.id)
        for(i in 0 until rows.length()) {
            val row=rows.getJSONObject(i);val x=row.getJSONArray("features")
            assertEquals(RightGestureFeatures.NAMES.size,x.length())
            assertEquals(row.getDouble("probability"),RightGestureWeights.trained.probability(FloatArray(x.length()){x.getDouble(it).toFloat()}).toDouble(),1e-6)
        }
    }
    @Test fun deployedParametersMatchTheReviewedArtifact() {
        val metadata=javaClass.getResourceAsStream(RightGestureWeights.METADATA_RESOURCE)!!.bufferedReader().use { JSONObject(it.readText()) }
        val values=metadata.getJSONObject("parameters");val p=RightGestureParameters()
        assertEquals(values.getDouble("confidence").toFloat(),p.confidence)
        assertEquals(values.getDouble("minimum_travel_m").toFloat(),p.minimumTravel)
        assertEquals(values.getLong("confirmation_ms"),p.confirmationMs)
        assertEquals(values.getDouble("close_extension").toFloat(),p.closeExtension)
    }
    @Test fun shortMotionWindowsUseOnlyFramesOutsideWindowManipulation() {
        val extractor = RightGestureFeatures()
        fun frame(timeMs: Long, x: Float, manipulation: Boolean = false) =
            tick(timeMs, null, manipulation = manipulation).frame.copy(point = HandMotionPoint(x, 0f, 0f))
        assertTrue(extractor.accept(frame(0, 0f)).isEmpty())
        assertTrue(extractor.accept(frame(45, -.1f)).any { it.direction == GestureDirection.LEFT })
        assertTrue(extractor.accept(frame(55, -.3f, manipulation = true)).isEmpty())
        assertTrue(extractor.accept(frame(80, -.6f)).isEmpty())
        assertTrue(extractor.accept(frame(125, -.7f)).any {
            it.started == 80_000_000L && it.direction == GestureDirection.LEFT
        })
    }
    private fun tick(ms:Long,direction:GestureDirection?,start:Long=0,ext:Float=.95f,manipulation:Boolean=false,point:Boolean=true):RightGestureTick {
        val f=GestureMotionFrame(ms*1_000_000,ms*1_000_000,if(point)HandMotionPoint(.2f,0f,0f)else null,
            HandMotionPoint(1f,0f,0f),60f,HandPinchEvidence(.1f,1f,ext),null,null,manipulation)
        return RightGestureTick(f,direction?.let {listOf(RightGestureScore(start*1_000_000,it,.2f,.99f))}?:emptyList())
    }
    @Test fun directionCompetitionReplacesPreparationAndAllowsAStationaryPalmAtConfirmation() {
        val seq=RightGestureSequence(RightGestureParameters())
        assertNull(seq.accept(tick(0,GestureDirection.UP)))
        assertNull(seq.accept(tick(30,GestureDirection.RIGHT)))
        assertNull(seq.accept(tick(60,GestureDirection.RIGHT)))
        assertEquals(GestureDirection.RIGHT,seq.accept(tick(90,GestureDirection.RIGHT)))
        assertNull(seq.accept(tick(110,GestureDirection.LEFT)))
    }
    @Test fun briefShapeOcclusionCannotRearmTheSameMotionAndOldReturnWindowsCannotReappear() {
        val seq=RightGestureSequence(RightGestureParameters())
        seq.accept(tick(0,GestureDirection.LEFT));assertEquals(GestureDirection.LEFT,seq.accept(tick(60,GestureDirection.LEFT)))
        for(ms in listOf(100L,140,180,220))assertNull(seq.accept(tick(ms,GestureDirection.RIGHT,ext=.5f)))
        for(ms in listOf(260L,300,340,380,420,460,500))assertNull(seq.accept(tick(ms,GestureDirection.RIGHT)))
        seq.accept(tick(540,null,ext=.5f));seq.accept(tick(580,null,ext=.5f))
        assertNull(seq.accept(tick(620,GestureDirection.RIGHT,start=0)))
        assertNull(seq.accept(tick(650,GestureDirection.RIGHT,start=580)))
        assertEquals(GestureDirection.RIGHT,seq.accept(tick(710,GestureDirection.RIGHT,start=580)))
    }
    @Test fun missingTrackingAndKnownWindowManipulationClearPendingEvidence() {
        for(reset in listOf(tick(30,null,point=false),tick(30,null,manipulation=true))) {
            val seq=RightGestureSequence(RightGestureParameters())
            seq.accept(tick(0,GestureDirection.DOWN));assertNull(seq.accept(reset))
            assertNull(seq.accept(tick(70,GestureDirection.DOWN)))
            assertEquals(GestureDirection.DOWN,seq.accept(tick(130,GestureDirection.DOWN)))
        }
    }
    @Test fun realTrackingGapCannotCompleteAnOldPendingDirection() {
        val seq=RightGestureSequence(RightGestureParameters())
        seq.accept(tick(0,GestureDirection.UP));assertNull(seq.accept(tick(200,GestureDirection.UP)))
        assertEquals(GestureDirection.UP,seq.accept(tick(260,GestureDirection.UP)))
    }
}
