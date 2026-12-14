package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.*

/** Independent flat m×n body packing for each fixed dome; only the active dome presents windows. */
internal class ShellCanopyLayout : ShellLayoutStrategy {
    override fun plan(input: ShellLayoutInput): ShellPlanResult {
        val surface=input.preferences.canopySurface
        val windows=LinkedHashMap<WindowId,ShellPlannedWindow>()
        val mutations=ArrayList<WindowMetadataMutation>()
        val automatic = HashSet<WindowId>()
        val normalized=input.target.canopy.map {member ->
            val fact=input.facts[member.id] ?: return ShellPlanResult.Rejected(ShellPlanRejection.UNKNOWN_WINDOW,listOf(member.id))
            if(!fact.constraintsValid)return ShellPlanResult.Rejected(ShellPlanRejection.INVALID_CONSTRAINTS,listOf(member.id))
            val home = input.source.membership[member.id] as? ShellMembership.Canopy
            // Automatic additions require a gap, but two hand-positioned homes may share an edge.
            if (home?.workspace != member.workspace && (home != null || member.contentSize == null))
                automatic += member.id
            val requested = input.canopyEdit?.takeIf { it.id == member.id }?.size
            val cold = home?.workspace != input.source.activeCanopy || fact.minimized ||
                input.geometrySource?.windows?.get(member.id)?.interactive == false
            // A cold page can still have the other mode's last frame. Keep its pixel target until
            // the page is presented; a live body's subsequent native size changes take precedence.
            val saved = member.contentSize?.takeIf { cold && it.width in fact.sizing.minWidth..fact.sizing.maxWidth &&
                it.height in fact.sizing.minHeight..fact.sizing.maxHeight }
            val size = when {
                requested != null -> ShellTilingLayout.contentSize(fact, requested.width.toDouble() / fact.pixelsPerMeter,
                    requested.height.toDouble() / fact.pixelsPerMeter, input.allowResize)
                saved != null -> fact.resizePolicy.constrain(fact.sizing, saved.width, saved.height)
                    .let { if (it.width == saved.width && it.height == saved.height) saved else ShellContentSize(it.width, it.height) }
                else -> ShellContentSize(fact.sizing.width, fact.sizing.height)
            }
            ShellCanopyBounds.confine(member.copy(
                width=span(size.width.toDouble()/fact.pixelsPerMeter),
                height=span(size.height.toDouble()/fact.pixelsPerMeter), contentSize = size))
                ?: return ShellPlanResult.Rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT,listOf(member.id))
        }
        val edit=input.canopyEdit
        val insertion = input.canopyInsertion
        val members = ArrayList<ShellCanopyMember>(normalized.size)
        for (workspace in ShellCanopyWorkspace.entries) {
            val group = normalized.filter { it.workspace == workspace }
            val source = input.source.topology.canopyByWorkspace[workspace].orEmpty()
            val packed = when {
                edit != null && group.any { it.id == edit.id } -> ShellCanopyPacking.edit(source, group, edit.id, edit.drag)
                insertion != null && group.any { it.id == insertion.id } -> ShellCanopyPacking.insert(source, group, insertion.id, insertion.drag)
                else -> ShellCanopyPacking.restore(group, automatic)
            } ?: return ShellPlanResult.Rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT,group.map {it.id})
            members += packed
        }
        for(slot in members) {
            val fact = input.facts.getValue(slot.id)
            val size = if (fact.minimized || !input.allowResize) ShellContentSize(fact.sizing.width, fact.sizing.height)
                else checkNotNull(slot.contentSize)
            val width=size.width.toDouble()/fact.pixelsPerMeter
            val height=size.height.toDouble()/fact.pixelsPerMeter
            val rect=ShellRect((slot.x+slot.width/2.0)*surface.step,(slot.y+slot.height/2.0)*surface.step,width,height)
            val active = slot.workspace == input.target.activeCanopy
            val visible = active && !fact.minimized
            val pose = if (active) input.reference.compose(surface.regionPose(slot.x, slot.y, slot.width, slot.height)) else null
            windows[slot.id]=ShellPlannedWindow(slot.id,rect,size,pose,visible,
                visibility=if(visible)1f else 0f)
            mutations+=WindowMetadataMutation.Put(slot.id,ShellMetadata.canopyLayout,slot)
        }
        val target=input.target.withTopology(canopy=members)
        return ShellPlanResult.Success(ShellDesktopPlan(input.source.revision,input.metadataRevision,target,windows,
            windows.keys,mutations,input.reference,input.preferences))
    }

    companion object {
        fun resizeFromCorner(member: ShellCanopyMember,resizeX: Int,resizeY: Int,width: Double,height: Double): ShellCanopyMember {
            val fixedX=member.x + if(resizeX<0)member.width else 0.0
            val fixedY=member.y + if(resizeY<0)member.height else 0.0
            val w=min(width,if(resizeX<0)fixedX-ShellCanopyBounds.LEFT else ShellCanopyBounds.RIGHT-fixedX)
            val h=min(height,if(resizeY<0)fixedY-ShellCanopyBounds.BOTTOM else ShellCanopyBounds.TOP-fixedY)
            return member.copy(x=if(resizeX<0)fixedX-w else fixedX,y=if(resizeY<0)fixedY-h else fixedY,
                width=w,height=h)
        }

        fun span(meters: Double)=ceil(meters/ShellDesktopDefaults.SNAP_STEP_M)
        fun member(id: WindowId, fact: ShellWindowFacts, workspace: ShellCanopyWorkspace = ShellCanopyWorkspace.FIRST,
            size: ShellContentSize? = null): ShellCanopyMember {
            val w = span(size?.width?.toDouble()?.div(fact.pixelsPerMeter) ?: fact.widthM)
            val h = span(size?.height?.toDouble()?.div(fact.pixelsPerMeter) ?: fact.heightM)
            return ShellCanopyMember(id, -floor(w/2), -floor(h/2), w, h, workspace, size)
        }

        /** Central-first finite spiral, preserving the existing one-cell gap for automatic adds. */
        fun place(member: ShellCanopyMember,occupied: List<ShellCanopyMember>): ShellCanopyMember? {
            val bounded=ShellCanopyBounds.confine(member)?:return null
            fun clear(x: Double,y: Double)=occupied.none {other ->
                x<other.x+other.width+1 && x+bounded.width+1>other.x &&
                    y<other.y+other.height+1 && y+bounded.height+1>other.y}
            if(clear(bounded.x,bounded.y))return bounded
            val cx=-floor(bounded.width/2);val cy=-floor(bounded.height/2)
            val maxRing=ceil(maxOf(abs(ShellCanopyBounds.LEFT-cx),abs(ShellCanopyBounds.RIGHT-member.width-cx),
                abs(ShellCanopyBounds.BOTTOM-cy),abs(ShellCanopyBounds.TOP-member.height-cy))).toInt()
            for(ring in 0..maxRing) {
                for(dx in -ring..ring)for(dy in -ring..ring) {
                    if(abs(dx)!=ring && abs(dy)!=ring)continue
                    val candidate=bounded.copy(x=cx+dx,y=cy+dy)
                    if(ShellCanopyBounds.contains(candidate) && clear(candidate.x,candidate.y))return candidate
                }
            }
            return null
        }
    }
}

/** The axis of the actual surface of revolution, expressed in Stage owner coordinates.
 * A positive turn moves the front point left. Every member keeps its exact radius and pitch.
 */
internal data class ShellCanopyOrbit(val center: Vector3, val axis: Vector3, val pageAngle: Float) {
    fun pose(base: ShellPose, offsetPages: Float): ShellPose {
        if (offsetPages == 0f) return base
        val rotation = Quat(axis, pageAngle * offsetPages)
        return base.copy(position = center + rotation.rotateVector(base.position - center),
            rotation = rotation.times(base.rotation).normalize())
    }

    // Keep the whole visible page opaque until it sweeps toward the side/back of the scene.
    // The remote page is hidden, including at angles beyond a full revolution.
    fun visibility(offsetPages: Float): Float {
        val edge = ((abs(offsetPages) - .72f) / .28f).coerceIn(0f,1f)
        return 1f - edge * edge * (3f - 2f * edge)
    }
}

internal fun shellCanopyOrbit(previous: ShellDesktopPlan?, next: ShellDesktopPlan): ShellCanopyOrbit? {
    if (previous?.topology?.mode != ShellDesktopMode.CANOPY || next.topology.mode != ShellDesktopMode.CANOPY ||
        previous.topology.activeCanopy == next.topology.activeCanopy) return null
    val surface = next.preferences.canopySurface
    val center = next.reference.compose(ShellPose(Vector3(0f,0f,surface.radius.toFloat()))).position
    val axis = next.reference.rotation.rotateVector(Vector3(0f,1f,0f))
    // Fit the real canopy's angular footprint; a half-turn is sufficient even for a wider dome.
    val angle = min(PI,ShellCanopyBounds.WIDTH * surface.step / surface.radius).toFloat()
    return ShellCanopyOrbit(center,axis,angle)
}
