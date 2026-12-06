package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.foundation.gesture.data.InteractionKind
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.JsonlFileSink
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.runtime.api.SessionId
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ModelDragTraceTest {
    @get:Rule val files = TemporaryFolder()

    @Test fun reconstructsFirstReversalAcrossBatchesWithoutConfusingCompressionOrHeadTravelWithTranslation() = runBlocking {
        StructuredLog.init(SessionId("s-trace"), JsonlFileSink(files.root), monotonicNow=System::nanoTime, pidProvider={1})
        try {
            val eye=Vector3(2f,1f,3f)
            val pose=ShellPose(eye+Vector3(0f,0f,-1f))
            val inputs=listOf(InteractionKind.DirectPinch to "near",InteractionKind.GazePinch to "gaze",
                InteractionKind.RayBasedPinch to "ray",InteractionKind.Pointer to "mouse")
            for ((kind,_) in inputs) {
                val t=checkNotNull(ModelDragTrace.start(kind,"NOTEBOOK",eye,pose.position,pose,null))
                for (depth in listOf(1.02f,1.04f,.98f)) {
                    val point=eye+Vector3(0f,0f,-depth)
                    t.hit(eye,point,null)
                    t.solve(eye,point,point,point)
                    t.root(eye+Vector3(0f,0f,.03f),ShellPose(point),.88f)
                }
                if(kind==InteractionKind.Pointer) {t.mouse(eye,pose.position,1f,2f);t.wheel(-1f,false)}
                t.mark("release")
            }
            StructuredLog.awaitDrained();StructuredLog.flushNow()
            val groups=files.root.resolve("events-0.jsonl").readLines().map(::JSONObject)
                .filter { it.getString("event")==Events.DESKTOP_DRAG_TRACE }.map { it.getJSONObject("fields") }.groupBy { it.getString("grab") }
            assertEquals(inputs.map { it.second },groups.values.map { it.first().getString("source") })
            for (batch in groups.values) {
                assertEquals(listOf("begin","samples","release"),batch.map { it.getString("phase") })
                val rows=batch.flatMap { e -> (0..7).mapNotNull { k -> if(e.has("r$k"))e.getString("r$k").split(' ') else null } }
                val roots=rows.filter { it[1]=="ROOT" }
                assertEquals(listOf("1000","1050","1070","1010"),roots.map { it[2] })
                assertEquals(listOf("1000","1020","1040","980"),roots.map { it[3] })
                assertEquals(listOf("1000","880","880","880"),roots.map { it[5] })
                assertEquals(listOf("0,0,0","0,0,-20","0,0,-40","0,0,20"),roots.map { it.last() })
                if(batch.first().getString("source")=="mouse")assertEquals(listOf("-1.0","false"),rows.single { it[1]=="WHEEL" }.drop(2))
            }
        } finally { StructuredLog.reset() }
    }
}
