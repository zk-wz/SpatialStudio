package com.zkwz.spatialstudio.windowhost

import kotlin.math.*

/** Arena-local X/Z simulation. +Z is each cuboid's marked front; yaw is in radians. */
internal class SandboxDuelSimulation(private val arenaRadius: Float, private val bodyRadius: Float) {
    data class Point(val x: Float, val z: Float)
    var player = Point(-.22f, .12f); private set
    var opponent = Point(.22f, -.12f); private set
    var playerYaw = 0f; private set
    var opponentYaw = 0f; private set
    private var orbit = -.5f
    private val limit = arenaRadius - bodyRadius - .012f

    init { require(limit > .35f) { "sandbox_arena_too_small" }; reset() }

    fun reset() {
        player = Point(-.22f, .12f)
        opponent = Point(.22f, -.12f)
        orbit = -.5f
        playerYaw = heading(player, opponent)
        opponentYaw = heading(opponent, player)
    }

    fun step(seconds: Float, stickX: Float, stickY: Float) {
        if (!seconds.isFinite() || seconds <= 0f) return
        val dt = seconds.coerceAtMost(.05f)
        val x = stickX.takeIf { it.isFinite() }?.coerceIn(-1f, 1f) ?: 0f
        val y = stickY.takeIf { it.isFinite() }?.coerceIn(-1f, 1f) ?: 0f
        val length = hypot(x, y)
        val magnitude = ((length - DEAD_ZONE) / (1f - DEAD_ZONE)).coerceIn(0f, 1f)
        if (length > DEAD_ZONE) {
            // Pushing the stick forward moves away from the viewer, along arena-local -Z.
            player = move(player, x / length * PLAYER_SPEED * magnitude * dt,
                -y / length * PLAYER_SPEED * magnitude * dt, opponent)
        }
        // Continuous patrol with a slowly changing radius, independent of either actor's yaw.
        orbit = (orbit + AI_SPEED / .34f * dt) % (2f * PI.toFloat())
        val radius = .32f + .045f * sin(orbit * 2f)
        val target = Point(cos(orbit) * radius, sin(orbit) * radius)
        val dx = target.x - opponent.x
        val dz = target.z - opponent.z
        val distance = hypot(dx, dz)
        if (distance > .0001f) {
            val scale = min(AI_SPEED * dt / distance, 1f)
            opponent = move(opponent, dx * scale, dz * scale, player)
        }
        val blend = 1f - exp(-14f * dt)
        playerYaw = turn(playerYaw, heading(player, opponent), blend)
        opponentYaw = turn(opponentYaw, heading(opponent, player), blend)
    }

    private fun move(from: Point, dx: Float, dz: Float, other: Point): Point {
        var next = Point(from.x + dx, from.z + dz)
        val radius = hypot(next.x, next.z)
        if (radius > limit) next = Point(next.x * limit / radius, next.z * limit / radius)
        // Conservative circles enclose the full rotated cuboid and its protruding face marker.
        // Reject penetration instead of pushing the other actor or teleporting either actor.
        return if (hypot(next.x - other.x, next.z - other.z) >= bodyRadius * 2f + .004f) next else from
    }

    private fun heading(from: Point, to: Point) = atan2(to.x - from.x, to.z - from.z)
    private fun turn(current: Float, target: Float, blend: Float): Float {
        val delta = atan2(sin(target - current), cos(target - current))
        val next = current + delta * blend
        return atan2(sin(next), cos(next))
    }

    companion object {
        const val PLAYER_SPEED = .24f
        const val AI_SPEED = .19f
        const val DEAD_ZONE = .16f
    }
}
