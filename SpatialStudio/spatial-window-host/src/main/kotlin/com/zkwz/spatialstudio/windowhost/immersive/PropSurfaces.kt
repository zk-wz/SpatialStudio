package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import kotlin.math.abs

/** Relative position is the contact point in the prop's model space; scale and backZ belong to
 * the attached body. Enlarging furniture moves that point without magnifying its contents. */
internal data class PropBinding(val propId: String, val face: CuboidFace, val relative: ShellPose, val backZ: Float) {
    fun resolve(prop: ShellPose): ShellPose {
        val contact = prop.compose(relative)
        return ShellPose(contact.position - contact.rotation.rotateVector(Vector3(0f,0f,backZ * relative.scale)),
            contact.rotation,relative.scale)
    }
    companion object {
        fun at(id: String, face: CuboidFace, prop: ShellPose, body: ShellPose, backZ: Float): PropBinding {
            val contact = body.position + body.rotation.rotateVector(Vector3(0f,0f,backZ * body.scale))
            val local = prop.relative(body.copy(position = contact))
            return PropBinding(id,face,local.copy(scale = body.scale),backZ)
        }
    }
}

/** Only activated, user-placed cuboids register here. Stage replicas, widgets, imported and environment
 * models cannot become targets. The bound pose and the target pose share the Stage owner's space. */
internal class PropSurfaces {
    private class Target(val id: String, val half: Vector3, var pose: ShellPose)
    private val targets = mutableMapOf<String,Target>()
    private val bindings = mutableMapOf<String,PropBinding>()
    private val followers = mutableMapOf<String,(ShellPose) -> Unit>()
    private var candidate: Target? = null
    private var face: CuboidFace? = null

    fun add(id: String, half: Vector3, pose: ShellPose) { targets[id] = Target(id,half,pose) }
    fun move(id: String, pose: ShellPose) {
        val target = targets[id] ?: return
        target.pose = pose
        for ((key,binding) in bindings) if (binding.propId == id) followers[key]?.invoke(binding.resolve(pose))
    }
    fun delete(id: String) {
        if (candidate === targets.remove(id)) clearPreview()
        bindings.entries.removeAll { (key,binding) ->
            (binding.propId == id).also { if (it) followers.remove(key) }
        }
    }
    fun snapshot() = bindings.toMap()
    fun load(saved: Map<String,PropBinding>) {
        clearPreview()
        bindings.clear()
        for ((key,binding) in saved) if (binding.propId in targets) bindings[key] = binding
    }
    fun attachedTo(key: String, propId: String) = bindings[key]?.propId == propId
    fun bound(key: String) = key in bindings
    fun restore(key: String, show: (ShellPose) -> Unit): AutoCloseable? {
        val binding = bindings[key] ?: return null
        val target = targets.getValue(binding.propId)
        followers[key] = show
        show(binding.resolve(target.pose))
        return AutoCloseable { followers.remove(key,show) }
    }
    fun remove(key: String) { bindings.remove(key); followers.remove(key) }
    fun clearPreview() { candidate = null; face = null }
    val contacting get() = candidate != null
    fun preview(free: ShellPose, bounds: ContactBounds): ShellPose {
        val held = candidate
        val heldFace = face
        if (held != null && heldFace != null) {
            val local = held.pose.relative(free)
            val gap = heldFace.gap(local,bounds,held.half)
            if (abs(gap) * held.pose.scale <= .13f)
                heldFace.project(local,bounds,held.half,gap)?.let { return held.pose.compose(it) }
        }
        clearPreview()
        var nearest = .075f
        var result = free
        for (target in targets.values) {
            val local = target.pose.relative(free)
            for (side in CuboidFace.entries) {
                val gap = side.gap(local,bounds,target.half)
                val distance = abs(gap) * target.pose.scale
                if (distance > nearest) continue
                val projected = side.project(local,bounds,target.half,gap) ?: continue
                nearest = distance; result = target.pose.compose(projected)
                candidate = target; face = side
            }
        }
        return result
    }
    fun finish(key: String, pose: ShellPose, bounds: ContactBounds) {
        val target = candidate; val side = face
        clearPreview()
        if (target != null && side != null) {
            val local = target.pose.relative(pose)
            if (side.supports(local,bounds,target.half,.004f / target.pose.scale)) {
                bindings[key] = PropBinding.at(target.id,side,target.pose,pose,bounds.min.z)
                return
            }
        }
        remove(key)
    }
    fun adjust(key: String, pose: ShellPose, bounds: ContactBounds) {
        val binding = bindings[key] ?: return
        val target = targets.getValue(binding.propId)
        val local = target.pose.relative(pose)
        if (binding.face.supports(local,bounds,target.half,.004f / target.pose.scale)) bindings[key] = PropBinding.at(target.id,binding.face,target.pose,pose,bounds.min.z)
        else remove(key)
    }
}
