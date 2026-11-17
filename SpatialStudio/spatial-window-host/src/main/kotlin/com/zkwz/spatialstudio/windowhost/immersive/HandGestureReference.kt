package com.zkwz.spatialstudio.windowhost

import java.io.InputStream
import org.json.JSONObject

/** Immutable APK reference bank. Physical hand identity and missing view evidence remain unchanged. */
internal class GestureReferenceData(val revision: Int, val defaultModel: HandSwipeModel,
    val cases: List<GestureTrainingCase>) {
    fun trainingCases(personal: List<GestureTrainingCase>): List<GestureTrainingCase> = cases + personal

    companion object {
        const val RESOURCE = "/hand-gesture/reference-v1.jsonl"
        fun load(): GestureReferenceData = read(GestureReferenceData::class.java.getResourceAsStream(RESOURCE)
            ?: throw java.io.IOException("gesture reference unavailable"))
        fun read(input: InputStream): GestureReferenceData = input.bufferedReader().use { reader ->
            val header = JSONObject(reader.readLine())
            GestureReferenceData(header.getInt("revision"), GestureProfileCodec.readModel(header.getJSONArray("default_model")),
                reader.lineSequence().filter { it.isNotBlank() }.map { GestureProfileCodec.readReferenceCase(JSONObject(it)) }.toList())
        }
    }
}
