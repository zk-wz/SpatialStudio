package com.zkwz.spatialstudio.environmentdemo

import androidx.compose.ui.unit.IntSize
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.ViewCoordinateSpace
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.foundation.gesture.SpatialDragValue
import com.pico.spatial.ui.platform.containers.SpatialNavigator
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.min

/** Two independently movable model families inside one transparent bounded volume. */
internal class DemoModelWorkspace(
    private val controls: EnvironmentDemoController, private val navigator: SpatialNavigator,
) : AutoCloseable {
    private val executor = Executors.newSingleThreadExecutor()
    private val owner = Entity()
    private val physics = PhysicsMaterialResource().also { it.toGlobal() }
    private val shapes = mutableListOf<ShapeResource>()
    private val textures = mutableListOf<DemoModelTexture>()
    private val buttons = mutableMapOf<Entity, () -> Unit>()
    private val handles = mutableMapOf<Entity, Entity>()
    private val windows = mutableListOf<Window>()
    private var content: SpatialViewContent? = null
    private var size = IntSize.Zero
    private var halfX = 0f
    private var halfY = 0f
    private var dragging: Window? = null
    private var closed = false
    private data class Window(val root: Entity, val body: DemoModelTexture, val environment: DemoModelTexture,
        val counter: DemoModelTexture, val handle: DemoModelTexture, val width: Float, val height: Float)

    fun attach(value: SpatialViewContent) { content = value; value.addEntity(owner) }

    fun configure(value: IntSize): Boolean {
        if (closed) return true
        val view = content ?: return false
        if (size == value && windows.isNotEmpty()) return true
        val corner = view.convertPosition(Vector3.ZERO, ViewCoordinateSpace.Local, owner)
        val x = abs(corner.x); val y = abs(corner.y)
        if (!x.isFinite() || !y.isFinite() || x <= 0 || y <= 0) return false
        clearWindows()
        halfX = x; halfY = y; size = value
        val width = min(x * .8f, y * 1.1f)
        val height = width * .625f
        repeat(2) { index ->
            val root = Entity().also { owner.addChild(it) }
            root.transform().position = Vector3((if (index == 0) -.48f else .48f) * x, y * .15f, 0f)
            val body = visual(root, width, height)
            val buttonHeight = height * .16f
            val environment = visual(root, width * .46f, buttonHeight, 224).also {
                it.entity.transform().position = Vector3(-width * .25f, -height / 2 - buttonHeight * .75f, 0f)
                button(it, width * .46f, buttonHeight) {
                    val current = controls.state.value
                    controls.setEnvironment(navigator, !current.stageAttached)
                }
            }
            val counter = visual(root, width * .46f, buttonHeight, 224).also {
                it.entity.transform().position = Vector3(width * .25f, -height / 2 - buttonHeight * .75f, 0f)
                button(it, width * .46f, buttonHeight) { controls.increment(index) }
            }
            val handle = visual(root, width * .55f, buttonHeight * .5f, 96).also {
                it.entity.transform().position = Vector3(0f, -height / 2 - buttonHeight * 1.8f, 0f)
                collision(it.entity, width * .55f, buttonHeight * .5f)
                handles[it.entity] = root
            }
            windows += Window(root, body, environment, counter, handle, width, height)
        }
        render(controls.state.value)
        return true
    }

    private fun visual(parent: Entity, width: Float, height: Float, pixels: Int = 640): DemoModelTexture {
        val entity = Entity().also { parent.addChild(it) }
        return DemoModelTexture(entity, width, height, executor, ::reportFailure, pixels).also { textures += it }
    }
    private fun collision(entity: Entity, width: Float, height: Float) {
        val shape = ShapeResource.createBox(Vector3(width, height, .001f)).also { it.toGlobal(); shapes += it }
        entity.components.set(CollisionComponent(listOf(shape), physics))
        entity.components.set(InteractableComponent())
    }
    private fun button(visual: DemoModelTexture, width: Float, height: Float, action: () -> Unit) {
        collision(visual.entity, width, height); buttons[visual.entity] = action
    }
    fun isButton(entity: Entity) = !closed && buttons.containsKey(entity)
    fun isHandle(entity: Entity) = !closed && handles.containsKey(entity)
    fun tap(entity: Entity?) { buttons[entity]?.invoke() }

    fun beginDrag(entity: Entity?) { dragging = windows.firstOrNull { it.root == handles[entity] } }
    fun endDrag() { dragging = null }
    fun drag(value: SpatialDragValue) {
        val window = dragging ?: return
        val view = content ?: return
        val delta = value.dragAmount
        val change = view.convertPosition(Vector3(delta.x, delta.y, delta.z), ViewCoordinateSpace.Local, owner) -
            view.convertPosition(Vector3.ZERO, ViewCoordinateSpace.Local, owner)
        val target = window.root.transform().position + change
        if (!target.x.isFinite() || !target.y.isFinite()) return
        // This bounded probe deliberately moves model roots in XY; no system window move/resize API is called.
        val xLimit = halfX - window.width / 2
        val lower = -halfY + window.height * .85f
        val upper = halfY - window.height / 2
        window.root.transform().position = Vector3(target.x.coerceIn(-xLimit, xLimit), target.y.coerceIn(lower, upper), 0f)
    }

    fun render(state: EnvironmentDemoState) {
        if (closed) return
        windows.forEachIndexed { index, window ->
            val count = if (index == 0) state.clicks else state.secondaryClicks
            val accent = if (count % 2 == 0) 0xff1555a0.toInt() else 0xff8c5300.toInt()
            window.body.draw("自定义模型 ${if (index == 0) "A" else "B"}", listOf(
                "正文、按钮、拖动柄均为自建实体",
                "GPU Surface → VideoMaterial → 模型",
                "计数：$count    沉浸度：${state.immersion?.let { "$it%" } ?: "尚未进入"}",
                "环境：${state.environment}",
                "测试系统沉浸度 100% / 50% / 0%",
                "下方柄只移动此模型，不移动容器",
                state.error ?: "先点击开启环境，再调系统沉浸度"), accent)
            val label = if (state.busy) "等待容器回调" else if (state.stageAttached) "关闭环境" else "开启环境"
            window.environment.draw(label, emptyList(), 0xff245c50.toInt())
            window.counter.draw("点击 +1：$count", emptyList(), accent)
            window.handle.draw("拖动模型", emptyList(), 0xff414858.toInt())
        }
    }

    fun reportFailure(reason: String) {
        StructuredLog.event(LogLevel.ERROR, Component.WINDOW_HOST, Events.SPATIAL_APP_READY,
            fields = mapOf("demo" to "stage-window-immersion", "revision" to "custom-model-textures-2",
                "state" to "model_failed", "reason" to reason))
    }
    private fun clearWindows() {
        dragging = null; buttons.clear(); handles.clear()
        windows.forEach { it.root.takeIf { root -> root.valid }?.destroy() }; windows.clear()
        textures.forEach { it.close() }; textures.clear()
        shapes.forEach { it.close() }; shapes.clear()
    }
    override fun close() {
        if (closed) return
        closed = true; clearWindows()
        owner.takeIf { it.valid }?.destroy(); content = null
        physics.close(); executor.shutdown()
    }
}

private fun Entity.transform() = checkNotNull(components[TransformComponent::class.java])
