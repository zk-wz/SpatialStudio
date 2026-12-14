package com.zkwz.spatialstudio.runtime.api

/** Mixed Guest output only. Callback runs off the UI thread; the read-only frame is borrowed for this call. */
fun interface GuestSpectrum {
    fun subscribe(onFrame: (FloatArray) -> Unit): AutoCloseable

    companion object { const val BANDS = 32 }
}
