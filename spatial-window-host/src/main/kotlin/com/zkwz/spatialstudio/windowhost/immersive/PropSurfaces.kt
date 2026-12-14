package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.abs

/** The contact follows the parent; the attached body's scale remains independent. */
internal data class PropBinding(val propId: String, val face: CuboidFace, val relative: ShellPose, val anchor: Vector3) {
    fun resolve(prop: ShellPose): ShellPose {
        val contact = prop.compose(relative)
        return ShellPose(contact.position - contact.rotation.rotateVector(anchor * relative.scale),
            contact.rotation,relative.scale)
    }
    companion object {
        fun at(id: String, face: CuboidFace, prop: ShellPose, body: ShellPose, anchor: Vector3): PropBinding {
            val contact = body.position + body.rotation.rotateVector(anchor * body.scale)
            val local = prop.relative(body.copy(position = contact))
            return PropBinding(id,face,local.copy(scale = body.scale),anchor)
        }
    }
}

internal data class PropContactPreview(val source: SceneSurfaceSource, val patch: SceneContactPatch)

internal enum class PropDrop { BOUND, NO_CANDIDATE, EDGE_UNBOUND, OFF_FACE, INELIGIBLE }

/** A forest of logical attachments in the Stage owner's space. Only activated placement models are targets. */
internal class PropSurfaces {
    private class Target(val id: String, val half: Vector3, var pose: ShellPose, val patch: DeskPropPatch?) {
        val key = "prop:$id"
        val sides = patch?.let { listOf(it.side) } ?: CuboidFace.entries
        private val previewSources = mutableMapOf<CuboidFace,SceneSurfaceSource>()
        fun previewSource(side: CuboidFace) = previewSources.getOrPut(side) {
            SceneSurfaceSource { _, origin, direction, distance ->
                val localOrigin = pose.relative(ShellPose(origin)).position
                val localDirection = pose.rotation.conjugate().rotateVector(direction) / pose.scale
                val denominator = Vector3.dot(side.normal,localDirection)
                if (denominator >= 0f) null else {
                    val t = (side.planeDepth(half,patch) - Vector3.dot(side.normal,localOrigin)) / denominator
                    val localPoint = localOrigin + localDirection * t
                    if (t in 0f..distance && side.containsPoint(localPoint,half,patch))
                        SceneSurfaceHit(origin + direction*t,pose.rotation.rotateVector(side.normal)) else null
                }
            }
        }
    }
    var onBindingChanged: ((String, PropBinding?) -> Unit)? = null
    private val targets = mutableMapOf<String,Target>()
    private val bindings = mutableMapOf<String,PropBinding>()
    private val followers = mutableMapOf<String,(ShellPose) -> Unit>()
    private var candidate: Target? = null
    private var face: CuboidFace? = null

    fun add(id: String, half: Vector3, pose: ShellPose, patch: DeskPropPatch? = null) { targets[id] = Target(id,half,pose,patch) }
    fun move(id: String, pose: ShellPose) {
        val target = targets[id] ?: return
        target.pose = pose
        for ((key,binding) in bindings) if (binding.propId == id) followers[key]?.invoke(binding.resolve(pose))
    }
    fun delete(id: String, persist: Boolean = true) {
        val removed = targets.remove(id) ?: return
        if (candidate === removed) clearPreview()
        remove(removed.key, persist)
        val children = bindings.filterValues { it.propId == id }.keys
        for (child in children) remove(child, persist)
    }
    fun snapshot() = bindings.toMap()
    fun load(saved: Map<String,PropBinding>) {
        clearPreview()
        bindings.clear()
        followers.clear()
        for ((key,binding) in saved) loadBinding(key,binding)
    }
    /** Restore one relation when its supporting instance is ready, without replacing live followers. */
    fun loadBinding(key: String, binding: PropBinding): Boolean {
        val target = targets[binding.propId] ?: return false
        if (descendsFrom(target,key)) return false
        bindings[key] = binding
        return true
    }
    private fun descendsFrom(target: Target, key: String): Boolean {
        var current: Target? = target
        while (current != null) {
            if (current.key == key) return true
            current = bindings[current.key]?.let { targets[it.propId] }
        }
        return false
    }
    fun attachedToTree(key: String, propId: String) =
        bindings[key]?.let { targets[it.propId] }?.let { descendsFrom(it,"prop:$propId") } == true
    fun bound(key: String) = key in bindings
    /** An empty preview means free, even if pickup temporarily suspended a committed binding. */
    fun presentedKind(key: String, previewing: Boolean): DeskPropKind? =
        (if (previewing) candidate else bindings[key]?.let { targets[it.propId] })?.patch?.kind
    val previewTargetName get() = candidate?.let { it.patch?.kind?.name ?: "CUBOID" }
    fun restore(key: String, show: (ShellPose) -> Unit): AutoCloseable? {
        val binding = bindings[key] ?: return null
        val target = targets.getValue(binding.propId)
        followers[key] = show
        show(binding.resolve(target.pose))
        return AutoCloseable { followers.remove(key,show) }
    }
    fun remove(key: String, persist: Boolean = true) {
        followers.remove(key)
        if (bindings.remove(key) != null && persist) onBindingChanged?.invoke(key, null)
    }
    fun clearPreview() { candidate = null; face = null }
    fun begin(key: String) {
        clearPreview()
        val binding = bindings[key] ?: return
        val target = targets[binding.propId] ?: return
        if (target.patch != null) { candidate = target; face = binding.face }
    }
    val previewContact get() = candidate?.let { it.id to face }
    val contacting get() = candidate != null
    fun preview(key: String, free: ShellPose, body: MountBody, previous: ShellPose? = null): ShellPose {
        val held = candidate
        val heldFace = face
        if (held != null && heldFace != null && !descendsFrom(held,key)) {
            body.contact(held.patch?.kind,heldFace)?.let { mount ->
                val local = mount.surface(held.pose.relative(free))
                val gap = heldFace.gap(local,mount.bounds,held.half,held.patch)
                val inward = held.patch != null && gap * held.pose.scale <= CONTACT_EPSILON
                if (inward || abs(gap) * held.pose.scale <= .13f)
                    heldFace.project(local,mount,held.half,gap,held.patch,allowOverhang = inward)?.let { return held.pose.compose(mount.body(it)) }
            }
        }
        clearPreview()
        var nearest = .075f
        var firstHit = Float.POSITIVE_INFINITY
        var result = free
        for (target in targets.values) {
            if (descendsFrom(target,key)) continue
            val freeLocal = target.pose.relative(free)
            for (side in target.sides) {
                val mount = body.contact(target.patch?.kind,side) ?: continue
                val local = mount.surface(freeLocal)
                val gap = side.gap(local,mount.bounds,target.half,target.patch)
                val distance = abs(gap) * target.pose.scale
                val patch = target.patch
                val crossed = patch != null && previous != null && gap * target.pose.scale <= CONTACT_EPSILON
                if (!crossed && (firstHit.isFinite() || distance > nearest)) continue
                var hit = Float.POSITIVE_INFINITY
                if (patch != null) {
                    val epsilon = CONTACT_EPSILON / target.pose.scale
                    if (previous == null) {
                        if (gap < -epsilon) continue
                    } else {
                        // Signed gaps use the same mounted foot/back and scale as the final pose.
                        // The start is the last actual pose, never a raw intention behind a stop.
                        val from = mount.surface(target.pose.relative(previous))
                        val before = side.gap(from,mount.bounds,target.half,patch)
                        if (before < -epsilon) continue
                        if (crossed) {
                            // In-plane travel can arrive from beside the rim. Only an endpoint
                            // beyond the plane needs a swept overlap before it can be brought back.
                            hit = if (gap >= -epsilon) 1f else if (before <= epsilon) 0f else before / (before-gap)
                            if (hit >= firstHit) continue
                            if (hit < 1f) {
                                val at = if (hit == 0f) from else interpolateContact(from,local,hit)
                                if (side.project(at,mount,target.half,side.gap(at,mount.bounds,target.half,patch),patch,
                                        allowOverhang = true) == null) continue
                            }
                        } else if (gap > epsilon && (gap > before + epsilon || previous == free)) continue
                    }
                }
                val projected = side.project(local,mount,target.half,gap,patch,allowOverhang = crossed) ?: continue
                firstHit = hit
                nearest = distance; result = target.pose.compose(mount.body(projected))
                candidate = target; face = side
            }
        }
        return result
    }

    /** Read the same actual candidate used by preview/finish. The visual source cannot create a contact. */
    fun contactPreview(pose: ShellPose, body: MountBody): PropContactPreview? {
        val target = candidate ?: return null
        val side = face ?: return null
        val mount = body.contact(target.patch?.kind,side) ?: return null
        // A blocking-only contact must not display the attachment-success preview.
        if (side.supportFailure(mount.surface(target.pose.relative(pose)),mount,target.half,.004f / target.pose.scale,target.patch) != null) return null
        val normal = target.pose.rotation.rotateVector(side.normal)
        val contact = pose.position + pose.rotation.rotateVector(mount.anchor * pose.scale)
        val plane = target.pose.compose(ShellPose(side.normal * side.planeDepth(target.half,target.patch))).position
        val center = contact - normal * Vector3.dot(contact-plane,normal)
        val radius = (mount.bounds.max-mount.bounds.min).length() * .5f * pose.scale + .24f
        val kind = if (side.normal.y == 0f) SceneFace.WALL else SceneFace.FLOOR
        return PropContactPreview(target.previewSource(side),SceneContactPatch(kind,center,normal,radius))
    }

    /** Interpolate the swept footprint only at its plane crossing. Shortest-arc quaternion
     * blending avoids a sign flip changing which end of a rotating foot reaches the edge. */
    private fun interpolateContact(from: ShellPose, to: ShellPose, t: Float): ShellPose {
        val a = from.rotation; val b = to.rotation
        val u = 1f - t
        val v = if (a.x*b.x + a.y*b.y + a.z*b.z + a.w*b.w < 0f) -t else t
        return ShellPose(from.position*u + to.position*t,
            Quat(a.x*u+b.x*v,a.y*u+b.y*v,a.z*u+b.z*v,a.w*u+b.w*v).normalize(), from.scale*u + to.scale*t)
    }
    private companion object { const val CONTACT_EPSILON = 1e-5f }
    fun finish(key: String, pose: ShellPose, body: MountBody): PropDrop {
        val target = candidate; val side = face
        clearPreview()
        val result = when {
            target == null || side == null -> PropDrop.NO_CANDIDATE
            descendsFrom(target,key) -> PropDrop.INELIGIBLE
            else -> bind(key,target,side,pose,body)
        }
        if (result != PropDrop.BOUND) remove(key)
        return result
    }
    fun adjust(key: String, pose: ShellPose, body: MountBody) {
        val binding = bindings[key] ?: return
        val target = targets.getValue(binding.propId)
        if (bind(key,target,binding.face,pose,body) != PropDrop.BOUND) remove(key)
    }
    private fun bind(key: String, target: Target, side: CuboidFace, pose: ShellPose, body: MountBody): PropDrop {
        val mount = body.contact(target.patch?.kind,side) ?: return PropDrop.INELIGIBLE
        side.supportFailure(mount.surface(target.pose.relative(pose)),mount,target.half,.004f / target.pose.scale,target.patch)?.let { return it }
        val binding = PropBinding.at(target.id,side,target.pose,pose,mount.anchor)
        bindings[key] = binding
        onBindingChanged?.invoke(key, binding.takeIf { target.patch != null })
        return PropDrop.BOUND
    }
}
