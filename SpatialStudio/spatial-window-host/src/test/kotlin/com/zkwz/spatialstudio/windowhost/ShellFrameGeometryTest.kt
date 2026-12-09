package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Frame geometry is pure math; no SDK scene, surface or device is required. */
class ShellFrameGeometryTest {
    private val eps=.0001f

    @Test fun placementToolbarSizeBelongsToItsLockedIdentityOnEveryRecall() {
        val density = androidx.compose.ui.unit.Density(2f)
        val unlocked = ModelPlacementToolbarKey(1L,false,"clock")
        val locked = unlocked.copy(locked=true)
        val full = ModelPlacementToolbarLayout.pixelSize(unlocked,density)
        val compact = ModelPlacementToolbarLayout.pixelSize(locked,density)
        assertEquals(compact.width,compact.height)
        assertTrue(full.height>compact.height)
        assertTrue(full.width>compact.width)
        assertEquals(compact,ModelPlacementToolbarLayout.pixelSize(locked.copy(),density))
        assertEquals(full,ModelPlacementToolbarLayout.pixelSize(locked.copy(locked=false),density))
    }

    @Test fun resizeCornersRemainDisjointAndAllControlsStayOutsideTheBody() {
        for(width in listOf(.08f,.12f,.4f,1.2f)) for(height in listOf(.2f,.8f)) {
            val m=ShellFrameLayout.metrics(width,height,fixed=false)
            val body=ShellFrameRect(-width/2,-height/2,width/2,height/2)
            for((control,rect) in m.corners) {
                assertTrue("$control must stay outside the body",rect.outsideBody(width,height))
                assertFalse("$control must not steal the body",rect.overlaps(body))
            }
            assertFalse("handle must not steal the body",m.handle.overlaps(body))
            // An opened title owns overlaps; uncovered corners keep their original input regions.
            val all=m.corners.values.toList()
            for(i in all.indices) for(j in i+1 until all.size) {
                assertFalse("${width}x$height frame hits %d and %d overlap".format(i,j),all[i].overlaps(all[j]))
            }
        }
    }

    @Test fun cornerDiscoveryOwnsTheGlowBeforeThePointerEntersItsHitRectangle() {
        val metrics=ShellFrameLayout.metrics(1.2f,.8f,fixed=false)
        val radius=ShellFrameLayout.CONTROL_REVEAL_RADIUS_M
        for((control,rect) in metrics.corners) {
            // A corner keeps its original local discovery volume outside the actual hit rect.
            val x=rect.centerX
            val y=if(control.resizeY>0)rect.bottom-.02f else rect.top+.02f
            assertFalse(rect.contains(x,y))
            assertEquals(null,ShellFrameLayout.cornerAt(metrics,x,y))
            assertTrue(rect.distanceSquared(x,y)<radius*radius)
            assertEquals(control,ShellFrameLayout.cornerAt(metrics,x,y,0f,radius))
            assertEquals(null,ShellFrameLayout.cornerAt(metrics,x,y,radius+.001f,radius))
        }
        val fixed=ShellFrameLayout.metrics(1.2f,.8f,fixed=true)
        assertEquals(null,ShellFrameLayout.cornerAt(fixed,.65f,.45f,0f,radius))
    }

    @Test fun cornerDiscoveryUsesTheFullProximityRangeWithoutExpandingCollision() {
        val metrics=ShellFrameLayout.metrics(1.2f,.8f,fixed=false)
        for(control in ShellFrameLayout.cornerControls) {
            val rect=metrics.corners.getValue(control)
            // 7 cm beyond the real heat zone, outside the previous 2.5 cm discovery margin.
            val x=if(control.resizeX>0)rect.right+.07f else rect.left-.07f
            val y=rect.centerY
            assertFalse(rect.contains(x,y))
            assertTrue(ShellFrameLayout.isCornerDiscovered(rect.distanceSquared(x,y)))
            assertEquals(control,ShellFrameLayout.cornerAt(metrics,x,y,0f,ShellFrameLayout.CONTROL_REVEAL_RADIUS_M))
            assertTrue(ShellFrameLayout.cornerHandoff(.07f)>0f)
            assertFalse(ShellFrameLayout.isCornerDiscovered(.096f*.096f))
        }
    }

    @Test fun cornerHandoffIsContinuousAndCompletesCloserThanDiscovery() {
        val outer=ShellFrameLayout.CONTROL_REVEAL_RADIUS_M
        val inner=ShellFrameLayout.CORNER_FULL_REVEAL_M
        assertTrue(inner<outer)
        assertEquals(0f,ShellFrameLayout.cornerHandoff(outer+.01f),eps)
        assertEquals(0f,ShellFrameLayout.cornerHandoff(outer),eps)
        assertEquals(.5f,ShellFrameLayout.cornerHandoff((outer+inner)/2f),eps)
        assertEquals(1f,ShellFrameLayout.cornerHandoff(inner),eps)
        assertEquals(1f,ShellFrameLayout.cornerHandoff(0f),eps)
        var previous=0f
        for(i in 0..100) {
            val weight=ShellFrameLayout.cornerHandoff(outer-(outer-inner)*i/100f)
            assertTrue(weight>=previous-eps)
            previous=weight
        }
    }

    @Test fun lowerToolbarAndHandleKeepTheirOriginalAnchor() {
        for(width in listOf(.04f,.08f,.12f,1.2f)) {
            val m=ShellFrameLayout.metrics(width,.8f,fixed=false)
            val cy=-m.heightM/2-ModelWindowChrome.GAP_M
            val toolbar=ShellFrameRect(-ModelWindowChrome.WIDTH_M/2,cy-ModelWindowChrome.HEIGHT_M/2,
                ModelWindowChrome.WIDTH_M/2,cy+ModelWindowChrome.HEIGHT_M/2)
            assertEquals(-.4f-(ModelWindowChrome.GAP_M-ModelWindowChrome.HEIGHT_M/2f),toolbar.top,eps)
            val anchorY=-m.heightM/2f-ShellFrameLayout.FRAME_OUTSET
            assertEquals("collapsed pill keeps its original anchor",anchorY,m.handleVisual.centerY,eps)
            assertEquals("grab region follows the visible pill",anchorY,m.handle.centerY,eps)
            assertEquals("expanded bar uses the same anchor",anchorY,toolbar.centerY,eps)
            assertTrue("open title wins narrow-bar overlap",ModelWindowChrome.TITLE_ORDER>ShellFrameLayout.CORNER_ORDER)
            assertTrue("open actions win narrow-bar overlap",ModelWindowChrome.ACTION_ORDER>ShellFrameLayout.CORNER_ORDER)
        }
    }

    @Test fun theVisiblePillStaysInsideItsGrabRect() {
        for(width in listOf(.08f,.12f,1.2f)) {
            val m=ShellFrameLayout.metrics(width,.8f,fixed=false)
            val pill=m.handleVisual
            assertTrue("pill left margin",pill.left>m.handle.left)
            assertTrue("pill right margin",pill.right<m.handle.right)
            assertTrue("pill bottom margin",pill.bottom>m.handle.bottom)
            assertTrue("pill top margin",pill.top<m.handle.top)
            assertTrue("the visible resting line is thin",pill.height<=.005f)
            assertTrue("the thin line retains a generous grab region",m.handle.height>pill.height*8f)
        }
    }

    @Test fun pointerGapJoinsTheBodyMarginToTheActualBarAcrossWindowWidths() {
        val height=.8f
        for(width in listOf(.08f,1.2f)) for(expanded in listOf(false,true)) {
            val bar=if(expanded)ShellFrameLayout.chromeRect(height) else ShellFrameLayout.metrics(width,height,false).handle
            val gap=ShellFrameLayout.pointerTitleGap(width,height,expanded)
            val marginBottom=-height/2f-ShellFrameLayout.POINTER_MARGIN_M
            assertTrue(gap.contains(0f,(bar.top+marginBottom)/2f))
            assertTrue("the lower body margin and the gap must overlap",gap.top>marginBottom)
            assertTrue("cover the lower body edge despite the depth offset",gap.top>-height/2f)
            assertTrue(gap.overlaps(bar))
            assertTrue(gap.width<=width+eps && gap.width<=bar.width+eps)
            assertFalse(gap.contains(0f,0f))
        }
    }

    @Test fun resizeControlsRemainInTheirOutwardCornerQuadrants() {
        val width=1.2f;val height=.8f
        val m=ShellFrameLayout.metrics(width,height,fixed=false)
        val halfW=width/2;val halfH=height/2
        for((control,rect) in m.corners) {
            val horizontal=if(control.resizeX<0) rect.right<=-halfW else rect.left>=halfW
            val vertical=if(control.resizeY>0) rect.bottom>=halfH else rect.top<=-halfH
            assertTrue("$control must occupy the outward corner quadrant",horizontal && vertical)
        }
    }

    @Test fun fixedWindowsKeepOnlyTheTitleHandle() {
        val fixed=ShellFrameLayout.metrics(1.2f,.8f,fixed=true)
        assertTrue(fixed.corners.isEmpty())
        assertTrue("fixed windows keep a handle below the body",fixed.handle.top<-.4f)
        assertTrue("fixed windows keep a visible pill inside the grab rect",
            fixed.handleVisual.bottom>fixed.handle.bottom && fixed.handleVisual.top<fixed.handle.top)
    }

    @Test fun glassTitleSlicesCoverOneCapsuleWithoutSeamsOrNewHitGeometry() {
        val ordered = ModelChromePart.entries
        assertEquals(0, ordered.first().startDp)
        ordered.zipWithNext().forEach { (left, next) ->
            assertEquals(left.startDp + left.widthDp, next.startDp)
        }
        assertEquals(ModelWindowChrome.WIDTH_DP, ordered.last().startDp + ordered.last().widthDp)
        assertEquals(.0011f, ShellWindowControlAppearance.cornerHalfStroke, eps)
        assertEquals(.08f, ShellWindowControlAppearance.plateShade, eps)
        assertEquals(.58f, ShellWindowControlAppearance.clickedCornerAlpha, eps)
        assertEquals(.080f, ShellFrameLayout.CORNER_HIT_SIZE, eps)
        assertEquals(.004f, ShellFrameLayout.HANDLE_VISUAL_HEIGHT, eps)
    }

    @Test fun oppositeCornerStaysFixedForEveryResizeControl() {
        for(control in ShellFrameLayout.cornerControls) {
            val startW=1.0f;val startH=.6f;val nextW=1.5f;val nextH=.9f
            val shift=ShellFrameLayout.anchorShift(control,startW,startH,nextW,nextH)
            val anchorX=-control.resizeX*startW/2
            val anchorY=-control.resizeY*startH/2
            assertEquals("$control keeps its horizontal anchor",
                anchorX,-control.resizeX*nextW/2+shift.x,eps)
            assertEquals("$control keeps its vertical anchor",
                anchorY,-control.resizeY*nextH/2+shift.y,eps)
            val movedX=control.resizeX*startW/2
            val movedY=control.resizeY*startH/2
            val previewX=control.resizeX*nextW/2+shift.x
            val previewY=control.resizeY*nextH/2+shift.y
            assertTrue("$control still resizes",absDiff(movedX,previewX)>eps || absDiff(movedY,previewY)>eps)
        }
    }

    @Test fun rotatingAWidgetDoesNotChangeWhichVertexAResizePins() {
        val start = ShellPose(Vector3(.2f, .4f, -1.3f), EulerAngles(yaw = 30f).toQuat(), .8f)
        val half = Vector3(.14f, .1f, .035f)
        for (x in listOf(-1f, 1f)) for (y in listOf(-1f, 1f)) for (z in listOf(-1f, 1f)) {
            val sign = Vector3(x, y, z)
            val unit = start.rotation.rotateVector(Vector3(x * half.x, y * half.y, z * half.z) * MODEL_SELECTION_PADDING)
            val hit = start.position + unit * start.scale
            val fixed = start.position - unit * start.scale
            val drag = ModelCornerResize(start, half, sign, hit, null)
            val delta = Vector3(unit.x * .8f - unit.z, unit.y * .8f, unit.z * .8f + unit.x)
            val next = drag.move(delta, null)
            val anchor = next.position - unit * next.scale
            assertTrue(next.scale > start.scale)
            assertEquals(fixed.x, anchor.x, eps)
            assertEquals(fixed.y, anchor.y, eps)
            assertEquals(fixed.z, anchor.z, eps)
            val back = drag.move(delta * -1f, null)
            assertEquals(start.scale, back.scale, eps)
        }
    }

    @Test fun compactSubjectResizeKeepsItsOffsetOppositeVertexAtBothScaleLimits() {
        val start = ShellPose(Vector3(.2f, .4f, -1.3f), EulerAngles(yaw=30f).toQuat())
        val half = AudioDiscShape.subjectHalf
        val center = AudioDiscShape.subjectCenter(Vector3(0f,.055f,0f))
        val sign = Vector3(1f)
        val corner = half * MODEL_SELECTION_PADDING
        val anchor = start.compose(ShellPose(center-corner)).position
        val hit = start.compose(ShellPose(center+corner)).position
        val drag = ModelCornerResize(start, half, sign, hit, null, .5f..2f, center)
        val delta = start.rotation.rotateVector(corner) * 20f
        val large = drag.move(delta, null)
        val small = drag.move(delta * -2f, null)
        for ((value, scale) in listOf(large to 2f, small to .5f)) {
            assertEquals(scale, value.scale, eps)
            assertEquals(0f, (value.compose(ShellPose(center-corner)).position-anchor).length(), eps)
        }
    }

    @Test fun changingOnlyTheMouseHitDepthCannotResizeAWidget() {
        val start = ShellPose(Vector3(0f, .1f, -1f))
        val sign = Vector3(1f, 1f, 1f)
        val half = Vector3(.2f, .1f, .03f)
        val eye = Vector3.ZERO
        val hit = start.position + half * MODEL_SELECTION_PADDING
        val drag = ModelCornerResize(start, half, sign, hit, eye)
        val unchanged = drag.move((hit - eye) * .7f, eye)
        assertEquals(start.scale, unchanged.scale, eps)
        val wider = drag.move(Vector3(.15f, 0f, 0f), eye)
        assertTrue(wider.scale > unchanged.scale)
    }

    @Test fun contentOffsetKeepsTheAnchoredEdgeForEveryCorner() {
        val contentW=.9f;val contentH=.5f;val outerW=1.3f;val outerH=.85f
        for(control in ShellFrameLayout.cornerControls) {
            val offset=ShellFrameLayout.contentOffset(control,contentW,contentH,outerW,outerH)
            val contentAnchorX=-control.resizeX*contentW/2+offset.x
            val contentAnchorY=-control.resizeY*contentH/2+offset.y
            assertEquals("$control content horizontal anchor",
                -control.resizeX*outerW/2,contentAnchorX,eps)
            assertEquals("$control content vertical anchor",
                -control.resizeY*outerH/2,contentAnchorY,eps)
        }
        // Top corners grow upward while the bottom edge stays put.
        val top=ShellFrameLayout.contentOffset(ModelControl.RESIZE_TOP_LEFT,contentW,contentH,outerW,outerH)
        assertTrue(top.y<0f)
        val bottom=ShellFrameLayout.contentOffset(ModelControl.RESIZE_LEFT,contentW,contentH,outerW,outerH)
        assertTrue(bottom.y>0f)
    }

    @Test fun roundedCornerGlyphsKeepTheirOriginalPositionOutsideTheBody() {
        for(width in listOf(.04f,.08f,.12f,1.2f)) {
            val m=ShellFrameLayout.metrics(width,.8f,fixed=false)
            for(control in ShellFrameLayout.cornerControls) {
                val visual=m.cornerVisuals.getValue(control)
                val sign=if(visual.rotationDeg==0f)1f else -1f
                val points=ModelContours.corner(visual.contourSide).flatten().map {(u,v) ->
                    (visual.centerX+sign*(u-.5f)*ModelControlDimensions.CORNER_SIZE_M) to
                        (visual.centerY+sign*(.5f-v)*ModelControlDimensions.CORNER_SIZE_M)
                }
                val bounds=ShellFrameRect(points.minOf {it.first},points.minOf {it.second},
                    points.maxOf {it.first},points.maxOf {it.second})
                assertTrue("$control must stay outside content",bounds.outsideBody(width,.8f))
                val hit=m.corners.getValue(control)
                for((x,y)in points) assertTrue("$control visible stroke must be clickable",hit.contains(x,y))
                assertEquals(control,ShellFrameLayout.cornerAt(m,hit.centerX,hit.centerY))
                val lineX=control.resizeX*(width/2+ShellFrameLayout.FRAME_OUTSET)
                val lineY=control.resizeY*(.4f+ShellFrameLayout.FRAME_OUTSET)
                assertTrue("vertical stroke aligns with outer side line",lineX in bounds.left..bounds.right)
                assertTrue("horizontal stroke aligns with outer top/bottom line",lineY in bounds.bottom..bounds.top)
            }
        }
    }

    @Test fun handProximityFollowsOutboardCornersAndLowerToolbarRatherThanTheOldBodyPerimeter() {
        val m=ShellFrameLayout.metrics(1.2f,.8f,fixed=false)
        for(corner in m.corners.values) {
            assertEquals(0f,ShellFrameLayout.proximityDistanceSquared(1.2f,.8f,corner.centerX,corner.centerY,0f),eps)
        }
        assertEquals(0f,ShellFrameLayout.proximityDistanceSquared(1.2f,.8f,0f,m.handle.centerY,0f),eps)
        assertTrue("content centre is not a frame hover",ShellFrameLayout.proximityDistanceSquared(1.2f,.8f,0f,0f,0f)>.095f*.095f)
        assertTrue("out-of-plane distance still rejects stale/remote-looking hands",
            ShellFrameLayout.proximityDistanceSquared(1.2f,.8f,0f,m.handle.centerY,.10f)>.095f*.095f)
    }

    @Test fun freeTitleDragPlaneMatchesTheRenderedTitleLeafAndNeverTheActionButtons() {
        val width=.9f;val height=.8f;val rowCenterY=-height/2-ModelWindowChrome.GAP_M
        val title=ShellFrameLayout.titleRect(height)
        val leafWidth=ModelWindowChrome.WIDTH_M*ModelChromePart.TITLE.widthDp/ModelWindowChrome.WIDTH_DP
        assertEquals(ModelWindowChrome.WIDTH_M*ModelChromePart.TITLE.offsetDp/ModelWindowChrome.WIDTH_DP,title.centerX,eps)
        assertEquals(rowCenterY,title.centerY,eps)
        assertEquals(leafWidth,title.width,eps)
        assertEquals(ModelWindowChrome.HEIGHT_M,title.height,eps)
        // The leaves share their exact boundary, so only a tolerance decision is meaningful here.
        assertTrue("the LEFT action leaf is not a drag plane",title.left>=chromeLeaf(ModelChromePart.LEFT,rowCenterY).right-eps)
        assertTrue("the RIGHT action leaf is not a drag plane",title.right<=chromeLeaf(ModelChromePart.RIGHT,rowCenterY).left+eps)
        assertFalse("the title plane never covers the body",title.overlaps(ShellFrameRect(-width/2,-height/2,width/2,height/2)))
        assertTrue(title.outsideBody(width,height))
        val bar=ShellFrameLayout.chromeRect(height)
        for(part in ModelChromePart.entries) {
            val leaf=chromeLeaf(part,rowCenterY)
            assertTrue("the full toolbar owns $part",bar.contains(leaf.centerX,leaf.centerY))
            assertEquals(bar.top,leaf.top,eps)
            assertEquals(bar.bottom,leaf.bottom,eps)
        }
    }

    @Test fun collapsedFreeWindowsKeepTheSmallCentredHandle() {
        for(width in listOf(.08f,.4f,1.2f)) {
            val handle=ShellFrameLayout.metrics(width,.8f,fixed=false).handle
            assertEquals(0f,handle.centerX,eps)
            assertTrue(handle.width<ModelWindowChrome.TITLE_WIDTH_M)
            assertTrue(handle.top<-.4f)
        }
    }


    @Test fun emptyPerimeterHasNoWindowControlOrHandDiscoveryBand() {
        val metrics=ShellFrameLayout.metrics(1.2f,.8f,fixed=false)
        val controls=metrics.corners.values+metrics.handle
        for((x,y)in listOf(0f to .43f,-.63f to 0f,.63f to 0f,.45f to -.43f)) {
            assertTrue(controls.none {it.contains(x,y)})
            assertTrue(ShellFrameLayout.proximityDistanceSquared(1.2f,.8f,x,y,0f)>
                ShellFrameLayout.CONTROL_REVEAL_RADIUS_M*ShellFrameLayout.CONTROL_REVEAL_RADIUS_M)
        }
        assertEquals(listOf(ModelControl.DRAG),ModelControl.entries.filter {it.isMove})
        assertEquals(ShellFrameLayout.cornerControls.toSet(),ModelControl.entries.filter {it.isResize}.toSet())
    }

    private fun chromeLeaf(part: ModelChromePart,rowCenterY: Float)=ShellFrameRect(
        ModelWindowChrome.WIDTH_M*(part.offsetDp-part.widthDp/2f)/ModelWindowChrome.WIDTH_DP,
        rowCenterY-ModelWindowChrome.HEIGHT_M/2f,
        ModelWindowChrome.WIDTH_M*(part.offsetDp+part.widthDp/2f)/ModelWindowChrome.WIDTH_DP,
        rowCenterY+ModelWindowChrome.HEIGHT_M/2f)

    private fun absDiff(a: Float,b: Float)=kotlin.math.abs(a-b)
}
