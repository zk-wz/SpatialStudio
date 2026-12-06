package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.OpacityControllerComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Vector3

internal data class ShellLandingTarget(val pose: ShellPose, val widthM: Float, val heightM: Float,val cornerRadiusM: Float=.02f)

internal class ShellLandingMotion(initial: ShellLandingTarget) {
    private val pose = ShellMotion(initial.pose)
    private val width = ShellScalarMotion(initial.widthM)
    private val height = ShellScalarMotion(initial.heightM)
    private var cornerRadius=initial.cornerRadiusM

    fun target(value: ShellLandingTarget, now: Long, reduced: Boolean) {
        pose.target(value.pose, now, reduced)
        width.target(value.widthM, now, reduced)
        height.target(value.heightM, now, reduced)
        cornerRadius=value.cornerRadiusM
    }

    fun sample(now: Long): ShellLandingTarget {
        pose.tick(now);width.tick(now);height.tick(now)
        return ShellLandingTarget(pose.presented, width.value, height.value,cornerRadius)
    }
}

/** One input-free Stage plane uses the same GPU resources as the real resize stand-in. */
internal class ShellLandingPreview(private val scene: ImmersiveScene) : AutoCloseable {
    val stackId = scene.nextRegionId()
    private val transform = TransformComponent()
    private val roundedPreview=ShellRoundedPreviewMesh()
    private val alpha = OpacityControllerComponent(1f)
    private val entity = Entity().also {
        scene.owner.addChild(it)
        it.components.set(transform)
        it.components.set(alpha)
        it.components.set(ModelComponent(scene.resources.previewMesh, scene.resources.landingPreviewMaterial))
        it.enabled = false
    }
    private val draw = scene.drawLayers.register(entity, stackId) { 0L }
    private val fade = ShellPreviewFade()
    private var motion: ShellLandingMotion? = null
    private var target: ShellLandingTarget? = null
    private var presented: ShellLandingTarget? = null
    var visible = false
        private set

    fun target(value: ShellLandingTarget?, now: Long, reduced: Boolean) {
        target = value
        if (value != null) {
            val active = motion
            if (active == null) motion = ShellLandingMotion(value)
            else active.target(value, now, reduced)
        }
        fade.target(value != null, now, reduced)
        present(now)
    }

    fun present(now: Long) {
        val opacity = fade.sample(now)
        if (opacity <= 0f) {
            updateVisibility(false)
            if (target == null) motion = null
            return
        }
        val value = motion?.sample(now) ?: return
        showVisual(value,opacity)
    }

    /** Same rounded preview geometry, also driven by input-free instructional/activation feedback. */
    fun showVisual(value: ShellLandingTarget?,opacity: Float) {
        if(value==null || opacity<=0f) {updateVisibility(false);return}
        if (alpha.opacity != opacity) alpha.opacity = opacity
        if (presented != value) {
            if(roundedPreview.update(entity,value.widthM,value.heightM,value.cornerRadiusM,scene.resources.landingPreviewMaterial))
                scene.drawLayers.refresh(entity)
            transform.position = value.pose.position
            transform.quaternion = value.pose.rotation
            transform.scaleVector = Vector3(value.widthM * value.pose.scale, value.heightM * value.pose.scale, 1f)
            presented = value
        }
        updateVisibility(true)
    }

    private fun updateVisibility(value: Boolean) {
        if (visible == value) return
        entity.enabled = value
        visible = value
    }

    fun clear() {
        updateVisibility(false)
        fade.clear()
        target = null
        motion = null
    }

    override fun close() {
        draw.close()
        entity.destroy()
        roundedPreview.close()
    }
}
