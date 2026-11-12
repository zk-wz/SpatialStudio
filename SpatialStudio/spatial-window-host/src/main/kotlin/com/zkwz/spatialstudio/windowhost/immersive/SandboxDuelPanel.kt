package com.zkwz.spatialstudio.windowhost

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.pico.spatial.core.ecs.*
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3

/** Cartoon artwork on real model quads; no View, Compose capture, ModelWindow or window chrome. */
internal class SandboxDuelPanel(private val title: String) : AutoCloseable {
    enum class Action { PLAY, PAUSE, RESET, CLOSE }
    enum class State(val label: String) { PREVIEW("AI 巡游中"), PLAYING("左摇杆控制青方"), WAITING("连接手柄并松开摇杆"), PAUSED("已暂停 · 点击继续"), MOVING("正在移动整座沙盘") }
    private val root = Entity()
    private val resources = mutableListOf<AutoCloseable>()
    private val members = mutableSetOf<Long>()
    private val actions = mutableMapOf<Long, Action>()
    private val states = mutableMapOf<State, Entity>()
    private var currentState: State? = null
    private var closed = false
    private lateinit var mesh: MeshResource
    private lateinit var shape: ShapeResource
    private lateinit var physics: PhysicsMaterialResource
    private val ink = Color.rgb(40, 43, 55)
    private fun <T : AutoCloseable> keep(value: T) = value.also { resources += it }

    fun initialize(parent: Entity) {
        parent.addChild(root)
        root.components.get<TransformComponent>()!!.position = Vector3(0f, .36f, -.48f)
        mesh = keep(MeshResource.createPlane(1f, 1f)).also { it.toGlobal() }
        shape = keep(ShapeResource.createBox(Vector3(1f, 1f, .004f))).also { it.toGlobal() }
        physics = keep(PhysicsMaterialResource()).also { it.toGlobal() }
        quad(artwork(1024, 384) { canvas, paint ->
            plate(canvas, paint, 1024f, 384f, Color.rgb(255, 246, 213))
            text(canvas, paint, title, 512f, 61f, 43f)
            paint.color = Color.rgb(22, 174, 183); canvas.drawRoundRect(RectF(53f, 88f, 480f, 116f), 12f, 12f, paint)
            paint.color = Color.rgb(232, 80, 95); canvas.drawRoundRect(RectF(544f, 88f, 971f, 116f), 12f, 12f, paint)
            text(canvas, paint, "青方 100 / 100", 264f, 156f, 27f)
            text(canvas, paint, "红方 100 / 100", 756f, 156f, 27f)
            text(canvas, paint, "轻点选择 · 按住射线拖动模型", 512f, 356f, 24f)
        }, .96f, .36f, Vector3.ZERO)
        State.entries.forEach { state ->
            states[state] = quad(artwork(640, 70) { canvas, paint -> text(canvas, paint, state.label, 320f, 47f, 32f) },
                .6f, .064f, Vector3(0f, -.02f, .006f), interactive = false).also { it.enabled = false }
        }
        val buttons = listOf(
            Triple(Action.PLAY, "继续", Color.rgb(127, 221, 171)),
            Triple(Action.PAUSE, "暂停", Color.rgb(255, 208, 100)),
            Triple(Action.RESET, "重置", Color.rgb(144, 198, 242)),
            Triple(Action.CLOSE, "关闭", Color.rgb(248, 157, 158)))
        buttons.forEachIndexed { index, (action, label, color) ->
            val entity = quad(artwork(256, 112) { canvas, paint ->
                plate(canvas, paint, 256f, 112f, color)
                text(canvas, paint, label, 126f, 73f, 46f)
            }, .196f, .086f, Vector3((index - 1.5f) * .218f, -.10f, .010f))
            actions[entity.getUUID()] = action
        }
        show(State.PREVIEW)
    }

    private fun artwork(width: Int, height: Int, draw: (Canvas, Paint) -> Unit): TextureResource {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        resources += AutoCloseable { bitmap.recycle() }
        draw(Canvas(bitmap), Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif", Typeface.BOLD) })
        return keep(TextureResource.create(bitmap)).also { it.toGlobal() }
    }
    private fun plate(canvas: Canvas, paint: Paint, width: Float, height: Float, color: Int) {
        paint.style = Paint.Style.FILL; paint.color = ink
        canvas.drawRoundRect(RectF(8f, 12f, width - 5f, height - 4f), 26f, 26f, paint)
        paint.color = color
        canvas.drawRoundRect(RectF(5f, 5f, width - 12f, height - 13f), 25f, 25f, paint)
        paint.style = Paint.Style.STROKE; paint.strokeWidth = 8f; paint.color = ink
        canvas.drawRoundRect(RectF(5f, 5f, width - 12f, height - 13f), 25f, 25f, paint)
        paint.style = Paint.Style.FILL
    }
    private fun text(canvas: Canvas, paint: Paint, value: String, x: Float, y: Float, size: Float) {
        paint.color = ink; paint.textAlign = Paint.Align.CENTER; paint.textSize = size
        canvas.drawText(value, x, y, paint)
    }
    private fun quad(texture: TextureResource, width: Float, height: Float, position: Vector3, interactive: Boolean = true): Entity {
        val material = keep(UnlitMaterial.create(BlendingMode.TRANSPARENT)).apply {
            setBaseColor(Color4.WHITE); setBaseColorTexture(texture); setCullingMode(MaterialCullingMode.NONE); toGlobal()
        }
        return Entity().also { entity ->
            root.addChild(entity)
            entity.components.set(ModelComponent(mesh, material))
            entity.components.get<TransformComponent>()!!.apply { this.position = position; scaleVector = Vector3(width, height, 1f) }
            if (interactive) {
                entity.components.set(CollisionComponent(collisionShape = listOf(shape), physicsMaterial = physics))
                entity.components.set(InteractableComponent()); members += entity.getUUID()
            }
        }
    }
    fun owns(entity: Entity) = !closed && entity.valid && entity.getUUID() in members
    fun action(entity: Entity) = if (owns(entity)) actions[entity.getUUID()] else null
    fun show(state: State) {
        if (closed || state == currentState) return
        states.forEach { (kind, entity) -> entity.enabled = kind == state }
        currentState = state
    }
    override fun close() {
        if (closed) return
        closed = true
        root.destroy()
        resources.asReversed().forEach { it.close() }
        resources.clear(); members.clear(); actions.clear(); states.clear()
    }
}
