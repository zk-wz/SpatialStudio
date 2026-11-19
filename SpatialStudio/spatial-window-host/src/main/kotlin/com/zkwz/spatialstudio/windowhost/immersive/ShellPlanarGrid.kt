package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import kotlin.math.floor

internal data class ShellPlanarMesh(val positions: List<Vector3>, val indices: List<Int>)

/** Input-free planar resize and landing feedback. */
internal object ShellPlanarGrid {
    const val MAX_QUADS = 16384

    private class MeshBuilder {
        val positions = ArrayList<Vector3>()
        val indices = ArrayList<Int>()

        fun quad(left: Double, right: Double, bottom: Double, top: Double) {
            val first = positions.size
            positions += Vector3(left.toFloat(), bottom.toFloat(), 0f)
            positions += Vector3(right.toFloat(), bottom.toFloat(), 0f)
            positions += Vector3(right.toFloat(), top.toFloat(), 0f)
            positions += Vector3(left.toFloat(), top.toFloat(), 0f)
            indices += first; indices += first + 1; indices += first + 2
            indices += first; indices += first + 2; indices += first + 3
        }

        fun build() = ShellPlanarMesh(positions, indices)
    }

    fun outline(width: Double, height: Double): ShellPlanarMesh {
        val x = width / 2
        val y = height / 2
        val halfLine = .0015
        return MeshBuilder().apply {
            quad(-x - halfLine, -x + halfLine, -y, y)
            quad(x - halfLine, x + halfLine, -y, y)
            quad(-x, x, -y - halfLine, -y + halfLine)
            quad(-x, x, y - halfLine, y + halfLine)
        }.build()
    }

    fun planeLines(u0: Double, u1: Double, y0: Double, y1: Double,
        step: Double, lineWidth: Double, maxQuads: Int = MAX_QUADS): ShellPlanarMesh? {
        if (!(u0 < u1) || !(y0 < y1)) return null
        if (!step.isFinite() || step <= 0.0) return null
        if (!lineWidth.isFinite() || lineWidth <= 0.0) return null
        val mesh = MeshBuilder()
        var quads = 0
        fun quad(left: Double,right: Double,bottom: Double,top: Double): Boolean {
            if (quads >= maxQuads) return false
            mesh.quad(left, right, bottom, top)
            quads++
            return true
        }
        val half=lineWidth/2
        var u=floor(u0/step)*step
        while(u<=u1+1e-9) {
            if(!quad(u-half,u+half,y0,y1))return null
            u+=step
        }
        var y=floor(y0/step)*step
        while(y<=y1+1e-9) {
            if(!quad(u0,u1,y-half,y+half))return null
            y+=step
        }
        return if (quads == 0) null else mesh.build()
    }
}
