package com.zkwz.spatialstudio.environmentdemo

import android.graphics.BlendMode
import android.graphics.Color
import android.graphics.HardwareRenderer
import android.graphics.Paint
import android.graphics.RenderNode
import android.os.Handler
import android.os.Looper
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.VideoComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.SurfaceRenderTexture
import com.pico.spatial.core.ecs.resource.VideoMaterial
import com.pico.spatial.core.ecs.video.VideoDimensionMode
import com.pico.spatial.core.math.Color4
import java.util.concurrent.Executor

/** Same public GPU presentation primitives as ModelHostRaster; no bitmap upload or Android UI window. */
internal class DemoModelTexture(
    val entity: Entity, widthM: Float, heightM: Float, private val executor: Executor,
    private val failure: (String) -> Unit, private val pixelHeight: Int = 640,
) : AutoCloseable {
    private val texture = SurfaceRenderTexture(1024, pixelHeight).also { it.toGlobal() }
    private val surface = checkNotNull(texture.acquireSurface())
    private val mesh = MeshResource.createPlane(widthM, heightM).also { it.toGlobal() }
    private val material = VideoMaterial(BlendingMode.TRANSPARENT, VideoDimensionMode.MONO,
        MaterialCullingMode.NONE, Color4(0f, 0f, 0f, 0f)).also {
        it.bindSurfaceRenderTexture(texture); it.setDepthWrite(false); it.toGlobal()
    }
    private val main = Handler(Looper.getMainLooper())
    private var renderer: HardwareRenderer? = null
    private val node = RenderNode("custom-model-demo").apply { setPosition(0, 0, 1024, pixelHeight) }
    @Volatile private var closed = false
    @Volatile private var last: Face? = null
    private data class Face(val title: String, val lines: List<String>, val accent: Int)

    init { entity.enabled = false; entity.components.set(VideoComponent(mesh, material)) }

    fun draw(title: String, lines: List<String>, accent: Int) {
        val face = Face(title, lines, accent)
        if (closed || last == face) return
        last = face
        executor.execute { if (!closed) render(face) }
    }

    private fun render(face: Face, attempt: Int = 0) {
        if (closed || last !== face) return
        try {
            val canvas = node.beginRecording(1024, pixelHeight)
            canvas.drawColor(Color.TRANSPARENT, BlendMode.CLEAR)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xff142434.toInt() }
            canvas.drawRoundRect(0f, 0f, 1024f, pixelHeight.toFloat(), 24f, 24f, paint)
            paint.color = face.accent
            if (face.lines.isEmpty()) {
                canvas.drawRoundRect(0f, 0f, 1024f, pixelHeight.toFloat(), 24f, 24f, paint)
                paint.color = Color.WHITE; paint.textSize = minOf(64f, pixelHeight * .6f)
                canvas.drawText(face.title, 48f, (pixelHeight + paint.textSize * .7f) / 2, paint)
            } else {
                canvas.drawRoundRect(24f, 24f, 1000f, 120f, 20f, 20f, paint)
                paint.color = Color.WHITE; paint.textSize = 43f
                canvas.drawText(face.title, 48f, 88f, paint)
                paint.textSize = 34f
                face.lines.take(7).forEachIndexed { index, line -> canvas.drawText(line, 48f, 184f + index * 58f, paint) }
            }
            node.endRecording()
            val output = renderer ?: HardwareRenderer().apply { setOpaque(false); setSurface(surface) }.also { renderer = it }
            output.setContentRoot(node)
            val flags = output.createRenderRequest().setVsyncTime(System.nanoTime())
                .setFrameCommitCallback(Executor { main.post(it) }) { if (!closed && entity.valid) entity.enabled = true }
                .syncAndDraw()
            check(flags and (HardwareRenderer.SYNC_CONTEXT_IS_STOPPED or HardwareRenderer.SYNC_LOST_SURFACE_REWARD_IF_FOUND) == 0)
            if (!closed && last === face && flags and (HardwareRenderer.SYNC_REDRAW_REQUESTED or HardwareRenderer.SYNC_FRAME_DROPPED) != 0) {
                if (attempt < 2) executor.execute { if (!closed) render(face, attempt + 1) }
                else main.post { if (!closed) failure("gpu_redraw_budget_exhausted") }
            }
        } catch (error: Exception) {
            main.post { if (!closed) failure(error.javaClass.simpleName) }
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        executor.execute {
            try { renderer?.destroy(); renderer = null }
            finally {
                node.discardDisplayList(); surface.release()
                main.post { material.close(); mesh.close(); texture.close() }
            }
        }
    }
}
