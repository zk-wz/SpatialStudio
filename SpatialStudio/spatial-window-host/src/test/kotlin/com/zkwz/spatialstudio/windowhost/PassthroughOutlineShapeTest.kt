package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Transform
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.core.math.Vector4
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
    @Test fun drawingRequiresAStableNewPinchAndDoesNotSubmitOnOneOpenSample() {
        val latch = PassthroughPinchLatch()
        fun sample(pinch: PassthroughPinch?, ms: Long) = latch.update(pinch, ms * 1_000_000L)
        assertFalse(sample(PassthroughPinch.CLOSED, 0))
        assertFalse(sample(PassthroughPinch.OPEN, 20))
        assertFalse(sample(PassthroughPinch.CLOSED, 50))
        assertFalse(sample(PassthroughPinch.CLOSED, 140))
        assertFalse(sample(PassthroughPinch.OPEN, 150))
        assertFalse(sample(PassthroughPinch.OPEN, 270))
        assertFalse(sample(PassthroughPinch.CLOSED, 280))
        assertTrue(sample(PassthroughPinch.CLOSED, 360))
        assertTrue(sample(PassthroughPinch.OPEN, 370))
        assertTrue(sample(PassthroughPinch.CLOSED, 400))
        assertTrue(sample(null, 420))
        assertTrue(sample(PassthroughPinch.OPEN, 440))
        assertFalse(sample(PassthroughPinch.OPEN, 520))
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
                val rays = checkNotNull(opening.polygon).outline.map { vertex ->
                    val point = opening.center + opening.rotation.rotateVector(
                        Vector3(vertex.x * opening.halfWidth, vertex.y * opening.halfHeight, 0f))
                    val local = inverse.rotateVector(point - eye)
                    local / -local.z
                }
                for ((x, y) in outline) assertTrue(rays.any {
                    kotlin.math.abs(it.x - centerX - x) < .0001f && kotlin.math.abs(it.y - centerY - y) < .0001f
                })
            }
        }
    }

    @Test fun largeHandDrawnRectangleKeepsBothAngularDimensionsBeyondTheFormerCaps() {
        val view = PassthroughView(Vector3.ZERO, EnvironmentCutoutDirection(0f, 0f))
        val x = tan(Math.toRadians(40.0)).toFloat()
        val y = tan(Math.toRadians(30.0)).toFloat()
        val stroke = listOf(Vector3(-x, -y, -1f), Vector3(x, -y, -1f), Vector3(x, y, -1f), Vector3(-x, y, -1f))
            .map { it * .45f }
        val fitted = checkNotNull(fitPassthroughStroke(view, stroke))
        assertEquals(80f, fitted.widthDegrees, .001f)
        assertEquals(60f, fitted.heightDegrees, .001f)
        assertTrue(fitted.polygon == null)
        for (distance in listOf(.45f, .75f)) {
            val outline = fitted.copy(distance = distance).worldOutline()
            assertEquals(x, outline.maxOf { abs(it.x / -it.z) }, .0001f)
            assertEquals(y, outline.maxOf { abs(it.y / -it.z) }, .0001f)
        }
    }

    @Test fun largeConvexOutlinePreservesItsTracedRaysWithoutAspectCompression() {
        val view = PassthroughView(Vector3.ZERO, EnvironmentCutoutDirection(0f, 0f))
        val rays = listOf(Vector3(-.8f, -.5f, -1f), Vector3(.8f, -.5f, -1f), Vector3(.4f, .5f, -1f), Vector3(-.4f, .5f, -1f))
        val fitted = checkNotNull(fitPassthroughStroke(view, rays.map { it * .45f }))
        assertTrue(fitted.widthDegrees > 40f && fitted.heightDegrees > 30f)
        assertTrue(fitted.polygon != null)
        val opening = fitted.copy(distance = .65f)
        val outline = checkNotNull(opening.polygon).outline.map { vertex ->
            val point = opening.center + opening.rotation.rotateVector(
                Vector3(vertex.x * opening.halfWidth, vertex.y * opening.halfHeight, 0f))
            point / -point.z
        }
        for (ray in rays) assertTrue(outline.any {
            abs(ray.x - it.x) < .0001f && abs(ray.y - it.y) < .0001f
        })
    }

    @Test fun rectangleUsesLargeTangentCircularCornersAndKeepsItsSideExtents() {
        val square = listOf(Vector3(-.1f, -.1f, 0f), Vector3(.1f, -.1f, 0f),
            Vector3(.1f, .1f, 0f), Vector3(-.1f, .1f, 0f))
        val rounded = roundedConvexOutline(square, .06f)
        assertTrue(rounded.size >= 32)
        assertTrue(rounded.none { it in square })
        val center = Vector3(-.04f, -.04f, 0f)
        for (point in rounded.take(9)) {
            assertEquals(.06f, sqrt(dot(point - center, point - center)), .0001f)
        }
        assertEquals(.1f, rounded.maxOf { abs(it.x) }, .0001f)
        assertEquals(.1f, rounded.maxOf { abs(it.y) }, .0001f)
        for (i in rounded.indices) {
            val a = rounded[i]
            val b = rounded[(i + 1) % rounded.size]
            val c = rounded[(i + 2) % rounded.size]
            assertTrue(cross(b - a, c - b).z >= -.000001f)
        }
    }

    @Test fun irregularRoundedCornersStayInsideOriginalConvexOutlineAndShareTheSameWorldRim() {
        val control = polygon(-1f to -1f, 1f to -.9f, .9f to .4f, -.15f to 1f, -.95f to .2f)
        val opening = EnvironmentCutoutOpening(Vector3.ZERO, EnvironmentCutoutDirection(.15f, .1f),
            .5f, 35f, 22f, control)
        val outline = opening.outline
        assertTrue(outline.size > control.outline.size)
        for (point in outline) {
            for (i in control.outline.indices) {
                val a = control.outline[i]
                val b = control.outline[(i + 1) % control.outline.size]
                assertTrue(cross(b - a, point - a).z >= -.00001f)
            }
        }
        val world = opening.worldOutline()
        assertEquals(world, EnvironmentCutoutUnion.openingMesh(listOf(opening)).positions.drop(1))
        assertEquals(world, passthroughIdentificationMesh(opening).positions.take(world.size))
        assertEquals(world.size, opening.worldRim(.006f).size)
        assertEquals(9, opening.depthSamples().size)
        val moved = opening.copy(distance = .75f)
        opening.outline.zip(moved.outline).forEach { (a, b) ->
            assertTrue(sqrt(dot(a - b, a - b)) < .0001f)
        }
    }

    @Test fun widgetCutoutKeepsDepthAndAtlasCoordinatesInATransformedStageOwner() {
        val origin = Vector3(1.5f, -.4f, .7f)
        val yaw = Quat(Vector3(0f, 1f, 0f), .8f)
        val scale = Vector3(.7f, 1.2f, 1.5f)
        fun stage(p: Vector3) = origin + yaw.rotateVector(Vector3(p.x * scale.x, p.y * scale.y, p.z * scale.z))
        val frame = WidgetApertureFrame(Transform(origin, yaw, scale))
        val opening = EnvironmentCutoutOpening(Vector3(-.2f, 1.4f, -.05f), EnvironmentCutoutDirection(.35f, -.25f),
            .8f, 30f, 20f, presentationScale = .5f)
        val rows = frame.project(opening, -.3f, -.1f, .4f, .3f)
        // Off-centre texel (0.25, 0.75) on the half-open plane. Neither the tile nor the eye is at the origin.
        val hit = opening.center + opening.rotation.rotateVector(Vector3(-.10f, .0625f, 0f))
        fun value(row: Vector4, p: Vector3) = row.x * p.x + row.y * p.y + row.z * p.z + row.w
        assertEquals(.25f, value(rows.u, stage(hit)), .0001f)
        assertEquals(.75f, value(rows.v, stage(hit)), .0001f)
        val e = value(rows.plane, stage(opening.origin))
        fun intersection(fragment: Vector3) = e / (e - value(rows.plane, stage(fragment)))
        val ray = hit - opening.origin
        assertEquals(.5f, intersection(opening.origin + ray * 2f), .0001f) // behind: discard in the core
        assertEquals(2f, intersection(opening.origin + ray * .5f), .0001f) // in front: retain
    }

    @Test fun offsetWindowsKeepTheirRadialOpeningsInTheMask() {
        val start = EnvironmentCutoutOpening(Vector3.ZERO, EnvironmentCutoutDirection(0f, 0f), .5f, 14f, 9f)
        val left = start.copy(direction = EnvironmentCutoutDirection.fromOffset(Vector3(-.15f, 0f, -.5f)))
        val right = start.copy(direction = EnvironmentCutoutDirection.fromOffset(Vector3(.15f, 0f, -.5f)))
        for (openings in listOf(listOf(left), listOf(left, right))) {
            val mask = EnvironmentCutoutUnion.mesh(openings)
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
        val mask = EnvironmentCutoutUnion.mesh(listOf(opening))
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
        val mask = EnvironmentCutoutUnion.mesh(listOf(opening))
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
            assertEquals(-opening.distance, mask.positions[current].z, .0001f)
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

    @Test fun roundedSystemEnvironmentRimDoesNotGrowBranchesAcrossTheShell() {
        val control = polygon(-1f to -.9f, -.85f to -1f, .6f to -.92f, 1f to -.22f,
            .92f to .65f, .25f to 1f, -.83f to .80f)
        val rectangle = EnvironmentCutoutOpening(Vector3(.30f, 1.6f, -.15f),
            EnvironmentCutoutDirection(.78f, .23f), .5f, 66f, 45f)
        val polygon = rectangle.copy(direction = EnvironmentCutoutDirection(-.55f, -.36f),
            distance = .75f, widthDegrees = 42f, heightDegrees = 28f, polygon = control)
        for (base in listOf(rectangle, polygon)) {
            for (scale in listOf(.15f, .55f, 1f)) {
                val opening = base.copy(presentationScale = scale)
                val mask = EnvironmentCutoutUnion.mesh(listOf(opening))
                val counts = mask.triangleIndices.chunked(3).flatMap { (a, b, c) ->
                    listOf(a to b, b to c, c to a).map { (i, j) -> minOf(i, j) to maxOf(i, j) }
                }.groupingBy { it }.eachCount()
                assertTrue(counts.values.all { it in 1..2 })
                val rim = counts.filterValues { it == 1 }.keys
                assertTrue(rim.isNotEmpty())
                val neighbors = (rim + rim.map { (a, b) -> b to a }).groupBy({ it.first }, { it.second })
                assertTrue(neighbors.values.all { it.size == 2 })
                val remaining = neighbors.keys.toMutableSet()
                var current = remaining.first()
                while (remaining.remove(current)) {
                    val depth = dot(mask.positions[current] - opening.center, opening.forward)
                    assertEquals(0f, depth, .0001f)
                    current = neighbors.getValue(current).firstOrNull { it in remaining } ?: break
                }
                assertTrue(remaining.isEmpty())
                val outline = opening.worldOutline()
                for (corner in outline) assertTrue(neighbors.keys.any {
                    val delta = mask.positions[it] - corner
                    sqrt(dot(delta, delta)) < .0001f
                })
                if (scale == 1f) {
                    // Test a real ray on each side of the rounded boundary, for both eyes.
                    val interior = outline.reduce(Vector3::plus) / outline.size.toFloat()
                    for (i in outline.indices) {
                        val start = outline[i]
                        val end = outline[(i + 1) % outline.size]
                        val midpoint = (start + end) * .5f
                        val inward = interior - midpoint
                        val margin = inward * (.002f / sqrt(dot(inward, inward)))
                        for (right in listOf(false, true)) {
                            val eye = opening.creationStereoView.eye(right)
                            assertFalse(hitsMask(mask, midpoint + margin - eye, eye))
                            assertTrue(hitsMask(mask, midpoint - margin - eye, eye))
                        }
                    }
                }
            }
        }
    }

    @Test fun multipleWindowsCutTheirFullConvexBoundaries() {
        val shape = polygon(-1f to -1f, 1f to -1f, 1f to 0f, 0f to 0f, 0f to 1f, -1f to 1f)
        val first = EnvironmentCutoutOpening(Vector3.ZERO, EnvironmentCutoutDirection(0f, 0f), .5f, 20f, 20f, shape)
        val eye = Vector3(.04f, 0f, 0f)
        val second = first.copy(origin = eye, direction = EnvironmentCutoutDirection(.6f, 0f))
        val mask = EnvironmentCutoutUnion.mesh(listOf(first, second))
        for (opening in listOf(first, second)) {
            val origin = opening.creationStereoView.center
            val point = opening.origin + opening.direction.rotation().rotateVector(Vector3(.2f * opening.halfWidth, .3f * opening.halfHeight, -.5f))
            assertFalse(hitsMask(mask, point - origin, origin))
        }
        val between = Vector3(tan(.3f) * .5f, 0f, -.5f)
        assertTrue(hitsMask(mask, between))
    }

    @Test fun theMaskRetreatsBehindWorkspaceModelsOutsideTheActualOpening() {
        val first = EnvironmentCutoutOpening(Vector3.ZERO, EnvironmentCutoutDirection(0f, 0f), .5f, 20f, 20f)
        val second = first.copy(direction = EnvironmentCutoutDirection(.85f, 0f))
        for (openings in listOf(listOf(first), listOf(first, second))) {
            val mask = EnvironmentCutoutUnion.mesh(openings)
            // These rays used to hit the 0.5m extended plane and cut a nearby solid in half.
            for (ray in listOf(Vector3(-1.4f, 0f, -1f), Vector3(0f, 1.4f, -1f), Vector3(0f, -1.4f, -1f))) {
                val depth = firstMaskIntersection(mask, ray, Vector3.ZERO)
                assertTrue(depth.isFinite() && depth > 8f)
            }
            for (eye in listOf(Vector3(-.032f, 0f, 0f), Vector3(.032f, 0f, 0f))) {
                val justInside = Vector3(first.halfWidth * .9f, 0f, -first.distance)
                assertFalse(hitsMask(mask, justInside - eye, eye))
            }
        }
    }

    @Test fun bothEyesSeeTheSameMeasuredWorldRimAtDifferentDepths() {
        for (distance in listOf(.35f, .5f, .75f)) {
            val view = PassthroughStereoView(Vector3(.02f, 0f, .01f), Vector3(.064f, 0f, 0f))
            val opening = EnvironmentCutoutOpening(Vector3.ZERO, EnvironmentCutoutDirection(0f, 0f),
                distance, 20f, 20f, stereoView = view)
            val mask = EnvironmentCutoutUnion.mesh(listOf(opening))
            val near = mask.positions.filter { abs(it.z + distance) < .0003f }
            assertTrue(near.isNotEmpty())
            for (point in near) {
                assertTrue(abs(point.x) <= opening.halfWidth + .0003f)
                assertTrue(abs(point.y) <= opening.halfHeight + .0003f)
            }
            for (corner in opening.worldOutline()) {
                assertTrue(near.any { sqrt(dot(it - corner, it - corner)) < .0002f })
            }
            for (right in listOf(false, true)) {
                val eye = view.eye(right)
                val inside = Vector3(opening.halfWidth * .95f, 0f, -distance)
                val outside = Vector3(opening.halfWidth * 1.05f, 0f, -distance)
                assertFalse(hitsMask(mask, inside - eye, eye))
                assertTrue(hitsMask(mask, outside - eye, eye))
            }
        }
    }

    @Test fun fixedFlaredSidesDoNotOccludeRaysThroughTheNearOpeningDuringHeadTranslation() {
        for (distance in listOf(.35f, .5f, .75f)) {
            val opening = EnvironmentCutoutOpening(Vector3.ZERO, EnvironmentCutoutDirection(0f, 0f),
                distance, 35f, 25f)
            val mask = EnvironmentCutoutUnion.mesh(listOf(opening))
            for (right in listOf(false, true)) {
                val eye = opening.creationStereoView.eye(right)
                for (shift in listOf(Vector3(-.20f, 0f, 0f), Vector3(.20f, 0f, 0f),
                    Vector3(0f, -.20f, 0f), Vector3(0f, .20f, 0f), Vector3(.14f, .14f, -.10f),
                    Vector3(-.14f, -.14f, -.10f), Vector3(0f, 0f, .10f))) {
                    val moved = eye + shift
                    // Sample the rounded physical rim just inside each point, not the removed sharp corners.
                    for (rim in opening.worldOutline()) {
                        val point = opening.center + (rim - opening.center) * .92f
                        assertFalse(hitsMask(mask, point - moved, moved))
                    }
                    val outside = Vector3(1.1f * opening.halfWidth, 0f, -distance)
                    assertTrue(hitsMask(mask, outside - moved, moved))
                }
            }
        }
    }

    @Test fun addingARegionFromAnotherViewDoesNotMoveTheFirstRegion() {
        val first = EnvironmentCutoutOpening(Vector3.ZERO, EnvironmentCutoutDirection(0f, 0f), .5f, 20f, 20f)
        val second = first.copy(origin = Vector3(.3f, .2f, .1f), direction = EnvironmentCutoutDirection(.9f, 0f))
        val single = EnvironmentCutoutUnion.mesh(listOf(first))
        val multiple = EnvironmentCutoutUnion.mesh(listOf(first, second))
        for (x in listOf(-.19f, -.17f, 0f, .17f, .19f)) {
            val ray = Vector3(x, 0f, -1f)
            assertEquals(hitsMask(single, ray), hitsMask(multiple, ray))
        }
    }

    @Test fun directPhotoVstMeshCoversOnlyTheMeasuredOpeningForBothEyes() {
        val shape = polygon(-1f to -1f, 1f to -1f, 1f to .4f, 0f to 1f, -1f to .5f)
        for (distance in listOf(.35f, .5f, .75f)) {
            val opening = EnvironmentCutoutOpening(Vector3.ZERO, EnvironmentCutoutDirection(0f, 0f),
                distance, 30f, 26f, shape)
            val mesh = EnvironmentCutoutUnion.openingMesh(listOf(opening))
            assertEquals(opening.worldOutline(), mesh.positions.drop(1))
            assertEquals(opening.worldOutline().size * 3, mesh.triangleIndices.size)
            assertTrue(mesh.positions.all { abs(it.z + distance) < .0001f })
            for (right in listOf(false, true)) {
                val eye = opening.creationStereoView.eye(right)
                assertTrue(hitsMask(mesh, opening.center - eye, eye))
                val outside = Vector3(opening.halfWidth * 1.2f, 0f, -distance)
                assertFalse(hitsMask(mesh, outside - eye, eye))
            }
        }
    }

    @Test fun featherBandCoversOnlyTheTransitionAndShrinksWithTheRealOpening() {
        for (scale in listOf(1f, .4f)) {
            val opening = EnvironmentCutoutOpening(Vector3.ZERO, EnvironmentCutoutDirection(0f, 0f),
                .5f, 30f, 26f, presentationScale = scale)
            val mesh = environmentFeatherBand(listOf(opening))
            val uv = checkNotNull(mesh.uv0)
            val w = opening.halfWidth * scale
            val feather = minOf(.024f, .16f * minOf(opening.halfWidth, opening.halfHeight)) * scale
            for (right in listOf(false, true)) {
                val eye = opening.creationStereoView.eye(right)
                fun at(x: Float) = hitsMask(mesh, Vector3(x, 0f, -opening.distance) - eye, eye)
                assertFalse(at(w * .9f))
                assertTrue(at(w + feather * .5f))
                assertFalse(at(w + feather * 1.5f))
            }
            val edge = mesh.positions.indices.maxBy { mesh.positions[it].x }
            assertEquals(0f, uv[edge].x, 0f) // Outermost pixels leave the original scenery untouched.
            opening.worldOutline().forEach { assertEquals(1f, uv[mesh.positions.indexOf(it)].x, 0f) }
        }
    }

    @Test fun directPhotoVstMeshUsesFixedWorldRimsAndShrinksOnlyTheDeletedRegion() {
        val first = EnvironmentCutoutOpening(Vector3.ZERO, EnvironmentCutoutDirection(0f, 0f), .5f, 20f, 20f)
        val second = first.copy(origin = Vector3(.15f, .2f, .1f), distance = .75f,
            direction = EnvironmentCutoutDirection(.65f, 0f))
        val both = EnvironmentCutoutUnion.openingMesh(listOf(first, second))
        val contracted = EnvironmentCutoutUnion.openingMesh(listOf(first.copy(presentationScale = .4f), second))
        val firstEnd = first.worldOutline().size + 1
        assertEquals(first.worldOutline(), both.positions.subList(1, firstEnd))
        assertEquals(second.worldOutline(), both.positions.drop(firstEnd + 1))
        assertEquals(second.worldOutline(), contracted.positions.drop(firstEnd + 1))
        assertEquals(first.copy(presentationScale = .4f).worldOutline(), contracted.positions.subList(1, firstEnd))
        assertTrue(hitsMask(both, first.center))
        assertFalse(hitsMask(contracted, Vector3(first.halfWidth * .8f, 0f, -first.distance)))
    }

    @Test fun differentMeasuredDepthsKeepTheirOwnWorldRimsInOneMask() {
        val first = EnvironmentCutoutOpening(Vector3.ZERO, EnvironmentCutoutDirection(0f, 0f), .4f, 20f, 20f)
        val second = first.copy(origin = Vector3(.3f, .15f, .1f),
            direction = EnvironmentCutoutDirection(.9f, .05f), distance = .75f)
        val mask = EnvironmentCutoutUnion.mesh(listOf(first, second))
        for (opening in listOf(first, second)) {
            for (corner in opening.worldOutline()) {
                assertTrue(mask.positions.any { sqrt(dot(it - corner, it - corner)) < .0002f })
            }
            for (right in listOf(false, true)) {
                val eye = opening.creationStereoView.eye(right)
                assertFalse(hitsMask(mask, opening.center - eye, eye))
            }
        }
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

    @Test fun removalContractsTheOpeningAboutItsInteriorWithoutChangingItsDepth() {
        val polygon = polygon(-1f to -1f, 1f to -.9f, -.8f to 1f)
        val opening = EnvironmentCutoutOpening(Vector3.ZERO, EnvironmentCutoutDirection(.1f, .2f), .5f, 22f, 16f, polygon)
        val pivot = opening.center + opening.rotation.rotateVector(
            Vector3(polygon.center.x * opening.halfWidth, polygon.center.y * opening.halfHeight, 0f))
        val smaller = opening.copy(presentationScale = .35f)
        assertEquals(opening.distance, smaller.distance, .00001f)
        opening.worldOutline().zip(smaller.worldOutline()).forEach { (original, contracted) ->
            val expected = pivot + (original - pivot) * .35f
            assertTrue(sqrt(dot(contracted - expected, contracted - expected)) < .0001f)
        }
        val mask = EnvironmentCutoutUnion.mesh(listOf(smaller))
        assertFalse(hitsMask(mask, pivot))
        assertTrue(hitsMask(mask, opening.worldOutline()[0] * .95f + pivot * .05f))
    }

    @Test fun removalIsContinuousAndEndsAtZero() {
        val duration = 360_000_000L
        val scales = (0..20).map { passthroughRemovalScale(duration * it / 20, duration) }
        assertEquals(1f, scales.first(), .00001f)
        assertEquals(0f, scales.last(), .00001f)
        assertTrue(scales.zipWithNext().all { (a, b) -> a >= b })
    }

    @Test fun appearanceExpandsContinuouslyAndRemovalContinuesFromItsCurrentScale() {
        val motion = PassthroughOpeningMotion()
        val duration = 900_000_000L
        val scales = (0..20).map { motion.advance(duration * it / 20, false) }
        assertEquals(0f, scales.first(), .00001f)
        assertEquals(1f, scales.last(), .00001f)
        assertTrue(scales.zipWithNext().all { (a, b) -> a <= b })
        val interrupted = PassthroughOpeningMotion()
        interrupted.advance(0L, false)
        val halfway = interrupted.advance(duration / 2, false)
        assertTrue(halfway > 0f && halfway < 1f)
        interrupted.setVisible(false)
        assertEquals(halfway, interrupted.advance(duration / 2, false), .00001f)
        assertEquals(0f, interrupted.advance(duration / 2 + 360_000_000L, false), .00001f)
        val reduced = PassthroughOpeningMotion()
        assertEquals(0f, reduced.advance(0L, true), .00001f)
        assertEquals(1f, reduced.advance(90_000_000L, true), .00001f)
    }

    @Test fun concealedOpeningsStayClosedUntilExplicitlyRevealedAndReverseContinuously() {
        val motion = PassthroughOpeningMotion()
        motion.advance(0L, false)
        assertEquals(1f, motion.advance(900_000_000L, false), .00001f)
        motion.setVisible(false)
        assertEquals(1f, motion.advance(1_000_000_000L, false), .00001f)
        assertEquals(0f, motion.advance(1_360_000_000L, false), .00001f)
        assertEquals(0f, motion.advance(8_000_000_000L, false), .00001f)
        motion.setVisible(true)
        assertEquals(0f, motion.advance(8_000_000_000L, false), .00001f)
        val partial = motion.advance(8_450_000_000L, false)
        motion.setVisible(false)
        assertEquals(partial, motion.advance(8_450_000_000L, false), .00001f)
        assertEquals(0f, motion.advance(8_810_000_000L, false), .00001f)
        motion.setVisible(true)
        assertEquals(0f, motion.advance(9_000_000_000L, false), .00001f)
        assertEquals(1f, motion.advance(9_900_000_000L, false), .00001f)
    }

    @Test fun identificationUsesOnlyTheSelectedOutlineAndHasNoFill() {
        val polygon = polygon(-1f to -1f, 1f to -.8f, -.4f to 1f)
        val opening = EnvironmentCutoutOpening(Vector3.ZERO, EnvironmentCutoutDirection(.1f, .2f), .5f, 20f, 16f, polygon)
        val mesh = passthroughIdentificationMesh(opening)
        val outline = opening.worldOutline()
        assertEquals(outline, mesh.positions.take(outline.size))
        assertEquals(outline.size * 6, mesh.triangleIndices.size)
        val core = opening.center + opening.rotation.rotateVector(
            Vector3(polygon.center.x * opening.halfWidth, polygon.center.y * opening.halfHeight, 0f))
        assertFalse(hitsMask(mesh, core))
    }

    @Test fun distanceBasedParticlesAreIndependentOfTheHandSampleRate() {
        val coarse = PassthroughTrailSampler(kotlin.random.Random(42))
        val fine = PassthroughTrailSampler(kotlin.random.Random(42))
        coarse.append(Vector3.ZERO, 0L)
        coarse.append(Vector3(.987f, 0f, 0f), 100L)
        fine.append(Vector3.ZERO, 0L)
        for (i in 1..100) fine.append(Vector3(.987f * i / 100, 0f, 0f), i.toLong())
        assertEquals(134, coarse.values.size)
        assertEquals(coarse.values.size, fine.values.size)
        for ((a, b) in coarse.values.zip(fine.values)) {
            assertEquals(a.anchor.x, b.anchor.x, .0001f)
            assertEquals(a.radius, b.radius, 0f)
            assertTrue(abs(a.offset.x) <= .007f && abs(a.offset.y) <= .007f && abs(a.offset.z) <= .007f)
            assertTrue(a.radius in .00245f.. .00455f)
        }
        val count = fine.values.size
        repeat(10) { fine.append(Vector3(.987f, 0f, 0f), 1000L + it) }
        assertEquals(count, fine.values.size)
    }

    @Test fun longParticleTrailsKeepTheStartAndClearOnCancel() {
        val trail = PassthroughTrailSampler(kotlin.random.Random(7))
        for (i in 0..1000) trail.append(Vector3(i * .01f, 0f, 0f), i.toLong())
        assertTrue(trail.values.size <= TRAIL_PARTICLE_LIMIT)
        assertEquals(Vector3.ZERO, trail.values.first().anchor)
        assertTrue(trail.values.last().anchor.x > 9.9f)
        trail.clear()
        assertTrue(trail.values.isEmpty())
        trail.append(Vector3(0f, 1f, 0f), 3L)
        assertEquals(Vector3(0f, 1f, 0f), trail.values.single().anchor)
    }

    @Test fun particlesHaveIndependentGeometryAndASettledVisibleTrace() {
        val sampler = PassthroughTrailSampler(kotlin.random.Random(8))
        sampler.append(Vector3.ZERO, 0L)
        sampler.append(Vector3(.06f, .01f, -.04f), 0L)
        val particles = sampler.values
        val mesh = passthroughParticleMesh(particles, 0L, false)
        val individual = particles.map { passthroughParticleMesh(listOf(it), 0L, false) }
        assertEquals(individual.sumOf { it.positions.size }, mesh.positions.size)
        assertEquals(individual.sumOf { it.triangleIndices.size }, mesh.triangleIndices.size)
        var start = 0
        var indexStart = 0
        for (part in individual) {
            val end = start + part.positions.size
            val indexEnd = indexStart + part.triangleIndices.size
            assertTrue(mesh.triangleIndices.subList(indexStart, indexEnd).all { it in start until end })
            start = end
            indexStart = indexEnd
        }
        assertEquals(1f, passthroughParticleOpacity(0f), .0001f)
        assertEquals(.79f, passthroughParticleOpacity(.5f), .0001f)
        assertEquals(.72f, passthroughParticleOpacity(1f), .0001f)
        val late = passthroughParticleMesh(particles, TRAIL_PARTICLE_LIFE_NS, false)
        val stable = passthroughParticleMesh(particles, TRAIL_PARTICLE_LIFE_NS, true)
        assertEquals(late.uv0, stable.uv0)
        assertEquals(late.positions, stable.positions)
    }

    @Test fun shortPhysicalSwipeIsNotEligibleForShapeRecognition() {
        val stroke = PassthroughStrokeTravel()
        stroke.record(Vector3.ZERO)
        stroke.record(Vector3(.04f, 0f, 0f))
        stroke.record(Vector3(.06f, .01f, 0f))
        assertFalse(stroke.canRecognize)
        assertTrue(stroke.meters < PassthroughStrokeTravel.MIN_LENGTH_M)
        stroke.reset()
        assertFalse(stroke.canRecognize)
    }

    @Test fun repeatedMovementInsideATinyRegionIsStillAnAccidentalStroke() {
        val stroke = PassthroughStrokeTravel()
        stroke.record(Vector3.ZERO)
        repeat(100) { stroke.record(Vector3(if (it % 2 == 0) .02f else 0f, 0f, 0f)) }
        assertTrue(stroke.meters > PassthroughStrokeTravel.MIN_LENGTH_M)
        assertTrue(stroke.maxExcursion < PassthroughStrokeTravel.MIN_EXCURSION_M)
        assertFalse(stroke.canRecognize)
    }

    @Test fun validClosedFrameAndLongStrokeRemainEligibleWithoutAMaximumLength() {
        val stroke = PassthroughStrokeTravel()
        for (point in listOf(Vector3.ZERO, Vector3(.1f, 0f, 0f), Vector3(.1f, .1f, 0f),
            Vector3(0f, .1f, 0f), Vector3.ZERO)) stroke.record(point)
        assertTrue(stroke.canRecognize)
        stroke.reset()
        stroke.record(Vector3.ZERO)
        repeat(100) { stroke.record(Vector3(if (it % 2 == 0) .001f else 0f, 0f, 0f)) }
        assertEquals(0f, stroke.meters, 0f)
        for (i in 1..1600) stroke.record(Vector3(i * .005f, 0f, 0f))
        assertEquals(8f, stroke.meters, .001f)
        assertTrue(stroke.canRecognize)
    }

    @Test fun tipAndStrokeShareTheMidpointEvenWithoutAPalmWidthSample() {
        val index = Vector3(.05f, .01f, -.4f)
        val thumb = Vector3(-.03f, -.01f, -.38f)
        val sdk = Vector3(.08f, 0f, -.5f)
        assertEquals((index + thumb) * .5f, passthroughPinchContact(index, thumb, sdk))
        assertEquals((index + thumb) * .5f, passthroughPinchContact(index, thumb, null))
        assertEquals(sdk, passthroughPinchContact(index, null, sdk))
        assertEquals(index, passthroughPinchContact(index, null, null))
    }

    @Test fun tipParticlesCycleFromCenterToSphericalOrbitAndExpire() {
        val motion = PassthroughTipMotion()
        assertEquals(32, motion.particles.size)
        assertEquals(8, motion.particles.count { it.decorative })
        assertTrue(motion.particles.map { it.shape }.toSet().size >= 3)
        val axes = motion.particles.indices.map(motion::rotationAxis)
        for (axis in axes) for (other in axes) assertTrue(dot(axis, other) > .70f)
        assertTrue(axes.any { dot(axes.first(), it) < .98f })
        val rates = motion.particles.indices.map(motion::rotationRate)
        assertTrue(rates.max() - rates.min() > 1.4f)
        assertTrue(rates.min() < .8f && rates.max() > 2f)
        assertTrue(rates.all { it in .52f..2.48f })
        for (index in motion.particles.indices) {
            val lifetime = motion.lifetime(index)
            fun at(life: Float, pressed: Float = 0f): PassthroughParticleAppearance {
                val phase = lifetime * (1f - (index + .5f) / motion.particles.size + life)
                return motion.appearance(index, phase, pressed, false)
            }
            fun radius(point: Vector3) = sqrt(dot(point, point))
            val born = at(.005f)
            val orbit = at(.45f)
            val held = at(.45f, 1f)
            val expired = at(.999f)
            assertTrue(lifetime in .70f..1.16f)
            assertTrue(radius(born.center) < .0001f)
            assertTrue(born.birthFlash > .9f)
            assertEquals(0f, orbit.birthFlash, 0f)
            assertTrue(radius(orbit.center) in .004f.. .012f)
            assertTrue(radius(held.center) < radius(orbit.center))
            assertTrue(at(.55f).center != orbit.center)
            val release = motion.releaseProgress(index)
            val departing = at(release)
            val justBefore = at(release - .0001f)
            val justAfter = at(release + .0001f)
            assertTrue(radius(justAfter.center - justBefore.center) < .0001f)
            val expelled = at(.91f)
            assertTrue(radius(expelled.center) > radius(departing.center))
            assertTrue(radius(cross(expelled.center - departing.center, departing.center)) > .000001f)
            assertTrue(passthroughParticleOpacity(expelled.age, true) <
                passthroughParticleOpacity(departing.age, true))
            assertTrue(orbit.transient)
            assertTrue(passthroughParticleOpacity(expired.age, expired.transient) < .001f)
            val static = motion.appearance(index, 0f, 0f, true)
            assertFalse(static.transient)
            assertEquals(0f, static.birthFlash, 0f)
            assertEquals(static, motion.appearance(index, 10f, 0f, true))
        }
        val mesh = passthroughParticleMesh(motion.particles, 0L, false, Vector3(0f, 0f, .5f)) { index ->
            motion.appearance(index, 0f, 0f, false)
        }
        val uv = checkNotNull(mesh.uv0)
        assertEquals(mesh.positions.size, uv.size)
        assertTrue(uv.all { it.x * TRAIL_TEXTURE_WIDTH >= TRAIL_TEXTURE_VARIANT_WIDTH })
        assertTrue(mesh.positions.size < 500)
        assertTrue(mesh.positions.any { it.x > .003f } && mesh.positions.any { it.x < -.003f })
        assertTrue(mesh.positions.any { it.y > .003f } && mesh.positions.any { it.y < -.003f })
        assertTrue(mesh.positions.any { it.z > .003f } && mesh.positions.any { it.z < -.003f })
    }

    @Test fun newbornTipFlashExpandsCoreAndHaloWithoutAddingGeometry() {
        val particle = PassthroughTipMotion().particles.first()
        val viewer = Vector3(0f, 0f, .5f)
        fun mesh(flash: Float) = passthroughParticleMesh(listOf(particle), 0L, false, viewer) {
            PassthroughParticleAppearance(Vector3.ZERO, 0f, .5f, transient = true, birthFlash = flash)
        }
        val normal = mesh(0f)
        val bright = mesh(1f)
        assertEquals(normal.positions.size, bright.positions.size)
        assertEquals(normal.triangleIndices, bright.triangleIndices)
        fun extent(mesh: com.pico.spatial.core.ecs.resource.MeshModel) =
            mesh.positions.maxOf { sqrt(dot(it, it)) }
        assertTrue(extent(bright) > extent(normal) * 1.5f)
    }

    @Test fun occasionalDecorativeParticlesScatterAndExpireWithoutRemovingTheTrace() {
        val trail = PassthroughTrailSampler(kotlin.random.Random(23))
        trail.append(Vector3.ZERO, 0L)
        trail.append(Vector3(1f, 0f, 0f), 0L)
        val decorations = trail.activeDecorations(0L).toList()
        assertTrue(decorations.isNotEmpty())
        assertTrue(decorations.size < trail.values.size)
        assertTrue(decorations.all { it.decorative })
        assertTrue(trail.values.none { it.decorative })
        val particle = decorations.first()
        fun radius(time: Long): Float {
            val offset = particle.position(time, false) - particle.anchor
            return sqrt(dot(offset, offset))
        }
        assertTrue(radius(TRAIL_PARTICLE_LIFE_NS / 2) > radius(0L))
        assertEquals(0f, passthroughParticleOpacity(1f, decorative = true), .0001f)
        assertTrue(trail.activeDecorations(TRAIL_PARTICLE_LIFE_NS).isEmpty())
        assertTrue(trail.values.isNotEmpty())
    }

    @Test fun particlePaletteStaysBlueAndBirthFlashIsMuchBrighterThanRest() {
        for (seed in (0..20).map { it / 20f }) {
            val resting = passthroughParticleColor(seed, .5f, 1f, false)
            val red = (resting ushr 16) and 255
            val green = (resting ushr 8) and 255
            val blue = resting and 255
            assertTrue(blue >= green && green > red)
            val fresh = passthroughParticleColor(seed, .5f, 0f, false)
            assertTrue(((fresh ushr 16) and 255) > red)
            assertEquals(255, fresh ushr 24)
            assertEquals(184, resting ushr 24)
        }
        assertEquals(1f, passthroughParticleSparkle(0f, .5f), .0001f)
        assertEquals(0f, passthroughParticleSparkle(1f, .5f), .0001f)
    }

    @Test fun haloUsesTheExistingMeshAndDisappearsWhenTheParticleSettles() {
        val sampler = PassthroughTrailSampler(kotlin.random.Random(42))
        sampler.append(Vector3.ZERO, 0L)
        val particles = sampler.values
        val viewer = Vector3(0f, 0f, 1f)
        val birth = passthroughParticleMesh(particles, 0L, false, viewer)
        val core = passthroughParticleMesh(particles, 0L, false)
        assertEquals(core.positions.size + 4, birth.positions.size)
        assertEquals(core.triangleIndices.size + 6, birth.triangleIndices.size)
        val settled = passthroughParticleMesh(particles, TRAIL_PARTICLE_LIFE_NS, false, viewer)
        val reducedMotion = passthroughParticleMesh(particles, 0L, true, viewer)
        assertEquals(core.positions.size, settled.positions.size)
        assertEquals(core.positions.size, reducedMotion.positions.size)
    }

    @Test fun mainAndDecorativeParticlesUseDistinctClosedShapesWithStableIdentity() {
        val main = (0..100).map { i -> PassthroughTrailParticle(Vector3.ZERO, Vector3.ZERO, .0035f, i / 100f, 0L) }
        val decorative = main.map { it.copy(outward = Vector3(0f, .01f, 0f)) }
        assertEquals(setOf(PassthroughParticleShape.CRYSTAL, PassthroughParticleShape.SHARD), main.map { it.shape }.toSet())
        assertEquals(setOf(PassthroughParticleShape.STAR, PassthroughParticleShape.SLIVER), decorative.map { it.shape }.toSet())
        for (particle in (main + decorative).distinctBy { it.shape }) {
            val mesh = passthroughParticleMesh(listOf(particle), 0L, false)
            val counts = when (particle.shape) {
                PassthroughParticleShape.CRYSTAL, PassthroughParticleShape.SLIVER -> 6 to 24
                PassthroughParticleShape.SHARD -> 4 to 12
                PassthroughParticleShape.STAR -> 10 to 48
            }
            assertEquals(counts.first, mesh.positions.size)
            assertEquals(counts.second, mesh.triangleIndices.size)
            assertTrue(mesh.triangleIndices.all { it in mesh.positions.indices })
        }
        val sample = main.first()
        val late = passthroughParticleMesh(listOf(sample), TRAIL_PARTICLE_LIFE_NS, false)
        val resting = passthroughParticleMesh(listOf(sample), TRAIL_PARTICLE_LIFE_NS, true)
        assertEquals(late.positions, resting.positions)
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

    private fun hitsMask(mesh: com.pico.spatial.core.ecs.resource.MeshModel, direction: Vector3, eye: Vector3 = Vector3.ZERO): Boolean =
        firstMaskIntersection(mesh, direction, eye).isFinite()

    private fun firstMaskIntersection(mesh: com.pico.spatial.core.ecs.resource.MeshModel, direction: Vector3, eye: Vector3): Float {
        var closest = Float.POSITIVE_INFINITY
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
            val distance = dot(edgeB, q) / determinant
            if (u >= 0f && v >= 0f && u + v <= 1f && distance > 0f) closest = minOf(closest, distance)
        }
        return closest
    }

    private fun dot(a: Vector3, b: Vector3) = a.x * b.x + a.y * b.y + a.z * b.z
    private fun cross(a: Vector3, b: Vector3) = Vector3(
        a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x,
    )
}
