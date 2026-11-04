package com.zkwz.spatialstudio.environmentdemo

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.StageEnvironmentLightingComponent
import com.pico.spatial.core.ecs.resource.AssetBundle
import com.pico.spatial.core.ecs.resource.ResourceLoadingException
import com.pico.spatial.ui.foundation.content.SpatialView
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.ArrayDeque

private class SceneLifetime {
    var root: Entity? = null
    var disposed = false
    fun close() { disposed = true; root?.destroy(); root = null }
}

/** Load the firmware's complete, unchanged environment via public SDK APIs. */
@Composable
internal fun EnvironmentDemoScene(onLoadState: (String) -> Unit) {
    val context = LocalContext.current
    val lifetime = remember { SceneLifetime() }
    DisposableEffect(lifetime) { onDispose { lifetime.close() } }
    SpatialView(Modifier.fillMaxSize(), initial = { content, _ ->
        var root: Entity? = null
        var step = "selection"
        var modelName = ""
        var entityCount = 0
        var modelCount = 0
        var lightCount = 0
        fun report(state: String, level: LogLevel = LogLevel.INFO, failure: Exception? = null) {
            StructuredLog.event(level, Component.WINDOW_HOST, Events.SPATIAL_APP_READY,
                fields = mapOf("demo" to "stage-environment", "revision" to "firmware-heidu-1", "state" to state, "step" to step,
                    "modelName" to modelName, "entities" to entityCount.toString(), "models" to modelCount.toString(), "environmentLights" to lightCount.toString(),
                    "exception" to (failure?.javaClass?.simpleName ?: ""),
                    "resourceError" to ((failure as? ResourceLoadingException)?.errorCode?.name ?: "")))
        }
        try {
            report("scene_load_started")
            onLoadState("正在加载")
            val selection = withContext(Dispatchers.IO) {
                context.assets.open("firmware-environment/selection.json").bufferedReader().use { JSONObject(it.readText()) }
            }
            modelName = selection.getString("modelName")
            step = "bundle"
            val bundle = withContext(Dispatchers.IO) {
                AssetBundle.load("asset://firmware-environment/environment.bundle")
            }
            bundle.use {
                check(it.valid) { "Firmware bundle is invalid" }
                report("bundle_loaded")
                step = "model"
                root = Entity.loadSuspend(modelName = modelName, bundle = it)
            }
            val loaded = checkNotNull(root)
            step = "components"
            val pending = ArrayDeque<Entity>().apply { add(loaded) }
            while (pending.isNotEmpty()) {
                val entity = pending.removeFirst()
                check(entity.valid) { "Invalid environment entity" }
                entityCount++
                if (entity.components[ModelComponent::class.java] != null) modelCount++
                if (entity.components[StageEnvironmentLightingComponent::class.java] != null) lightCount++
                entity.getChildren().forEach { pending.addLast(it) }
            }
            check(modelCount == selection.getInt("modelCount")) { "Environment geometry is incomplete" }
            check(lightCount == selection.getInt("environmentLightCount")) { "Environment lighting is incomplete" }
            report("model_loaded")
            step = "attach"
            if (lifetime.disposed) loaded.destroy() else {
                lifetime.root = loaded
                content.addEntity(loaded)
                report("scene_attached")
                onLoadState("已挂载，画面待目视确认")
            }
        } catch (cancelled: CancellationException) {
            root?.destroy()
            throw cancelled
        } catch (failure: Exception) {
            root?.destroy()
            report("scene_load_failed", LogLevel.ERROR, failure)
            if (!lifetime.disposed) onLoadState("加载失败：${failure.javaClass.simpleName}")
        }
    })
}
