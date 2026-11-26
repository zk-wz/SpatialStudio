package com.zkwz.spatialstudio.content.environments

import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoConversionMetadataTest {
    @Test fun sameOriginalAndDepthParametersReuseTheScene() {
        val key = PhotoConversionKey("a".repeat(64), 672)
        val record = key.record(JSONObject().put("name", "photo").put("panoramaFile", "panorama-v4.png"))
        assertTrue(key.matches(JSONObject(record.toString())))
        assertFalse(PhotoConversionKey("b".repeat(64), 672).matches(record))
        assertFalse(PhotoConversionKey("a".repeat(64), 896).matches(record))
    }

    @Test fun changedModelOrPreprocessingDoesNotReuseOldDepth() {
        val key = PhotoConversionKey("a".repeat(64), 518)
        assertFalse(key.matches(key.record(JSONObject()).put("depthModel", "other-model")))
        assertFalse(key.matches(key.record(JSONObject()).put("preprocessVersion", 2)))
        assertFalse(key.matches(key.record(JSONObject()).put("sourceLongEdge", 2048)))
        assertFalse(key.matches(JSONObject().put("version", 1).put("name", "legacy")))
        // A new output projection can reuse existing depth and generate its own color asset.
        assertTrue(key.matches(key.record(JSONObject()).put("panoramaFile", "older.png")))
    }
}
