package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Main-owned aggregate diagnostics: no text, candidate contents, scan codes or device identities. */
internal class InputMethodFlow(private val scope: CoroutineScope,private val state: ()->Map<String,String>) {
    private val counts=linkedMapOf<String,Long>()
    private var pending=false
    private var window: String?=null
    fun recordLatency(stage: String, millis: Long) {
        val max = "${stage}_max_ms"
        counts[max] = maxOf(counts[max] ?: 0L, millis)
        record("${stage}_total_ms", amount = millis)
    }
    fun record(stage: String,windowId: String?=null,amount: Long=1) {
        counts[stage]=(counts[stage]?:0)+amount
        if(!windowId.isNullOrEmpty())window=windowId
        if(pending)return
        pending=true
        scope.launch(Dispatchers.Main.immediate) {
            delay(1000)
            pending=false
            StructuredLog.event(LogLevel.DEBUG,Component.WINDOW_HOST,Events.INPUT_METHOD_FLOW,windowId=window,
                fields=counts.mapValues {it.value.toString()}+state())
        }
    }
}
