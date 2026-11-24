package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PassthroughOutlineShapeTest {
    @Test fun clickingRenewsTheThreeSecondCornerDisplay() {
        val reveal = PassthroughCornerReveal()
        val threeSeconds = 3_000_000_000L
        assertFalse(reveal.visible(0L))
        reveal.begin(0L)
        assertTrue(reveal.visible(threeSeconds - 1L))
        assertFalse(reveal.visible(threeSeconds))
        reveal.begin(threeSeconds)
        assertTrue(reveal.visible(threeSeconds + 1L))
        reveal.clear()
        assertFalse(reveal.visible(threeSeconds + 1L))
    }

    @Test fun aHandDrawnOpeningFacesTheEyeAndPreservesTheTracedRays() {
        val eye = Vector3(.12f, 1.6f, -.21f)
        for (side in listOf(-1f, 1f)) {
            val view = PassthroughView(eye, EnvironmentCutoutDirection(-side * .5f, .18f))
            val rotation = view.direction.rotation()
            val centerX = side * .29f
            val centerY = -.14f
            val outline = listOf(-.13f to -.08f, .13f to -.08f, .04f to .08f)
            val stroke = outline.mapIndexed { index, (x, y) ->
                eye + rotation.rotateVector(Vector3(centerX + x, centerY + y, -1f)) * (.3f + index * .08f)
            }
            val fitted = checkNotNull(fitPassthroughStroke(view, stroke))
            val inverse = rotation.conjugate()
            for (opening in listOf(fitted, fitted.copy(distance = .73f))) {
                assertFacesEye(opening)
                val rays = opening.worldOutline().map { point ->
                    val local = inverse.rotateVector(point - eye)
                    local / -local.z
                }
                for ((x, y) in outline) assertTrue(rays.any {
                    kotlin.math.abs(it.x - centerX - x) < .0001f && kotlin.math.abs(it.y - centerY - y) < .0001f
                })
            }
        }
    }

    @Test fun dragKeepsItsOrbitRadiusAndTurnsTheFaceInBothAxes() {
        val origin = Vector3(.15f, 1.65f, -.22f)
        val start = EnvironmentCutoutOpening(origin, EnvironmentCutoutDirection(.21f, -.14f), .63f, 14f, 9f)
        for ((x, y) in listOf(-.35f to -.22f, .35f to .22f, -.35f to .22f, .35f to -.22f)) {
            val moved = start.moveAlongOrbit(Vector3(x, y, 0f))
            assertEquals(start.origin, moved.origin)
            assertEquals(start.halfWidth, moved.halfWidth, .0001f)
            assertEquals(start.halfHeight, moved.halfHeight, .0001f)
            assertFacesEye(moved)
            val aim = start.rotation.conjugate().rotateVector(moved.center - origin)
            assertEquals(x / start.distance, aim.x / -aim.z, .0001f)
            assertEquals(y / start.distance, aim.y / -aim.z, .0001f)
        }
    }

    @Test fun offsetWindowsKeepTheirRadialOpeningsInTheMask() {
        val start = EnvironmentCutoutOpening(Vector3.ZERO, EnvironmentCutoutDirection(0f, 0f), .5f, 14f, 9f)
        val left = start.moveAlongOrbit(Vector3(-.15f, 0f, 0f))
        val right = start.moveAlongOrbit(Vector3(.15f, 0f, 0f))
        for (openings in listOf(listOf(left), listOf(left, right))) {
            val mask = EnvironmentCutoutUnion.mesh(openings, Vector3.ZERO)
            assertTrue(hitsMask(mask, Vector3(0f, 0f, -.5f)))
            for (opening in openings) {
                assertFacesEye(opening)
                assertFalse(hitsMask(mask, opening.center))
                assertTrue(hitsMask(mask, opening.center + Vector3(0f, opening.halfHeight * 1.2f, 0f)))
            }
        }
    }

    @Test fun tiltedRectangleWithSoftCornersStillHasFourCorners() {
        // Start partway down a side and release before quite reaching the start.
        val outline = listOf(0f to -.6f, .84f to -.61f, .99f to -.47f, 1f to .44f,
            .85f to .58f, -.84f to .6f, -1f to .46f, -.98f to -.44f, -.83f to -.59f, -.15f to -.6f)
            .map { (x, y) -> tilted(x + y * .15f, y) }

        assertTrue(fit(outline).resemblesRectangle(1f, 1f))
    }

    @Test fun narrowTiltedCurveRetainsItsOwnPolygon() {
        val outline = List(96) { index ->
            val angle = 2 * PI * index / 96
            tilted(cos(angle).toFloat(), sin(angle).toFloat() * .27f)
        }

        assertFalse(fit(outline).resemblesRectangle(1f, 1f))
    }

    @Test fun triangleDoesNotSnapToRectangle() {
        val triangle = polygon(-1f to -1f, 1f to -1f, 0f to 1f)
        assertFalse(triangle.resemblesRectangle(1f, 1f))
        assertEquals(2.0, triangle.area, .0001)
    }

    @Test fun theNotchIsFilledByTheConvexOpening() {
        val shape = polygon(-1f to -1f, 1f to -1f, 1f to 0f, 0f to 0f, 0f to 1f, -1f to 1f)
        assertEquals(3.5, shape.area, .0001)
        assertTrue(shape.contains(.2f, .3f))
        assertFalse(shape.contains(.8f, .8f))
        val opening = EnvironmentCutoutOpening(Vector3.ZERO, EnvironmentCutoutDirection(0f, 0f), .5f, 20f, 20f, shape)
        val mask = EnvironmentCutoutUnion.mesh(listOf(opening), Vector3.ZERO)
        assertFalse(hitsMask(mask, Vector3(.2f * opening.halfWidth, .3f * opening.halfHeight, -.5f)))
        assertTrue(hitsMask(mask, Vector3(.8f * opening.halfWidth, .8f * opening.halfHeight, -.5f)))
    }

    @Test fun aSmallCrossingLoopCannotExpandTheOuterCorner() {
        val stroke = listOf(-1f to -1f, 1f to -1f, 1f to 1.03f, 1.12f to 1.12f, 1.22f to 1.02f,
            1.13f to .91f, .92f to 1f, .2f to 1f, -1f to 1f)
        for (start in listOf(0, 4)) {
            val shape = polygon(*(stroke.drop(start) + stroke.take(start)).toTypedArray())
            assertEquals(1f, shape.outline.maxOf { it.x }, .0001f)
            assertTrue(shape.resemblesRectangle(1f, 1f))
        }
    }

    @Test fun theShapeFactoryClosesCrossedAndRepeatedInputAsOneConvexBoundary() {
        val outline = listOf(-1f to -1f, 1f to 1f, 0f to 0f, -1f to 1f, 1f to -1f, -1f to -1f)
            .map { (x, y) -> Vector3(x, y, 0f) }
        val shape = checkNotNull(PassthroughPolygon.fromOutline(outline))
        assertEquals(4, shape.outline.size)
        assertEquals(4.0, shape.area, .0001)
        assertTrue(shape.contains(.8f, .8f))
    }

    @Test fun aSingleMaskHasOnlyTheOpeningBoundary() {
        val shape = polygon(-1f to -1f, 1f to -1f, 1f to -.6f, .65f to -.35f, -.85f to 1f)
        val opening = EnvironmentCutoutOpening(Vector3.ZERO, EnvironmentCutoutDirection(0f, 0f), .5f, 20f, 20f, shape)
        val mask = EnvironmentCutoutUnion.mesh(listOf(opening), Vector3.ZERO)
        val edgeCounts = mask.triangleIndices.chunked(3).flatMap { (a, b, c) ->
            listOf(a to b, b to c, c to a).map { (first, second) -> minOf(first, second) to maxOf(first, second) }
        }.groupingBy { it }.eachCount()
        assertTrue(edgeCounts.values.all { it in 1..2 })
        val rim = edgeCounts.filterValues { it == 1 }.keys
        assertTrue(rim.size >= shape.outline.size)
        val neighbors = (rim + rim.map { (a, b) -> b to a }).groupBy({ it.first }, { it.second })
        assertTrue(neighbors.values.all { it.size == 2 })
        val remaining = neighbors.keys.toMutableSet()
        var current = remaining.first()
        while (remaining.remove(current)) {
            assertEquals(-opening.distance, mask.positions[current].z, .00001f)
            current = neighbors.getValue(current).firstOrNull { it in remaining } ?: break
        }
        assertTrue(remaining.isEmpty())
        for (eye in listOf(Vector3(-.03f, 0f, 0f), Vector3(.03f, 0f, 0f))) {
            val target = Vector3(shape.center.x * opening.halfWidth, shape.center.y * opening.halfHeight, -.5f)
            assertFalse(hitsMask(mask, target - eye, eye))
            val outside = Vector3(opening.halfWidth * 1.1f, opening.halfHeight * .5f, -.5f)
            assertTrue(hitsMask(mask, outside - eye, eye))
        }
    }

    @Test fun multipleWindowsCutTheirFullConvexBoundaries() {
        val shape = polygon(-1f to -1f, 1f to -1f, 1f to 0f, 0f to 0f, 0f to 1f, -1f to 1f)
        val first = EnvironmentCutoutOpening(Vector3.ZERO, EnvironmentCutoutDirection(0f, 0f), .5f, 20f, 20f, shape)
        val second = first.copy(direction = EnvironmentCutoutDirection(.6f, 0f))
        val eye = Vector3(.04f, 0f, 0f)
        val mask = EnvironmentCutoutUnion.mesh(listOf(first, second), eye)
        for (opening in listOf(first, second)) {
            val point = opening.direction.rotation().rotateVector(Vector3(.2f * opening.halfWidth, .3f * opening.halfHeight, -.5f))
            assertFalse(hitsMask(mask, point - eye, eye))
        }
        val between = Vector3(tan(.3f) * .5f, 0f, -.5f)
        assertTrue(hitsMask(mask, between - eye, eye))
    }

    @Test fun aNearlyClosedLoopIsRemovedBeforeFitting() {
        val shape = polygon(-1f to -1f, 1f to -1f, 1f to 1f, 1.10f to 1.08f, 1.20f to 1.17f,
            1.10f to 1.25f, 1.025f to 1.035f, .86f to 1.06f, -1f to 1f)
        assertTrue(shape.outline.maxOf { it.x } < 1.04f)
        assertTrue(shape.outline.maxOf { it.y } < 1.07f)
        assertTrue(shape.resemblesRectangle(1f, 1f))
    }

    @Test fun theTipOfANarrowTriangleIsNotTreatedAsANearReturn() {
        val shape = polygon(-1f to -1f, 1f to -1f, .03f to .91f, 0f to 1f, -.03f to .91f)
        assertEquals(1f, shape.outline.maxOf { it.y }, .0001f)
    }

    @Test fun allFourDiagonalMarksFollowTheSlopedEdgesAtAnEqualGapAfterResize() {
        val diamond = polygon(-1f to 0f, 0f to -1f, 1f to 0f, 0f to 1f)
        val gap = .05f
        for ((width, height) in listOf(.4f to .4f, .6f to .25f)) {
            val outline = diamond.resizeOutline(width, height, gap)
            val marks = listOf(-1f to -1f, -1f to 1f, 1f to -1f, 1f to 1f).map { (x, y) -> outline.mark(x, y) }
            assertEquals(4, marks.map { it.anchor }.distinct().size)
            for (mark in marks) {
                val points = markPoints(mark)
                for (point in points + mark.anchor) {
                    val distance = (abs(point.x) / width + abs(point.y) / height - 1f) / hypot(1f / width, 1f / height)
                    assertEquals(gap, distance, .0001f)
                }
            }
        }
    }

    @Test fun aMarkerTurnsWithTheOuterCornerAndKeepsBothLegsClear() {
        val square = polygon(-1f to -1f, 1f to -1f, 1f to 1f, -1f to 1f)
        val mark = square.resizeOutline(.25f, .25f, .05f).mark(1f, 1f)
        val points = markPoints(mark)
        assertEquals(3, points.size)
        assertEquals(.30f, mark.anchor.x, .0001f)
        assertEquals(.30f, mark.anchor.y, .0001f)
        assertEquals(.30f, points.first().x, .0001f)
        assertEquals(.30f, points.last().y, .0001f)
        assertTrue(points.first().y < .29f && points.last().x < .29f)
    }

    @Test fun anAcuteCornerHasABoundedOuterJoin() {
        val triangle = polygon(-1f to -1f, 1f to 0f, -1f to 1f)
        val mark = triangle.resizeOutline(1f, .2f, .05f).mark(1f, 0f)
        assertEquals(1.10f, mark.anchor.x, .0001f)
        assertEquals(0f, mark.anchor.y, .0001f)
    }

    @Test fun riftBordersCloseWithoutCoveringTheOpening() {
        val shapes = listOf(
            polygon(-1f to -1f, 1f to -1f, 1f to 1f, -1f to 1f),
            polygon(-1f to -1f, 1f to 0f, -.85f to 1f),
        )
        for (shape in shapes) {
            val mesh = passthroughRiftBorderMesh(shape.outline.map { it * .14f }, .032f)
            assertEquals(mesh.positions.take(2), mesh.positions.takeLast(2))
            assertTrue(mesh.triangleIndices.isNotEmpty())
            for ((a, b, c) in mesh.triangleIndices.chunked(3)) {
                val middle = (mesh.positions[a] + mesh.positions[b] + mesh.positions[c]) / (.14f * 3f)
                assertFalse(shape.contains(middle.x, middle.y))
            }
        }
    }

    @Test fun theRiftTrailKeepsItsBrightStripOnTheActualStroke() {
        val stroke = listOf(Vector3(-.1f, .02f, -.5f), Vector3(0f, 0f, -.55f),
            Vector3(.11f, .05f, -.6f))
        val mesh = passthroughRiftTrailMesh(stroke, Vector3.ZERO)
        assertEquals(stroke, mesh.positions.filterIndexed { index, _ -> index % 3 == 1 })
        assertEquals(24, mesh.triangleIndices.size)
    }

    private fun markPoints(mark: PolygonResizeMark): List<Vector3> = mark.contours.single().map { (x, y) ->
        mark.anchor + Vector3((x - .5f) * PolygonResizeMark.TILE_M, (.5f - y) * PolygonResizeMark.TILE_M, 0f)
    }

    private fun assertFacesEye(opening: EnvironmentCutoutOpening) {
        val ray = opening.center - opening.origin
        assertEquals(opening.distance, sqrt(dot(ray, ray)), .0001f)
        // Entity +Z is its front. The viewer must lie straight ahead of the opening in its local frame.
        val viewer = opening.rotation.conjugate().rotateVector(opening.origin - opening.center)
        assertEquals(0f, viewer.x, .0001f)
        assertEquals(0f, viewer.y, .0001f)
        assertEquals(opening.distance, viewer.z, .0001f)
    }

    private fun polygon(vararg coordinates: Pair<Float, Float>) =
        fit(coordinates.map { (x, y) -> Vector3(x, y, 0f) })

    private fun fit(points: List<Vector3>) = checkNotNull(PassthroughPolygon.fromOutline(simplifyPassthroughStroke(points)))

    private fun tilted(x: Float, y: Float): Vector3 = Vector3((x - y) * .7071f, (x + y) * .7071f, 0f)

    private fun hitsMask(mesh: com.pico.spatial.core.ecs.resource.MeshModel, direction: Vector3, eye: Vector3 = Vector3.ZERO): Boolean {
        for ((a, b, c) in mesh.triangleIndices.chunked(3)) {
            val start = mesh.positions[a]
            val edgeA = mesh.positions[b] - start
            val edgeB = mesh.positions[c] - start
            val p = cross(direction, edgeB)
            val determinant = dot(edgeA, p)
            if (kotlin.math.abs(determinant) < .000001f) continue
            val offset = eye - start
            val u = dot(offset, p) / determinant
            val q = cross(offset, edgeA)
            val v = dot(direction, q) / determinant
            if (u >= 0f && v >= 0f && u + v <= 1f && dot(edgeB, q) / determinant > 0f) return true
        }
        return false
    }

    private fun dot(a: Vector3, b: Vector3) = a.x * b.x + a.y * b.y + a.z * b.z
    private fun cross(a: Vector3, b: Vector3) = Vector3(
        a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x,
    )
}
