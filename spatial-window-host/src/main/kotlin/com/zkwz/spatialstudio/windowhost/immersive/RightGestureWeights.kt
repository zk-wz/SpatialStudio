package com.zkwz.spatialstudio.windowhost

import java.io.DataInputStream
import java.io.InputStream
import org.json.JSONObject

internal data class RightGestureParameters(val confidence: Float = .94f, val minimumTravel: Float = .04f,
    val confirmationMs: Long = 60L, val closeExtension: Float = .65f) {
    fun traceFields(): Map<String,Any> = mapOf("confidence" to confidence,"minimum_travel_m" to minimumTravel,
        "confirmation_ms" to confirmationMs,"close_extension" to closeExtension)
}

/** Numerical trees only; no host training framework or reference sample IDs in the APK. */
internal class RightGestureWeights private constructor(val id: String, private val trees: List<Tree>) {
    private class Tree(val feature: IntArray,val threshold: DoubleArray,val left: IntArray,val right: IntArray,val probability: FloatArray) {
        fun score(x: FloatArray): Float { var i=0
            while(left[i]>=0) i=if(x[feature[i]].toDouble()<=threshold[i]) left[i] else right[i]
            return probability[i]
        }
    }
    fun probability(x: FloatArray): Float = (trees.sumOf { it.score(x).toDouble() }/trees.size).toFloat()
    companion object {
        const val ID = "right-fist-open-v2"
        const val RESOURCE = "/hand-gesture/$ID.bin"
        const val METADATA_RESOURCE = "/hand-gesture/$ID.json"
        val trained by lazy { readBinary(RightGestureWeights::class.java.getResourceAsStream(RESOURCE)
            ?: throw java.io.IOException("right gesture model unavailable")) }
        fun readBinary(input: InputStream): RightGestureWeights = DataInputStream(input.buffered()).use { s ->
            val name=ByteArray(s.readInt());s.readFully(name)
            RightGestureWeights(String(name,Charsets.UTF_8),List(s.readInt()) {
                val n=s.readInt();Tree(IntArray(n){s.readInt()},DoubleArray(n){s.readDouble()},
                    IntArray(n){s.readInt()},IntArray(n){s.readInt()},FloatArray(n){s.readFloat()})
            })
        }
        fun read(input: InputStream): RightGestureWeights = input.bufferedReader().use { reader ->
            val j=JSONObject(reader.readText());val rows=j.getJSONArray("trees")
            fun ints(t:JSONObject,key:String)=t.getJSONArray(key).let { a->IntArray(a.length()){a.getInt(it)} }
            RightGestureWeights(j.getString("id"),(0 until rows.length()).map { i -> val t=rows.getJSONObject(i)
                val threshold=t.getJSONArray("threshold");val probability=t.getJSONArray("probability")
                Tree(ints(t,"feature"),DoubleArray(threshold.length()){threshold.getDouble(it)},ints(t,"left"),ints(t,"right"),
                    FloatArray(probability.length()){probability.getDouble(it).toFloat()})
            })
        }
    }
}
