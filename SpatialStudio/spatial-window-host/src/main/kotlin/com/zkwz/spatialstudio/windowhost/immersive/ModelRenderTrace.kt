package com.zkwz.spatialstudio.windowhost

import android.os.Trace
import java.util.concurrent.atomic.AtomicInteger

/** Bounded system-trace markers, with no user data, file I/O or per-frame log messages. */
internal object ModelRenderTrace {
    private val cookies=AtomicInteger()
    inline fun <T> section(name: String,block: ()->T): T {
        val enabled=Trace.isEnabled()
        if(enabled)Trace.beginSection(name)
        return try {block()}finally {if(enabled)Trace.endSection()}
    }
    fun beginAsync(name: String): Int {
        if(!Trace.isEnabled())return 0
        val cookie=cookies.incrementAndGet()
        Trace.beginAsyncSection(name,cookie)
        return cookie
    }
    fun endAsync(name: String,cookie: Int) {if(cookie!=0)Trace.endAsyncSection(name,cookie)}
    fun counter(name: String,value: Long) {if(Trace.isEnabled())Trace.setCounter(name,value)}
}
