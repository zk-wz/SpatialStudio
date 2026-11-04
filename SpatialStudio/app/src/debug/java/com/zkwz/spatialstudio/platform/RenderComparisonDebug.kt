package com.zkwz.spatialstudio.platform

import android.content.Context
import android.widget.Toast
import com.zkwz.spatialstudio.content.store.StoreLaunchResult
import com.zkwz.spatialstudio.windowhost.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.coroutineContext

fun createRenderComparisonControls(context: Context,graph: ()->AppGraph): RenderComparisonControls = object: RenderComparisonControls {
    private val mutable=MutableStateFlow<Set<RenderComparisonKind>>(emptySet())
    override val opening=mutable.asStateFlow()
    override suspend fun open(kind: RenderComparisonKind): Boolean {
        if(kind in mutable.value)return false
        mutable.update {it+kind}
        try {
            val app=graph()
            val pending=app.storeController.openRenderComparison(kind==RenderComparisonKind.HOST)
            val result=try {pending.await()}finally {if(!coroutineContext.isActive)pending.cancel()}
            if(result is StoreLaunchResult.Rejected) {
                Toast.makeText(context,if(result.reason==StoreLaunchResult.Reason.PROVISION)"请先完成 Linux 环境准备" else "对照窗口未能打开，请从控制面板重试",Toast.LENGTH_LONG).show()
                return false
            }
            fun matches(record: WindowRecord)=record.state==WindowState.OPEN && when(kind) {
                RenderComparisonKind.HOST ->record.contentSource==WindowContentSource.HOST_RENDER_DEMO
                RenderComparisonKind.LINUX ->record.appId=="com.zkwz.spatialstudio.renderdemo.linux"
            }
            val shown=withTimeoutOrNull(10_000) {app.windowHost.registry.windows.first {it.values.any(::matches)}}?.values?.firstOrNull(::matches)
            if(shown==null){Toast.makeText(context,"未收到对照窗口映射，请从控制面板重试",Toast.LENGTH_LONG).show();return false}
            app.windowHost.placeDiagnosticWindow(shown.windowId,if(kind==RenderComparisonKind.HOST)-.85f else .85f)
            return true
        }catch(error: CancellationException){throw error}
        catch(_: Exception){Toast.makeText(context,"对照窗口未能打开，请从控制面板重试",Toast.LENGTH_LONG).show();return false}
        finally {mutable.update {it-kind}}
    }
}
