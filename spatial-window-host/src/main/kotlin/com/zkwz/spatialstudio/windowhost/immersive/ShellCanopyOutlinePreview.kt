package com.zkwz.spatialstudio.windowhost

internal data class ShellCanopyOutline(val reference: ShellPose, val preferences: DesktopPreferences,
    val member: ShellCanopyMember)

/** Interpolate grid coordinates before sampling the surface, so the border stays on the curve. */
internal class ShellCanopyOutlineMotion(initial: ShellCanopyMember) {
    private val x = ShellScalarMotion(initial.x.toFloat())
    private val y = ShellScalarMotion(initial.y.toFloat())
    private val width = ShellScalarMotion(initial.width.toFloat())
    private val height = ShellScalarMotion(initial.height.toFloat())

    fun target(member: ShellCanopyMember, now: Long, reduced: Boolean) {
        x.target(member.x.toFloat(), now, reduced)
        y.target(member.y.toFloat(), now, reduced)
        width.target(member.width.toFloat(), now, reduced)
        height.target(member.height.toFloat(), now, reduced)
    }

    fun sample(member: ShellCanopyMember, now: Long): ShellCanopyMember {
        x.tick(now); y.tick(now); width.tick(now); height.tick(now)
        return member.copy(x = x.value.toDouble(), y = y.value.toDouble(),
            width = width.value.toDouble(), height = height.value.toDouble())
    }
}

internal class ShellCanopyOutlinePreview(scene: ImmersiveScene) : AutoCloseable {
    private val mesh = ShellGridMeshPresentation(scene, "canopy-landing-outline", deformable = true, glassFace = true)
    private val fade = ShellPreviewFade()
    private var retained: ShellCanopyOutline? = null
    private var motion: ShellCanopyOutlineMotion? = null
    private var active = false
    val stackId get() = mesh.stackId
    val visible get() = mesh.visible

    fun target(value: ShellCanopyOutline?, now: Long, reduced: Boolean) {
        active = value != null
        if (value != null) {
            val previous = retained
            if (previous == null || previous.member.id != value.member.id || previous.reference != value.reference ||
                previous.preferences.canopyGeometryKey != value.preferences.canopyGeometryKey) {
                motion = ShellCanopyOutlineMotion(value.member)
            } else motion?.target(value.member, now, reduced)
            retained = value
        }
        fade.target(active, now, reduced)
        present(now)
    }

    fun present(now: Long) {
        val opacity = fade.sample(now)
        if (opacity == 0f) {
            mesh.updateOpacity(0f)
            if (!active) {
                retained = null
                motion = null
            }
            return
        }
        val target = retained ?: return
        val member = motion?.sample(target.member, now) ?: target.member
        mesh.update(target.preferences.canopyGeometryKey to member, target.reference, opacity) {
            target.preferences.canopySurface.previewFace(member)
        }
    }

    /** A fixed tutorial region uses the same curved mesh as the actual landing preview. */
    fun showLesson(value: ShellCanopyOutline?, opacity: Float) {
        if(value==null || opacity<=0f) {mesh.updateOpacity(0f);return}
        mesh.update(value.preferences.canopyGeometryKey to value.member,value.reference,opacity) {
            value.preferences.canopySurface.previewFace(value.member)
        }
    }

    fun clear() {
        active = false
        retained = null
        motion = null
        fade.clear()
        mesh.updateOpacity(0f)
    }

    override fun close() = mesh.close()
}
