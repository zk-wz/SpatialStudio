package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import com.pico.spatial.core.math.Quat

/** A source face in its own tangent coordinates: +Z points from the contact into the body. */
internal class MountContact(val bounds: ContactBounds, private val surfaceTurn: Quat? = null, val roundFoot: Boolean = false, val settleOnTable: Boolean = false) {
    private val offset = (bounds.min + bounds.max) * .5f
    val anchor = Vector3(offset.x, offset.y, bounds.min.z).let { surfaceTurn?.rotateVector(it) ?: it }
    fun surface(body: ShellPose) = if (surfaceTurn != null) body.copy(rotation = body.rotation.times(surfaceTurn)) else body
    fun body(surface: ShellPose) = if (surfaceTurn != null) surface.copy(rotation = surface.rotation.times(surfaceTurn.conjugate()).normalize()) else surface

    companion object {
        // Canonical surface XY maps to body X/-Z, so its contact plane is the model's bottom Y.
        private val baseTurn = ModelSpatialDrag.rotationFromBasis(Vector3(1f,0f,0f), Vector3(0f,0f,-1f), Vector3(0f,1f,0f))
        fun bottom(box: ContactBounds, round: Boolean = false, settleOnTable: Boolean = false) = MountContact(ContactBounds(Vector3(box.min.x,-box.max.z,box.min.y),
            Vector3(box.max.x,-box.min.z,box.min.y)), surfaceTurn = baseTurn, roundFoot = round, settleOnTable = settleOnTable)
    }
}

/** Board coordinates in the original Y-up exchange; removing Stand did not translate either remaining mesh. */
internal object BlackboardGeometry {
    val bottom = ContactBounds(Vector3(-.43325f,.89534426f,-.02934522f), Vector3(.43325f,.89534426f,-.00315478f))
    val center = Vector3(0f,1.3583539f,.003654473f)
    val centerShift = center - Vector3(.000000868f,.9106818f,-.01545402f)
    const val BACK_Z = -.04429379f // Back of the hanging pin.
    const val WRITING_Z = -.0177042875f
}

/** Clock housing's near-base contact vertices, not the upper knob or widest curved edges.
 * Measured in the shipped Clock bundle's Y-up frame, with the lowest trim as the plane. */
internal object ClockContactGeometry {
    val bottom = ContactBounds(Vector3(-.1075f,0f,-.0189f),Vector3(.1026f,0f,.0189f))
}

/** Furniture/contact roles are independent of widget identity and of the furniture's collision box. */
internal class MountBody(private val wall: MountContact?, private val base: MountContact?,
    private val board: MountContact?, private val baseOnBlock: Boolean = false) {
    fun contact(target: DeskPropKind?, side: CuboidFace) = when (target) {
        DeskPropKind.TABLE -> base
        DeskPropKind.BLACKBOARD -> board
        null -> if (baseOnBlock && side == CuboidFace.TOP) base else wall
    }

    companion object {
        fun panel(bounds: ContactBounds, paper: Boolean) = MountContact(bounds).let { MountBody(it,null,if (paper) it else null) }
        fun model(model: PlacementModel, half: Vector3, center: Vector3, rigidBack: ContactBounds?): MountBody? {
            val box = ContactBounds(half * -1f, half)
            return when (model) {
                is PlacementModel.Widget -> {
                    if (model.kind == DeskWidgetKind.AUDIO_VISUALIZER) {
                        // The final ring and meter feet share the contact height, but the
                        // travelling light is not a physical supporting footprint.
                        val radius = AudioDiscShape.meterPickRadiusM
                        val y = AudioDiscShape.restHeightM
                        val bounds = ContactBounds(Vector3(-radius,y,-radius)-center,
                            Vector3(radius,y,radius)-center)
                        MountBody(null, MountContact.bottom(bounds, round = true, settleOnTable = true), null)
                    } else {
                        val back = MountContact(rigidBack ?: box)
                        val boardBack = when (model.kind) {
                            DeskWidgetKind.NOTEBOOK, DeskWidgetKind.CLOCK -> back
                            else -> null
                        }
                        val bottom = if (model.kind == DeskWidgetKind.CLOCK)
                            ContactBounds(ClockContactGeometry.bottom.min - center,ClockContactGeometry.bottom.max - center)
                            else box
                        MountBody(back, MountContact.bottom(bottom, settleOnTable = true), boardBack)
                    }
                }
                is PlacementModel.Prop -> {
                    // Use the pedestal disk or the board's lower frame edge, not its projecting chalk tray.
                    val foot = when (model.kind) {
                        DeskPropKind.TABLE -> ContactBounds(Vector3(-.214864f,0f,-.214864f), Vector3(.214864f,0f,.214864f))
                        DeskPropKind.BLACKBOARD -> BlackboardGeometry.bottom
                    }
                    val back = MountContact(box)
                    MountBody(back, MountContact.bottom(ContactBounds(foot.min-center, foot.max-center),round = model.kind == DeskPropKind.TABLE),
                        back, baseOnBlock = true)
                }
                PlacementModel.CUBOID -> MountBody(null, MountContact.bottom(box), MountContact(box))
                is PlacementModel.Imported -> null
            }
        }
    }
}

/** Measured in each authored prop's space; the Stage instance is visually centered. */
internal class DeskPropPatch(val kind: DeskPropKind, private val visualCenter: Vector3) {
    val side = if (kind == DeskPropKind.TABLE) CuboidFace.TOP else CuboidFace.FRONT
    // The paper lies 0.7 mm in front of the measured writing plane; coplanar triangles flicker in stereo.
    val depth = if (kind == DeskPropKind.TABLE) .790f - visualCenter.y else BlackboardGeometry.WRITING_Z + .0007f - visualCenter.z
    fun contains(p: Vector3, radius: Float = 0f): Boolean {
        val x = p.x + visualCenter.x
        return when (kind) {
            DeskPropKind.TABLE -> {
                val z = p.z + visualCenter.z
                val inset = TABLE_RADIUS - radius
                inset >= 0f && x*x + z*z <= inset*inset
            }
            DeskPropKind.BLACKBOARD -> x in -BOARD_HALF_WIDTH..BOARD_HALF_WIDTH && p.y + visualCenter.y in BOARD_BOTTOM..BOARD_TOP
        }
    }

    /** Overlap stops an inward push; only full containment is eligible for attachment. The
     * supplied footprint is aligned to our plane, so its X/Y are orthogonal tangents. */
    fun overlaps(surface: ShellPose, mount: MountContact): Boolean {
        val bounds = mount.bounds
        val origin = surface.position + visualCenter
        val scale = surface.scale
        if (kind == DeskPropKind.BLACKBOARD) {
            // The writing face aligns the paper's tangents with board-local +X/+Y.
            return origin.x + bounds.min.x * scale <= BOARD_HALF_WIDTH && origin.x + bounds.max.x * scale >= -BOARD_HALF_WIDTH &&
                origin.y + bounds.min.y * scale <= BOARD_TOP && origin.y + bounds.max.y * scale >= BOARD_BOTTOM
        }
        // Transform the cloth center into the foot's tangent frame; a rotated rectangular foot
        // meets the disk exactly when its closest point is within the cloth radius.
        val center = surface.rotation.conjugate().rotateVector(Vector3(-origin.x,0f,-origin.z)) * (1f / scale)
        var radius = TABLE_RADIUS / scale
        val dx: Float
        val dy: Float
        if (mount.roundFoot) {
            dx = center.x - (bounds.min.x + bounds.max.x) * .5f
            dy = center.y - (bounds.min.y + bounds.max.y) * .5f
            radius += (bounds.max.x - bounds.min.x) * .5f
        } else {
            dx = center.x - center.x.coerceIn(bounds.min.x,bounds.max.x)
            dy = center.y - center.y.coerceIn(bounds.min.y,bounds.max.y)
        }
        return dx*dx + dy*dy <= radius*radius
    }

    /** A centre already over the tabletop can settle inward to fully supported contact.
     * Keep the originally requested radial direction and use the very same containment
     * predicate as release; an overhanging corner alone never creates an attachment. */
    fun settle(surface: ShellPose, mount: MountContact, fits: (ShellPose) -> Boolean): ShellPose? {
        if (kind != DeskPropKind.TABLE || !mount.settleOnTable) return null
        val bounds = mount.bounds
        val midpoint = Vector3((bounds.min.x + bounds.max.x) * .5f,(bounds.min.y + bounds.max.y) * .5f,bounds.min.z)
        val contact = surface.compose(ShellPose(midpoint)).position
        if (!contains(contact)) return null
        val fromCenter = contact + visualCenter
        val toCenter = Vector3(-fromCenter.x,0f,-fromCenter.z)
        fun at(fraction: Float) = surface.copy(position = surface.position + toCenter * fraction)
        if (!fits(at(1f))) return null
        var unsupported = 0f
        var supported = 1f
        repeat(16) {
            val middle = (unsupported + supported) * .5f
            if (fits(at(middle))) supported = middle else unsupported = middle
        }
        return at(supported)
    }

    private companion object {
        // Flat glass top: 48-sided ring of radius .447m; inscribed supporting disk.
        const val TABLE_RADIUS = .446f
        const val BOARD_HALF_WIDTH = .46f
        const val BOARD_BOTTOM = .933f
        const val BOARD_TOP = 1.61f
    }
}
