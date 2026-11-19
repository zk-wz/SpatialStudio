package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlin.math.*

/** Flat m×n bodies fitted to one continuous dome, with no row/track viewport. */
internal class ShellCanopyLayout : ShellLayoutStrategy {
    override fun plan(input: ShellLayoutInput): ShellPlanResult {
        val surface=input.preferences.canopySurface
        val windows=LinkedHashMap<WindowId,ShellPlannedWindow>()
        val mutations=ArrayList<WindowMetadataMutation>()
        val sizes=LinkedHashMap<WindowId,ShellContentSize>()
        val normalized=input.target.canopy.map {member ->
            val fact=input.facts[member.id] ?: return ShellPlanResult.Rejected(ShellPlanRejection.UNKNOWN_WINDOW,listOf(member.id))
            if(!fact.constraintsValid)return ShellPlanResult.Rejected(ShellPlanRejection.INVALID_CONSTRAINTS,listOf(member.id))
            val requested=input.canopyEdit?.takeIf {it.id==member.id}?.size
            // Grid spans describe the reference only. Actual resize pixels come from the gesture.
            val size=ShellTilingLayout.contentSize(fact,
                requested?.width?.toDouble()?.div(fact.pixelsPerMeter) ?: fact.widthM,
                requested?.height?.toDouble()?.div(fact.pixelsPerMeter) ?: fact.heightM,
                input.allowResize && requested!=null)
            val slot=ShellCanopyBounds.confine(member.copy(
                width=span(size.width.toDouble()/fact.pixelsPerMeter),
                height=span(size.height.toDouble()/fact.pixelsPerMeter)))
                ?: return ShellPlanResult.Rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT,listOf(member.id))
            sizes[slot.id]=size
            slot
        }
        val edit=input.canopyEdit
        val insertion = input.canopyInsertion
        val members = (when {
            edit != null -> ShellCanopyPacking.edit(input.source.canopy, normalized, edit.id, edit.drag)
            insertion != null -> ShellCanopyPacking.insert(input.source.canopy, normalized, insertion.id, insertion.drag)
            else -> ShellCanopyPacking.restore(normalized)
        })
            ?: return ShellPlanResult.Rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT,input.target.canopy.map {it.id})
        for(slot in members) {
            val fact=input.facts.getValue(slot.id);val size=sizes.getValue(slot.id)
            val pose=surface.regionPose(slot.x,slot.y,slot.width,slot.height)
            val width=size.width.toDouble()/fact.pixelsPerMeter
            val height=size.height.toDouble()/fact.pixelsPerMeter
            val rect=ShellRect((slot.x+slot.width/2.0)*surface.step,(slot.y+slot.height/2.0)*surface.step,width,height)
            windows[slot.id]=ShellPlannedWindow(slot.id,rect,size,input.reference.compose(pose),!fact.minimized,
                visibility=if(fact.minimized)0f else 1f)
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
        fun member(id: WindowId,fact: ShellWindowFacts): ShellCanopyMember {
            val w=span(fact.widthM);val h=span(fact.heightM)
            return ShellCanopyMember(id,-floor(w/2),-floor(h/2),w,h)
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
