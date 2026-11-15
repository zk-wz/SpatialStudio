package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Frame geometry is pure math; no SDK scene, surface or device is required. */
class ShellFrameGeometryTest {
    private val eps=.0001f

    @Test fun edgesAndResizeCornersRemainDisjointAndAllControlsStayOutsideTheBody() {
        for(width in listOf(.08f,.12f,.4f,1.2f)) for(height in listOf(.2f,.8f)) {
            val m=ShellFrameLayout.metrics(width,height,fixed=false)
            val body=ShellFrameRect(-width/2,-height/2,width/2,height/2)
            for((control,rect) in m.edges) {
                assertTrue("$control must stay outside the body",rect.outsideBody(width,height))
                assertFalse("$control must not steal the body",rect.overlaps(body))
            }
            for((control,rect) in m.corners) {
                assertTrue("$control must stay outside the body",rect.outsideBody(width,height))
                assertFalse("$control must not steal the body",rect.overlaps(body))
            }
            assertFalse("handle must not steal the body",m.handle.overlaps(body))
            // The connected handle intentionally meets the bottom move band. An opened bar
            // owns overlaps; uncovered resize corners retain their own input regions.
            val all=(m.edges.values+m.corners.values).toList()
            for(i in all.indices) for(j in i+1 until all.size) {
                assertFalse("${width}x$height frame hits %d and %d overlap".format(i,j),all[i].overlaps(all[j]))
            }
        }
    }

    @Test fun cornerDiscoveryOwnsTheGlowBeforeThePointerEntersItsHitRectangle() {
        val metrics=ShellFrameLayout.metrics(1.2f,.8f,fixed=false)
        val radius=ShellFrameLayout.CONTROL_REVEAL_RADIUS_M
        for((control,rect) in metrics.corners) {
            // Reported overlap: the pointer is just outside the real corner hit but both the
            // adjoining edge and corner are within discovery distance. The corner must own it.
            val x=rect.centerX
            val y=if(control.resizeY>0)rect.bottom-.02f else rect.top+.02f
            assertFalse(rect.contains(x,y))
            assertEquals(null,ShellFrameLayout.cornerAt(metrics,x,y))
            assertTrue(rect.distanceSquared(x,y)<radius*radius)
            assertTrue(metrics.edges.values.any {it.distanceSquared(x,y)<radius*radius})
            assertEquals(control,ShellFrameLayout.cornerAt(metrics,x,y,0f,radius))
            assertEquals(null,ShellFrameLayout.cornerAt(metrics,x,y,radius+.001f,radius))
        }
        val fixed=ShellFrameLayout.metrics(1.2f,.8f,fixed=true)
        assertEquals(null,ShellFrameLayout.cornerAt(fixed,.65f,.45f,0f,radius))
    }

    @Test fun cornerHandoffIsContinuousAndCompletesCloserThanDiscovery() {
        val outer=ShellFrameLayout.CONTROL_REVEAL_RADIUS_M
        val inner=ShellFrameLayout.CORNER_EDGE_HANDOFF_M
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
        for(length in listOf(.01f,.04f,.12f,1.2f)) {
            val metrics=ShellFrameLayout.metrics(length,length,fixed=false)
            val hit=metrics.edges.getValue(ModelControl.MOVE_TOP).width
            assertTrue(hit>0f && hit<=length)
            if(length>2f*ShellFrameLayout.CORNER_RESERVE) {
                assertEquals(length-2f*.006f,hit,eps)
                assertTrue(hit>length-2f*.012f)
            }
        }
    }

    @Test fun lowerToolbarAndHandleJoinTheFrameWithoutAnInputGap() {
        for(width in listOf(.04f,.08f,.12f,1.2f)) {
            val m=ShellFrameLayout.metrics(width,.8f,fixed=false)
            val cy=-m.heightM/2-ModelWindowChrome.GAP_M
            val toolbar=ShellFrameRect(-ModelWindowChrome.WIDTH_M/2,cy-ModelWindowChrome.HEIGHT_M/2,
                ModelWindowChrome.WIDTH_M/2,cy+ModelWindowChrome.HEIGHT_M/2)
            val bottom=m.edges.getValue(ModelControl.MOVE_BOTTOM)
            assertEquals(-.4f-ModelWindowChrome.TOP_INSET_M,toolbar.top,eps)
            val gridEdgeY=-m.heightM/2f-ShellFrameLayout.FRAME_OUTSET
            assertEquals("collapsed pill shares the grid edge",gridEdgeY,m.handleVisual.centerY,eps)
            assertEquals("grab region follows the visible pill",gridEdgeY,m.handle.centerY,eps)
            assertEquals("expanded bar uses the same anchor",gridEdgeY,toolbar.centerY,eps)
            assertTrue("collapsed grab region meets the bottom frame",m.handle.top>=bottom.bottom)
            val title=ShellFrameLayout.titleRect(.8f,managed=false)
            for(i in 0..100) {
                val y=-.4f+(title.bottom+.4f)*i/100f
                assertTrue("body-to-title path stays grabbable",bottom.contains(0f,y)||title.contains(0f,y))
            }
            assertTrue("open title wins narrow-bar overlap",ModelWindowChrome.TITLE_ORDER>ShellFrameLayout.CORNER_ORDER)
            assertTrue("open actions win narrow-bar overlap",ModelWindowChrome.ACTION_ORDER>ShellFrameLayout.CORNER_ORDER)
            for(rect in m.corners.values)assertFalse("edge and corner colliders remain disjoint",bottom.overlaps(rect))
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

    @Test fun lowerRightApproachSelectsExactlyOneEdgeWithStableOwnership() {
        val m=ShellFrameLayout.metrics(1.2f,.8f,fixed=false)
        val bottom=ModelControl.MOVE_BOTTOM
        val right=ModelControl.MOVE_RIGHT
        assertEquals(bottom,ShellFrameLayout.edgeAt(m,.59f,-.43f,0f,null,null))
        assertEquals(right,ShellFrameLayout.edgeAt(m,.63f,-.39f,0f,bottom,null))
        assertEquals(bottom,ShellFrameLayout.edgeAt(m,.62f,-.42f,0f,bottom,null))
        assertEquals(right,ShellFrameLayout.edgeAt(m,.62f,-.42f,0f,bottom,right))
        assertEquals(bottom,ShellFrameLayout.edgeAt(m,.62f,-.42f,0f,right,bottom))
        assertEquals(null,ShellFrameLayout.edgeAt(m,0f,0f,0f,bottom,null))
    }

    @Test fun edgesLeaveTheCornerQuadrantFree() {
        val width=1.2f;val height=.8f
        val m=ShellFrameLayout.metrics(width,height,fixed=false)
        val halfW=width/2;val halfH=height/2
        for((control,rect) in m.corners) {
            val horizontal=if(control.resizeX<0) rect.right<=-halfW else rect.left>=halfW
            val vertical=if(control.resizeY>0) rect.bottom>=halfH else rect.top<=-halfH
            assertTrue("$control must occupy the outward corner quadrant",horizontal && vertical)
        }
        for((control,rect) in m.edges) {
            val horizontalEdge=rect.width>rect.height
            assertFalse("$control must stop at the body side",
                if(horizontalEdge) rect.width>width else rect.height>height)
        }
    }

    @Test fun fixedWindowsKeepMovesButLoseResizeCorners() {
        val fixed=ShellFrameLayout.metrics(1.2f,.8f,fixed=true)
        assertEquals(4,fixed.edges.size)
        assertTrue(fixed.corners.isEmpty())
        assertTrue("fixed windows keep a handle below the body",fixed.handle.top<-.4f)
        assertTrue("fixed windows keep a visible pill inside the grab rect",
            fixed.handleVisual.bottom>fixed.handle.bottom && fixed.handleVisual.top<fixed.handle.top)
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

    @Test fun roundedCornerGlyphsClearTheBodyAndAdjoiningEdgeBands() {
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
                for(rect in m.edges.values) assertFalse("$control must not overlap any edge",bounds.overlaps(rect))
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

    @Test fun dotHalosAreSparseAndConfinedBetweenTheBodyAndOuterLine() {
        for(contours in listOf(ModelContours.edgeHorizontal,ModelContours.edgeVertical)) {
            val bounds=contours.map {points ->ShellFrameRect(points.minOf {it.first},points.minOf {it.second},
                points.maxOf {it.first},points.maxOf {it.second})}
            val line=bounds.first()
            for(i in 1 until bounds.size) {
                val dot=bounds[i]
                assertTrue("halo stays within the edge plane",dot.left>0f && dot.right<1f && dot.bottom>0f && dot.top<1f)
                assertFalse("dot halo cannot merge into the outer stroke",dot.overlaps(line))
                for(j in 1 until i) assertFalse("dot halos cannot form a dense fill",dot.overlaps(bounds[j]))
            }
        }
    }
    @Test fun lookingWithinOneLatticeCellDoesNotTranslateTheVisibleDots() {
        for(length in listOf(.04f,.12f,.19f,1.2f)) {
            val contours=ModelContours.edgeHorizontal.drop(1)
            val centres=contours.map {dot ->(dot.minOf {it.first}+dot.maxOf {it.first})/2f}.distinct().sorted()
            val pitch=(centres[1]-centres[0])*ShellFrameLayout.EDGE_GLOW_LENGTH
            val initial=ShellFrameLayout.edgeSegmentCenter(length,0f)
            for(fraction in listOf(-.45f,-.1f,.1f,.45f)) {
                assertEquals("only activation changes inside a fixed cell",
                    initial,ShellFrameLayout.edgeSegmentCenter(length,pitch*fraction),eps)
            }
        }
    }

    @Test fun theGlowCentreMovesContinuouslyAcrossFixedLatticeTiles() {
        assertEquals(.75f,ShellFrameLayout.edgeTextureCoordinate(ModelControl.MOVE_TOP,.75f),eps)
        assertEquals(.25f,ShellFrameLayout.edgeTextureCoordinate(ModelControl.MOVE_BOTTOM,.75f),eps)
        assertEquals(.75f,ShellFrameLayout.edgeTextureCoordinate(ModelControl.MOVE_LEFT,.75f),eps)
        assertEquals(.25f,ShellFrameLayout.edgeTextureCoordinate(ModelControl.MOVE_RIGHT,.75f),eps)
        for(length in listOf(.04f,.12f,.19f,.37f,1.2f,8f)) {
            val reach=(length-minOf(length,ShellFrameLayout.EDGE_SEGMENT_LENGTH))/2f
            for(i in -200..200) {
                val point=i*length/200f
                val tile=ShellFrameLayout.edgeSegmentCenter(length,point)
                val focus=ShellFrameLayout.edgeGlowCenter(length,point,tile)
                // The tile may jump by a lattice cell, but the reconstructed world-space
                // brightness centre follows the pointer continuously and stays within the edge.
                assertEquals(point.coerceIn(-reach,reach),
                    tile+(focus-.5f)*ShellFrameLayout.EDGE_GLOW_LENGTH,eps)
                assertTrue(focus in 0f..1f)
            }
        }
    }

    @Test fun changingTheActivatedPatchRevealsTheSameWindowLocalDotPositions() {
        for(horizontal in listOf(true,false)) for(length in listOf(.2f,.37f,1.2f,8f)) {
            val segment=ShellFrameLayout.EDGE_GLOW_LENGTH
            val contours=if(horizontal)ModelContours.edgeHorizontal else ModelContours.edgeVertical
            val offsets=contours.drop(1).map {dot ->
                val along=dot.map {if(horizontal)it.first else it.second}
                ((along.minOrNull()!!+along.maxOrNull()!!)/2f-.5f)*segment
            }.distinct().sorted()
            val pitch=offsets[1]-offsets[0]
            val initial=offsets.map {it+ShellFrameLayout.edgeSegmentCenter(length,0f)}
            for(gaze in listOf(-1.4f,-.6f,.6f,1.4f).map {it*pitch}) {
                val centre=ShellFrameLayout.edgeSegmentCenter(length,gaze)
                for(dot in offsets.map {it+centre}.filter {it>=initial.first()-eps && it<=initial.last()+eps}) {
                    assertTrue("overlapping patches must reveal an existing dot, not a translated copy",
                        initial.any {kotlin.math.abs(it-dot)<eps})
                }
            }
        }
    }

    @Test fun activationAtEitherEndKeepsTheLatticePhaseAndClearsBothCorners() {
        for(length in listOf(.004f,.04f,.12f,.19f,.37f,1.2f,8f)) {
            val segment=minOf(length,ShellFrameLayout.EDGE_SEGMENT_LENGTH)
            val contours=ModelContours.edgeHorizontal.drop(1)
            val centres=contours.map {dot ->(dot.minOf {it.first}+dot.maxOf {it.first})/2f}.distinct().sorted()
            val pitch=(centres[1]-centres[0])*ShellFrameLayout.EDGE_GLOW_LENGTH
            for(gaze in listOf(-2f*length,-length/2f,0f,length/2f,2f*length)) {
                val centre=ShellFrameLayout.edgeSegmentCenter(length,gaze)
                assertTrue("the visible patch cannot enter a corner",kotlin.math.abs(centre)+segment/2f<=length/2f+eps)
                val cells=centre/pitch
                assertEquals("clamping must not introduce an off-grid position",kotlin.math.round(cells),cells,eps)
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
        val title=ShellFrameLayout.titleRect(height,managed=false)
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
        val bar=ShellFrameLayout.chromeRect(height,managed=false)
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


    private fun chromeLeaf(part: ModelChromePart,rowCenterY: Float)=ShellFrameRect(
        ModelWindowChrome.WIDTH_M*(part.offsetDp-part.widthDp/2f)/ModelWindowChrome.WIDTH_DP,
        rowCenterY-ModelWindowChrome.HEIGHT_M/2f,
        ModelWindowChrome.WIDTH_M*(part.offsetDp+part.widthDp/2f)/ModelWindowChrome.WIDTH_DP,
        rowCenterY+ModelWindowChrome.HEIGHT_M/2f)

    private fun absDiff(a: Float,b: Float)=kotlin.math.abs(a-b)
}
