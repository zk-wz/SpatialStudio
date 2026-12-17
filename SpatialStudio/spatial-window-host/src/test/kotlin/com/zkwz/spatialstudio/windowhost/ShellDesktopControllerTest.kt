package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellDesktopControllerTest {
    private val a = WindowId("win-a")
    private val b = WindowId("win-b")
    private val c = WindowId("win-c")

    private class ControllerPort(var factsById: Map<WindowId, ShellWindowFacts>) : ShellTransitionPort {
        var prepared = true
        var committedSizes: Map<WindowId,ShellContentSize> = emptyMap()
        var published: ShellDesktopPlan? = null
        var onPublish: ((ShellDesktopPlan) -> Unit)? = null
        val requested = ArrayList<Pair<WindowId, ShellContentSize>>()
        override fun facts(id: WindowId) = factsById[id]
        override fun usesHostLayout(id: WindowId) = false
        override fun ensurePresentation(id: WindowId) = true
        override fun requestSize(id: WindowId, size: ShellContentSize): Boolean { requested += id to size; return true }
        override fun contentPrepared(id: WindowId, size: ShellContentSize) = prepared
        override fun committedPresentationSize(id: WindowId): ShellContentSize? = committedSizes[id]
        override fun contentPreparationPending(id: WindowId, size: ShellContentSize) = false
        override fun presentationFailed(id: WindowId) = false
        override fun publish(plan: ShellDesktopPlan) { published = plan; onPublish?.invoke(plan) }
        override fun moving() = false
        override fun prepareHandoff(plan: ShellDesktopPlan) = true
        override fun repair(source: ShellDesktopPlan, resized: Set<WindowId>, reason: ShellPlanRejection) = Unit
    }

    private class Rig(
        vararg facts: ShellWindowFacts,
        reference: () -> ShellPose? = { ShellPose(Vector3.ZERO) },
        preferences: DesktopPreferences = DesktopPreferences(),
        recallPose: (ShellWindowFacts) -> ShellPose? = { null },
        viewerFrame: () -> ShellPose? = { null },
    ) {
        var factsById = facts.associateBy { it.id }
        var factReads = 0
        val desktop = ShellDesktop { true }
        val metadata = WindowMetadataStore { true }.also { ShellMetadata.register(it) }
        val port = ControllerPort(factsById)
        val transitions = ShellTransitionCoordinator(desktop, metadata, port)
        val controller = ShellDesktopController(desktop, metadata, { factReads++; factsById }, reference,
            { preferences }, transitions, recallPose = recallPose, viewerFrame = viewerFrame)
        private var tick = 0L

        /** Only interactive windows acquire the new pixels; cold pages keep their previous frame. */
        fun commit(command: ShellDesktopCommand): ShellDesktopPlan {
            val result = controller.request(command)
            val accepted = if (result is ShellCommandResult.Preview)
                controller.request(ShellDesktopCommand.Apply(result.id)) else result
            val plan = (accepted as ShellCommandResult.Accepted).plan!!
            repeat(plan.windows.size + 1) { transitions.tick(tick++) }
            assertSame(plan, port.published)
            factsById = factsById.mapValues { (id, fact) ->
                val size = plan.windows[id]?.takeIf { it.interactive }?.size
                fact.copy(sizing = if (size == null) fact.sizing else fact.sizing.copy(width = size.width, height = size.height),
                    minimized = metadata.get(id, ShellMetadata.windowOptions)?.minimized ?: fact.minimized)
            }
            port.factsById = factsById
            port.committedSizes = factsById.mapValues { (_, fact) -> ShellContentSize(fact.sizing.width, fact.sizing.height) }
            return plan
        }
    }

    private fun tiled(vararg rows: ShellDesktopRow, active: Long, selected: WindowId): ShellDesktopSnapshot =
        tiledTopology(*ShellDesktopRow.emptyTracks.map { track -> rows.firstOrNull { it.id == track.id } ?: track }
            .toTypedArray(), active = ShellWorkspaceId(active), selected = selected)

    /** The committed plan the drag feedback compares sizes against. */
    private fun committed(rig: Rig): ShellDesktopPlan {
        val state = rig.desktop.state.value
        val result = ShellTilingLayout().plan(ShellLayoutInput(state, state, 0, rig.factsById,
            ShellPose(Vector3.ZERO), DesktopPreferences()))
        return (result as ShellPlanResult.Success).plan
    }

    @Test fun instructionalTrackLandingIsTheRealJoinWithoutPublishingItsPreview() {
        val eye=Vector3(0f,1.6f,0f)
        val reference=DesktopPreferences().centralReference(eye.y)
        val rig=Rig(desktopFact(a),desktopFact(b),desktopFact(c),reference={reference})
        var now=0L
        fun commit(result:ShellCommandResult.Preview):ShellDesktopPlan {
            assertTrue(rig.controller.request(ShellDesktopCommand.Apply(result.id)) is ShellCommandResult.Accepted)
            repeat(20) {now+=16_000_000L;rig.transitions.tick(now)}
            return rig.port.published!!
        }
        var base=commit(rig.controller.request(ShellDesktopCommand.SwitchMode(ShellDesktopMode.TILED)) as ShellCommandResult.Preview)
        val central=base.topology.activeRow!!
        val steps=listOf(FullOnboardingPage.TRACK_ADD_FIRST,FullOnboardingPage.TRACK_ADD_SECOND,FullOnboardingPage.TRACK_ADD_THIRD)
        for((id,step) in listOf(a,b,c).zip(steps)) {
            val destination=checkNotNull(step.trackSlot)
            val old=rig.desktop.state.value
            val hypothetical=rig.controller.lessonTiledJoinPlan(id,destination,base)!!
            val target=checkNotNull(shellDesktopLandingTarget(hypothetical,id,rig.factsById.getValue(id).pixelsPerMeter))
            assertEquals(reference,hypothetical.reference)
            assertEquals(destination,shellFreeWindowSnapDestination(base,eye,target.pose,target.widthM,target.heightM))
            assertSame(old,rig.desktop.state.value)
            assertNull(rig.controller.pendingPreview)
            val real=rig.controller.request(ShellDesktopCommand.Join(listOf(id),destination,keepViewport=true)) as ShellCommandResult.Preview
            assertEquals(hypothetical.windows.getValue(id).pose,real.plan.windows.getValue(id).pose)
            assertEquals(hypothetical.windows.getValue(id).size,real.plan.windows.getValue(id).size)
            base=commit(real)
        }
        assertEquals(central,base.topology.activeRow)
        assertEquals(listOf(c),base.topology.rows.first().columns.map {it.slot.id})
        assertEquals(listOf(a,b),base.topology.rows[1].columns.map {it.slot.id})
    }

    @Test fun centeredSeedRowKeepsTheActiveReadingTrack() {
        val added=(1..5).map {WindowId("seed-$it")}
        val rig=Rig(*(listOf(a)+added).map {desktopFact(it)}.toTypedArray())
        var now=0L
        fun commit(result:ShellCommandResult.Preview):ShellDesktopPlan {
            assertTrue(rig.controller.request(ShellDesktopCommand.Apply(result.id)) is ShellCommandResult.Accepted)
            repeat(30) {now+=16_000_000L;rig.transitions.tick(now)}
            return rig.port.published!!
        }
        val start=commit(rig.controller.request(ShellDesktopCommand.SwitchMode(ShellDesktopMode.TILED,listOf(a))) as ShellCommandResult.Preview)
        val central=start.topology.activeRow!!
        val joined=rig.controller.request(ShellDesktopCommand.Join(added,
            ShellDestination.Workspace(ShellWorkspaceId(3)),keepViewport=true)) as ShellCommandResult.Preview
        assertEquals(central,joined.plan.topology.activeRow)
        val row=joined.plan.topology.rows.last()
        assertEquals(5,row.columns.size)
        val data=joined.plan.tiledGeometry!!.rows.getValue(row.id)
        val index=data.arcs.indices.minByOrNull {kotlin.math.abs(data.arcs[it]-row.focusU)}
        assertEquals(2,index)
        assertTrue(added.all {it in joined.plan.affected})
    }

    @Test fun independentPaperWithoutSideControlsCanEnterBothEnvironmentLayouts() {
        val source = WindowContentSource.HOST_NOTE_PAPER
        val paper = desktopFact(a).copy(
            sizing = noteWindowSizing(WindowContainerSpecs.NOTE_PAPER, 2f),
            pixelsPerMeter = ModelWindowPlacement.layoutPixelsPerMeter(400f, 2f),
            manageable = source.independentlyManaged,
            canJoinEnvironment = source.independentlyManaged,
        )
        for (mode in listOf(ShellDesktopMode.CANOPY, ShellDesktopMode.TILED)) {
            val initial = Rig(paper)
            val selected = initial.controller.request(ShellDesktopCommand.SwitchMode(mode, listOf(a)))
                as ShellCommandResult.Preview
            assertEquals(setOf(a), selected.plan.topology.membership.keys)
            assertNotNull(selected.plan.windows.getValue(a).pose)

            val added = Rig(paper)
            val empty = added.controller.request(ShellDesktopCommand.SwitchMode(mode)) as ShellCommandResult.Preview
            assertTrue(added.controller.request(ShellDesktopCommand.Apply(empty.id)) is ShellCommandResult.Accepted)
            repeat(4) { added.transitions.tick(it.toLong()) }
            val destination = if (mode == ShellDesktopMode.CANOPY) ShellDestination.Canopy()
                else ShellDestination.Workspace(added.desktop.state.value.activeRow)
            val joined = added.controller.request(ShellDesktopCommand.Join(listOf(a), destination))
                as ShellCommandResult.Preview
            assertEquals(setOf(a), joined.plan.topology.membership.keys)
            assertNotNull(joined.plan.windows.getValue(a).pose)
        }
    }

    @Test fun snappedWindowsAndTheirMainCannotEnterEitherEnvironmentLayout() {
        val main = desktopFact(a).copy(canJoinEnvironment = false)
        val member = desktopFact(b).copy(snapOwner = a, canJoinEnvironment = false)
        val emptyMain = desktopFact(c)
        for (mode in listOf(ShellDesktopMode.TILED, ShellDesktopMode.CANOPY)) {
            val rig = Rig(main, member, emptyMain)
            for (id in listOf(a, b)) {
                val command = ShellDesktopCommand.SwitchMode(mode, listOf(id))
                assertEquals(ShellCommandResult.Rejected(ShellPlanRejection.SNAP_GROUP, listOf(id)),
                    rig.controller.request(command))
            }
            val preview = rig.controller.request(ShellDesktopCommand.SwitchMode(mode, listOf(c)))
                as ShellCommandResult.Preview
            assertEquals(setOf(c), preview.plan.topology.membership.keys)
        }
    }

    @Test fun aPreviouslyEligibleWindowCannotJoinAfterAcquiringASnappedMember() {
        val main = desktopFact(a)
        val rig = Rig(main)
        val preview = rig.controller.request(ShellDesktopCommand.SwitchMode(ShellDesktopMode.TILED, listOf(a)))
            as ShellCommandResult.Preview
        rig.port.factsById = mapOf(a to main.copy(canJoinEnvironment = false))
        assertEquals(ShellCommandResult.Rejected(ShellPlanRejection.SNAP_GROUP, listOf(a)),
            rig.controller.request(ShellDesktopCommand.Apply(preview.id)))
        assertEquals(ShellDesktopMode.FREEFORM, rig.desktop.state.value.mode)
    }

    @Test fun canopyAndTracksUseTheirOwnSavedDistanceWhileSwitchingModes() {
        val preferences = DesktopPreferences(distanceM = 15f, canopyDistanceM = 5f)
        var reference = preferences.centralReference(1.6f)
        val rig = Rig(reference = { reference }, preferences = preferences)
        val canopy = rig.controller.request(ShellDesktopCommand.SwitchMode(ShellDesktopMode.CANOPY))
            as ShellCommandResult.Preview
        assertEquals(-5f, canopy.plan.reference.position.z, 0f)
        assertEquals(5f, canopy.plan.preferences.distanceM, 0f)
        rig.controller.request(ShellDesktopCommand.Apply(canopy.id))
        repeat(4) { rig.transitions.tick(it.toLong()) }
        reference = canopy.plan.reference
        val tracks = rig.controller.request(ShellDesktopCommand.SwitchMode(ShellDesktopMode.TILED))
            as ShellCommandResult.Preview
        assertEquals(-15f, tracks.plan.reference.position.z, 0f)
        assertEquals(15f, tracks.plan.preferences.distanceM, 0f)
    }

    @Test fun theSameHeldWheelMotionCanEnterAndLeaveBothLargeContainerSnapRanges() {
        val preferences = DesktopPreferences()
        for (mode in listOf(ShellDesktopMode.CANOPY, ShellDesktopMode.TILED)) {
            val reference = preferences.forMode(mode).centralReference(1.6f)
            val eye = Vector3(0f, 1.6f, 0f)
            val rig = Rig(desktopFact(a), reference = { reference }, preferences = preferences)
            val empty = rig.controller.request(ShellDesktopCommand.SwitchMode(mode)) as ShellCommandResult.Preview
            val plan = empty.plan
            val start = ShellPose(reference.position + Vector3(0f, 0f, 2f))
            val motion = checkNotNull(ModelTitleDepthMotion.begin(start, eye, Vector3.ZERO))
            fun destination(pose: ShellPose) = shellFreeWindowSnapDestination(plan, eye, pose, .1f, .1f)
            assertNull(destination(start))
            assertTrue(motion.queue(4f))
            var presented = start
            repeat(90) { presented = motion.advance(1f / 90f) }
            assertNotNull(destination(presented))
            assertTrue(motion.queue(-4f))
            repeat(90) { presented = motion.advance(1f / 90f) }
            assertNull(destination(presented))
        }
    }

    @Test fun bothEmptyContainersUseOneSidedDepthAndRequireMostOfTheBody() {
        val preferences = DesktopPreferences()
        val reference = preferences.centralReference(1.6f)
        for (mode in listOf(ShellDesktopMode.CANOPY, ShellDesktopMode.TILED)) {
            val rig = Rig(desktopFact(a), reference = { reference }, preferences = preferences)
            val source = rig.commit(ShellDesktopCommand.SwitchMode(mode))
            val eye = Vector3(0f, 0f, source.preferences.layoutDistanceM)
            val viewer = reference.compose(ShellPose(eye)).position
            fun atDepth(z: Float) = reference.copy(position = reference.position + Vector3(0f, 0f, z))
            fun destinationAt(z: Float) = shellFreeWindowSnapDestination(source, viewer, atDepth(z), .1f, .1f)
            val destination = checkNotNull(destinationAt(-30f))
            assertEquals(destination, destinationAt(.9f))
            assertNull(destinationAt(1.1f))

            fun atEdge(edge: Vector3, offset: Float): ShellDestination? {
                val aim = edge + Vector3(0f, offset, 0f)
                val body = reference.compose(ShellPose(eye + (aim - eye) * 3f, scale = 3f))
                return shellFreeWindowSnapDestination(source, viewer, body, .04f, .4f)
            }
            val top = if (mode == ShellDesktopMode.CANOPY) {
                val surface = source.preferences.canopySurface
                surface.point(0.0, surface.topRow * surface.step)
            } else {
                // Both tracks receive the body at their seam. Only track 1 has an outer top edge.
                val tracks = source.tiledGeometry!!.tracks
                val viewport = ShellCurvedViewport(source.preferences)
                fun upperEdge(id: ShellWorkspaceId): Vector3 {
                    val track = tracks.getValue(id)
                    return viewport.trackPoint(0.0, track.height / 2, 0.0, track).position
                }
                val upper = ShellWorkspaceId(1)
                val active = checkNotNull(source.topology.activeRow)
                val seam = upperEdge(active)
                assertEquals(ShellDestination.Workspace(active, 0), atEdge(seam, -.1f))
                assertNotNull(atEdge(seam, 0f))
                assertEquals(ShellDestination.Workspace(upper, 0), atEdge(seam, .1f))
                upperEdge(upper)
            }
            assertNull(atEdge(top, .1f))
            assertNull(atEdge(top, 0f))
            assertNotNull(atEdge(top, -.1f))

            val join = rig.controller.request(ShellDesktopCommand.Join(listOf(a), destination, keepViewport = true))
                as ShellCommandResult.Preview
            assertTrue(join.plan.windows.getValue(a).interactive)
            assertNotNull(join.plan.windows.getValue(a).pose)
            assertEquals(source.topology.activeRow, join.plan.topology.activeRow)
            assertTrue(rig.desktop.state.value.membership.isEmpty())
        }
    }

    @Test fun aFarUpperRightCanopyWindowUsesTheCurrentViewRayForItsLandingCell() {
        val preferences = DesktopPreferences()
        val reference = preferences.centralReference(1.6f)
        val surface = preferences.canopySurface
        val eye = Vector3(.22f, -.08f, surface.radius.toFloat() + .13f)
        val viewer = reference.compose(ShellPose(eye)).position
        val target = surface.point(8 * surface.step, 5 * surface.step)
        val far = reference.compose(ShellPose(eye + (target - eye) * 3f))
        val plan = ShellDesktopPlan(0, 0, ShellDesktopSnapshot(mode = ShellDesktopMode.CANOPY),
            emptyMap(), emptySet(), reference = reference, preferences = preferences)
        assertEquals(ShellDestination.Canopy(8 to 5), shellFreeWindowSnapDestination(plan, viewer, far, .1f, .1f))
    }

    @Test fun tiledFreeWindowCanSnapFromTheActualLeftRightAndEmptyUpperTrack() {
        val preferences = DesktopPreferences()
        val reference = preferences.centralReference(1.6f)
        val rig = Rig(desktopFact(a), desktopFact(b), reference = { reference }, preferences = preferences)
        val started = rig.controller.request(ShellDesktopCommand.SwitchMode(ShellDesktopMode.TILED, listOf(a)))
            as ShellCommandResult.Preview
        rig.controller.request(ShellDesktopCommand.Apply(started.id))
        repeat(4) { rig.transitions.tick(it.toLong()) }
        val source = rig.transitions.applied!!
        val active = checkNotNull(source.topology.activeRow)
        val viewer = reference.compose(ShellPose(Vector3(0f, 0f, preferences.layoutDistanceM))).position
        val destinations = listOf(ShellDestination.Workspace(active, index = 0),
            ShellDestination.Workspace(active, index = 1), ShellDestination.Workspace(ShellWorkspaceId(1), index = 0))
        for (destination in destinations) {
            val preview = rig.controller.request(ShellDesktopCommand.Join(listOf(b), destination, keepViewport = true))
                as ShellCommandResult.Preview
            val goal = preview.plan.windows.getValue(b)
            val pose = checkNotNull(goal.pose)
            assertTrue(goal.interactive)
            val sourceFact = rig.factsById.getValue(b)
            val aimed = shellFreeWindowSnapDestination(source, viewer, pose,
                goal.size.width / sourceFact.pixelsPerMeter, goal.size.height / sourceFact.pixelsPerMeter)
            assertEquals(destination, aimed)
            assertEquals(active, preview.plan.topology.activeRow)
            assertEquals(setOf(a), rig.desktop.state.value.membership.keys)
        }

        val track = source.tiledGeometry!!.tracks.getValue(active)
        val viewport = ShellCurvedViewport(preferences)
        val rightPose = reference.compose(viewport.trackPoint(.42, 0.0, 0.0, track))
        val leftPose = reference.compose(viewport.trackPoint(-.42, 0.0, 0.0, track))
        val rightCenter = ShellDestination.Workspace(active, index = 1, centerOnDrop = true)
        val leftCenter = ShellDestination.Workspace(active, index = 0, centerOnDrop = true)
        assertEquals(rightCenter, shellFreeWindowSnapDestination(source, viewer, rightPose, 1.12f, .4f, leftCenter))
        assertEquals(leftCenter, shellFreeWindowSnapDestination(source, viewer, leftPose, 1.12f, .4f, rightCenter))
    }

    @Test fun freeformSelectAllCommitsEveryCheckedWindowToTheActiveCanopyAfterPageClose() {
        val rig = Rig(desktopFact(a), desktopFact(b), desktopFact(c))
        val selection = ShellModeSelection()
        val candidates = listOf(a, b, c)
        selection.begin(ShellDesktopMode.CANOPY, additive = false)
        val flow = requireNotNull(selection.flow)
        val confirm = { requireNotNull(selection.confirmation(flow, candidates, rig.desktop.state.value)) }
        selection.selectAll(candidates)
        val preview = rig.controller.request(confirm()) as ShellCommandResult.Preview
        assertTrue(rig.controller.request(ShellDesktopCommand.Apply(preview.id)) is ShellCommandResult.Accepted)
        selection.finish()
        repeat(4) { rig.transitions.tick(it.toLong()) }

        val plan = requireNotNull(rig.port.published)
        assertEquals(ShellDesktopMode.CANOPY, rig.desktop.state.value.mode)
        assertEquals(candidates.toSet(), rig.desktop.state.value.activeMembers().toSet())
        for (id in candidates) {
            assertTrue(plan.windows.getValue(id).interactive)
            assertNotNull(plan.windows.getValue(id).pose)
        }
    }

    @Test fun confirmationUsesLatestChecksAndDistinguishesEmptyReplacementFromEmptyAddition() {
        val selection = ShellModeSelection()
        val desktop = ShellDesktopSnapshot()
        val candidates = listOf(a, b, c)
        selection.begin(ShellDesktopMode.CANOPY, additive = false)
        val flow = requireNotNull(selection.flow)
        selection.selectAll(candidates)
        selection.toggle(b, false)
        assertEquals(ShellDesktopCommand.SwitchMode(ShellDesktopMode.CANOPY, listOf(a)),
            selection.confirmation(flow, listOf(a, b), desktop))
        selection.clear()
        assertEquals(ShellDesktopCommand.SwitchMode(ShellDesktopMode.CANOPY),
            selection.confirmation(flow, candidates, desktop))
        selection.begin(ShellDesktopMode.CANOPY, additive = true)
        assertNull(selection.confirmation(requireNotNull(selection.flow), candidates, desktop))
    }

    @Test fun canopyJoinPushesFromTheRequestedSlotAndReturnsANeighbourPastContact() {
        val rig = Rig(desktopFact(a), desktopFact(b))
        val initial = rig.controller.request(ShellDesktopCommand.SwitchMode(ShellDesktopMode.CANOPY, listOf(a)))
            as ShellCommandResult.Preview
        rig.controller.request(ShellDesktopCommand.Apply(initial.id))
        repeat(4) { rig.transitions.tick(it.toLong()) }
        val home = rig.desktop.state.value.canopy.single()
        fun join(x: Int, drag: ShellCanopyDragSample? = null) =
            (rig.controller.request(ShellDesktopCommand.Join(listOf(b), ShellDestination.Canopy(x to 0, drag),
                keepViewport = true)) as ShellCommandResult.Preview).plan.topology.canopy.associateBy { it.id }
        val touching = join(-8)
        val incoming = touching.getValue(b)
        val pushed = touching.getValue(a)
        assertEquals(incoming.x + incoming.width, pushed.x, 0.0)
        assertEquals(home.y, pushed.y, 0.0)
        assertEquals(home.width, pushed.width, 0.0)
        assertEquals(home, join(-25, ShellCanopyDragSample(touching)).getValue(a))
        assertEquals(listOf(home), rig.desktop.state.value.canopy)
    }

    @Test fun canopyOverviewMovesToExplicitWorkspaceWithoutSwitchingOrResizing() {
        val rig = Rig(desktopFact(a),desktopFact(b))
        var now = 0L
        fun commit(command: ShellDesktopCommand): ShellDesktopPlan {
            val result = rig.controller.request(command)
            val accepted = if (result is ShellCommandResult.Preview)
                rig.controller.request(ShellDesktopCommand.Apply(result.id)) else result
            assertTrue(accepted is ShellCommandResult.Accepted)
            repeat(12) { rig.transitions.tick(now++) }
            return rig.transitions.applied!!
        }
        val first = commit(ShellDesktopCommand.SwitchMode(ShellDesktopMode.CANOPY,listOf(a,b)))
        val untouched = first.topology.canopy.first { it.id == b }
        val size = first.windows.getValue(a).size
        val moved = commit(ShellDesktopCommand.Move(listOf(a),ShellDestination.Canopy(workspace=ShellCanopyWorkspace.SECOND),true))
        assertEquals(ShellCanopyWorkspace.FIRST,moved.topology.activeCanopy)
        assertEquals(ShellMembership.Canopy(ShellCanopyWorkspace.SECOND),moved.topology.membership[a])
        assertEquals(untouched,moved.topology.canopy.first { it.id == b })
        assertEquals(size,moved.windows.getValue(a).size)
        assertNull(moved.windows.getValue(a).pose)
        assertNotNull(moved.windows.getValue(b).pose)
        assertEquals(b,moved.topology.selected)
        val hidden = commit(ShellDesktopCommand.Move(listOf(a),ShellDestination.Canopy(workspace=ShellCanopyWorkspace.THIRD),true))
        assertEquals(ShellMembership.Canopy(ShellCanopyWorkspace.THIRD),hidden.topology.membership[a])
        assertEquals(ShellCanopyWorkspace.FIRST,hidden.topology.activeCanopy)
        assertNull(hidden.windows.getValue(a).pose)
        val returned = commit(ShellDesktopCommand.Move(listOf(a),ShellDestination.Canopy(workspace=ShellCanopyWorkspace.FIRST),true))
        assertEquals(ShellCanopyWorkspace.FIRST,returned.topology.activeCanopy)
        assertNotNull(returned.windows.getValue(a).pose)
        assertEquals(size,returned.windows.getValue(a).size)
        assertEquals(untouched,returned.topology.canopy.first { it.id == b })
    }

    @Test fun trackOverviewMovesToOccupiedAndEmptyTracksWithoutSwitchingCenter() {
        for (track in listOf(ShellWorkspaceId(2),ShellWorkspaceId(3))) {
            val rig=Rig(desktopFact(a),desktopFact(b),desktopFact(c))
            val row=desktopRow(1,desktopColumn(1,desktopSlot(a),width=28),desktopColumn(2,desktopSlot(b),width=28))
            val other=desktopRow(2,desktopColumn(3,desktopSlot(c),width=28))
            assertTrue(rig.desktop.commit(0,tiled(row,other,active=1,selected=a)))
            val original=committed(rig)
            rig.transitions.adopt(original)
            val destination=ShellDestination.Workspace(track)
            val result=rig.controller.request(ShellDesktopCommand.Move(listOf(a),destination,keepViewport=true,fromOverview=true))
            assertTrue(result is ShellCommandResult.Accepted)
            repeat(12) {rig.transitions.tick(it.toLong())}
            val applied=rig.transitions.applied!!
            val owner=applied.topology.membership.getValue(a) as ShellMembership.Tiled
            assertEquals(row.id,applied.topology.activeRow)
            assertEquals(b,applied.topology.selected)
            assertEquals(original.windows.getValue(a).size,applied.windows.getValue(a).size)
            assertEquals(track,owner.workspace)
            assertEquals(ShellWorkspaceId.tracks,applied.topology.rows.map {it.id})
        }
    }

    @Test fun threeCanopiesKeepIndependentSlotsAndRecallTheirOwner() {
        val rig = Rig(desktopFact(a), desktopFact(b), desktopFact(c))
        var tick = 0L
        fun commit(command: ShellDesktopCommand): ShellDesktopPlan {
            val result = rig.controller.request(command)
            val accepted = if (result is ShellCommandResult.Preview)
                rig.controller.request(ShellDesktopCommand.Apply(result.id)) else result
            assertTrue(accepted is ShellCommandResult.Accepted)
            repeat(12) { rig.transitions.tick(tick++) }
            return rig.transitions.applied!!
        }
        val first = commit(ShellDesktopCommand.SwitchMode(ShellDesktopMode.CANOPY, listOf(a)))
        assertEquals(ShellCanopyWorkspace.FIRST, first.topology.activeCanopy)
        assertEquals(ShellCommandResult.Unchanged, rig.controller.request(
            ShellDesktopCommand.Navigate(DesktopAction.PREVIOUS_CONTEXT)))
        val emptySecond = commit(ShellDesktopCommand.Navigate(DesktopAction.NEXT_CONTEXT))
        assertEquals(ShellCanopyWorkspace.SECOND, emptySecond.topology.activeCanopy)
        assertNull(emptySecond.windows.getValue(a).pose)
        assertNotNull(shellCanopyOrbit(first, emptySecond))
        val second = commit(ShellDesktopCommand.Join(listOf(b), ShellDestination.Canopy()))
        assertEquals(first.topology.canopy.single(), second.topology.canopy.first { it.id == a })
        val slotA = second.topology.canopy.first { it.id == a }
        val slotB = second.topology.canopy.first { it.id == b }
        assertEquals(ShellCanopyWorkspace.SECOND, slotB.workspace)
        assertEquals(slotA.x, slotB.x, 0.0)
        assertEquals(slotA.y, slotB.y, 0.0)
        assertNull(second.windows.getValue(a).pose)
        assertNotNull(second.windows.getValue(b).pose)
        assertNull(shellCanopyOrbit(emptySecond, second))
        val emptyThird = commit(ShellDesktopCommand.Navigate(DesktopAction.NEXT_CONTEXT))
        assertEquals(ShellCanopyWorkspace.THIRD, emptyThird.topology.activeCanopy)
        val third = commit(ShellDesktopCommand.Join(listOf(c), ShellDestination.Canopy()))
        assertEquals(setOf(a,b,c), third.topology.membership.keys)
        assertEquals(ShellCommandResult.Unchanged, rig.controller.request(
            ShellDesktopCommand.Navigate(DesktopAction.NEXT_CONTEXT)))
        val back = commit(ShellDesktopCommand.Navigate(DesktopAction.PREVIOUS_CONTEXT))
        assertNotNull(shellCanopyOrbit(third, back))
        assertNotNull(back.windows.getValue(b).pose)
        assertNull(back.windows.getValue(c).pose)
        val recalled = commit(ShellDesktopCommand.Restore(a))
        assertEquals(ShellCanopyWorkspace.FIRST, recalled.topology.activeCanopy)
        assertNotNull(recalled.windows.getValue(a).pose)
        assertNull(recalled.windows.getValue(b).pose)
        val removed = commit(ShellDesktopCommand.Remove(listOf(a)))
        assertTrue(removed.topology.activeCanopyMembers.isEmpty())
        assertEquals(setOf(b,c), removed.topology.membership.keys)
        assertEquals(3, ShellCanopyWorkspace.entries.size)
    }

    @Test fun returningFromTracksRestoresThreePagesTouchingSlotsAndExactPixelsOnReveal() {
        val d = WindowId("win-d")
        val rig = Rig(desktopFact(a, 445, 317), desktopFact(b), desktopFact(c, 401, 209), desktopFact(d, 320, 160))
        rig.commit(ShellDesktopCommand.SwitchMode(ShellDesktopMode.CANOPY, listOf(a)))
        rig.commit(ShellDesktopCommand.EditCanopyMember(a, -7.0, -5.0, ShellContentSize(479, 333)))
        rig.commit(ShellDesktopCommand.Join(listOf(d), ShellDestination.Canopy(13 to 0)))
        rig.commit(ShellDesktopCommand.Navigate(DesktopAction.NEXT_CONTEXT))
        rig.commit(ShellDesktopCommand.Join(listOf(b), ShellDestination.Canopy()))
        rig.commit(ShellDesktopCommand.EditCanopyMember(b, 9.0, 1.0, ShellContentSize(451, 243)))
        rig.commit(ShellDesktopCommand.Navigate(DesktopAction.NEXT_CONTEXT))
        rig.commit(ShellDesktopCommand.Join(listOf(c), ShellDestination.Canopy()))
        val saved = rig.commit(ShellDesktopCommand.Navigate(DesktopAction.PREVIOUS_CONTEXT))
        val homes = saved.topology.canopy.associateBy { it.id }
        assertEquals(homes.getValue(a).x + homes.getValue(a).width, homes.getValue(d).x, 0.0)
        rig.commit(ShellDesktopCommand.SwitchMode(ShellDesktopMode.TILED, listOf(a, b, c, d)))
        assertNotEquals(401, rig.factsById.getValue(c).sizing.width)
        rig.port.requested.clear()
        val restored = rig.commit(ShellDesktopCommand.SwitchMode(ShellDesktopMode.CANOPY, listOf(d, c, b, a)))
        assertEquals(ShellCanopyWorkspace.SECOND, restored.topology.activeCanopy)
        assertEquals(homes, restored.topology.canopy.associateBy { it.id })
        assertEquals(setOf(b), restored.windows.values.filter { it.interactive }.map { it.id }.toSet())
        assertEquals(listOf(b to ShellContentSize(451, 243)), rig.port.requested)
        val third = rig.commit(ShellDesktopCommand.Navigate(DesktopAction.NEXT_CONTEXT))
        assertEquals(ShellContentSize(401, 209), third.windows.getValue(c).size)
        assertEquals(c to ShellContentSize(401, 209), rig.port.requested.last())
        val first = rig.commit(ShellDesktopCommand.Restore(a))
        assertEquals(ShellCanopyWorkspace.FIRST, first.topology.activeCanopy)
        assertEquals(ShellContentSize(479, 333), first.windows.getValue(a).size)
        assertEquals(homes, first.topology.canopy.associateBy { it.id })
    }

    @Test fun inactiveCanopySurvivesFreeformWithoutUnminimizingOrReplacingItsPixels() {
        val rig = Rig(desktopFact(a, 445, 317), desktopFact(b), desktopFact(c))
        rig.commit(ShellDesktopCommand.SwitchMode(ShellDesktopMode.CANOPY, listOf(a)))
        val home = rig.commit(ShellDesktopCommand.EditCanopyMember(a, 4.0, 6.0, ShellContentSize(471, 281)))
            .topology.canopy.single()
        rig.commit(ShellDesktopCommand.Navigate(DesktopAction.NEXT_CONTEXT))
        rig.commit(ShellDesktopCommand.Join(listOf(b), ShellDestination.Canopy()))
        rig.commit(ShellDesktopCommand.SwitchMode(ShellDesktopMode.TILED, listOf(a, b)))
        rig.commit(ShellDesktopCommand.Minimize(a))
        rig.commit(ShellDesktopCommand.SwitchMode(ShellDesktopMode.FREEFORM))
        rig.port.requested.clear()
        val back = rig.commit(ShellDesktopCommand.SwitchMode(ShellDesktopMode.CANOPY, listOf(c, a)))
        assertEquals(ShellCanopyWorkspace.SECOND, back.topology.activeCanopy)
        assertEquals(listOf(c), back.topology.activeMembers())
        assertEquals(home, back.topology.canopy.first { it.id == a })
        assertTrue(a !in rig.port.requested.map { it.first })
        assertTrue(b !in back.topology.membership)
        assertTrue(rig.factsById.getValue(a).minimized)
        val restored = rig.commit(ShellDesktopCommand.Restore(a))
        assertEquals(ShellContentSize(471, 281), restored.windows.getValue(a).size)
        assertTrue(restored.windows.getValue(a).interactive)
        val replacement = rig.commit(ShellDesktopCommand.SwitchMode(ShellDesktopMode.CANOPY, listOf(b, a)))
        assertEquals(listOf(a, b), replacement.topology.activeMembers())
        assertEquals(home, replacement.topology.canopy.first { it.id == a })
        assertTrue(c !in replacement.topology.membership)
    }

    @Test fun returningFromCanopyRestoresEachTrackReadingAndEditsNotTheOtherModesSelection() {
        val d = WindowId("win-d")
        val e = WindowId("win-e")
        val rig = Rig(desktopFact(a), desktopFact(b), desktopFact(c), desktopFact(d), desktopFact(e))
        rig.commit(ShellDesktopCommand.SwitchMode(ShellDesktopMode.TILED, listOf(a, b, c)))
        rig.commit(ShellDesktopCommand.Navigate(DesktopAction.NEXT_WINDOW))
        rig.commit(ShellDesktopCommand.Join(listOf(d, e), ShellDestination.Workspace(ShellWorkspaceId(1)), keepViewport = true))
        rig.commit(ShellDesktopCommand.Navigate(DesktopAction.PREVIOUS_CONTEXT))
        val saved = rig.commit(ShellDesktopCommand.ResizeMemberSpan(e, widthCells = 30, heightCells = 14))
        assertTrue(saved.topology.rows.take(2).all { it.focusU > 0.0 })
        rig.commit(ShellDesktopCommand.SwitchMode(ShellDesktopMode.CANOPY, listOf(a, b, c, d, e)))
        rig.controller.request(ShellDesktopCommand.Select(b))
        val back = rig.commit(ShellDesktopCommand.SwitchMode(ShellDesktopMode.TILED, listOf(c, a, e, b, d)))
        assertEquals(ShellWorkspaceId(1), back.topology.activeRow)
        assertEquals(saved.topology.rows, back.topology.rows)
        assertEquals(e, back.topology.selected)
        assertEquals(saved.windows.getValue(e).size, back.windows.getValue(e).size)
        assertEquals(c, rig.commit(ShellDesktopCommand.Navigate(DesktopAction.NEXT_CONTEXT)).topology.selected)
    }

    @Test fun freeformRoundTripReanchorsAfterCloseAndDropsOnlyAnObsoleteSpanLock() {
        val d = WindowId("win-d")
        val rig = Rig(desktopFact(a), desktopFact(b), desktopFact(c), desktopFact(d))
        rig.commit(ShellDesktopCommand.SwitchMode(ShellDesktopMode.TILED, listOf(a, b, c)))
        rig.commit(ShellDesktopCommand.ResizeMemberSpan(c, widthCells = 34, heightCells = 16))
        rig.commit(ShellDesktopCommand.SwitchMode(ShellDesktopMode.FREEFORM))
        rig.metadata.removeWindow(b)
        rig.desktop.remove(b)
        rig.factsById = rig.factsById - b + (c to desktopFact(c, width = 400, maxWidth = 432))
        rig.port.factsById = rig.factsById
        val back = rig.commit(ShellDesktopCommand.SwitchMode(ShellDesktopMode.TILED, listOf(d, c, a)))
        assertEquals(listOf(a, c, d), back.topology.orderedMembers())
        assertEquals(a, back.topology.selected)
        assertEquals(0f, back.reference.relative(back.windows.getValue(a).pose!!).position.x, 1e-5f)
        val slot = back.topology.rows[1].columns[1].slot
        assertTrue(!slot.widthLocked && slot.heightLocked)
        assertEquals(16, slot.heightCells)
        assertTrue(back.windows.getValue(c).size.width <= 432)
        assertNull(rig.metadata.get(b, ShellMetadata.tiledLayout))
    }

    @Test fun returningToAnEmptyActivePageKeepsItEmptyAndUsesLivePixelsWhenMemoryNoLongerFits() {
        val rig = Rig(desktopFact(a, 509, 277), desktopFact(b))
        rig.commit(ShellDesktopCommand.SwitchMode(ShellDesktopMode.CANOPY, listOf(a, b)))
        rig.commit(ShellDesktopCommand.Navigate(DesktopAction.NEXT_CONTEXT))
        rig.commit(ShellDesktopCommand.SwitchMode(ShellDesktopMode.FREEFORM))
        rig.factsById = rig.factsById + (a to desktopFact(a, width = 373, height = 211, maxWidth = 400))
        rig.port.factsById = rig.factsById
        val back = rig.commit(ShellDesktopCommand.SwitchMode(ShellDesktopMode.CANOPY, listOf(a)))
        assertEquals(ShellCanopyWorkspace.SECOND, back.topology.activeCanopy)
        assertTrue(back.topology.activeMembers().isEmpty())
        assertNull(back.topology.selected)
        assertEquals(setOf(a), back.topology.membership.keys)
        assertTrue(a in back.affected)
        val restored = rig.commit(ShellDesktopCommand.Restore(a))
        assertEquals(ShellContentSize(373, 211), restored.windows.getValue(a).size)
        assertEquals(12.0, restored.topology.canopy.single().width, 0.0)
    }

    @Test fun addingToTheSameModeDoesNotRevealASelectedSideWindowOrRotateTheReadingTrack() {
        val d = WindowId("win-d")
        val rig = Rig(desktopFact(a), desktopFact(b), desktopFact(c), desktopFact(d))
        rig.commit(ShellDesktopCommand.SwitchMode(ShellDesktopMode.TILED, listOf(a, b, c)))
        val reading = rig.commit(ShellDesktopCommand.Navigate(DesktopAction.NEXT_WINDOW))
        rig.controller.request(ShellDesktopCommand.Select(a))
        val added = rig.commit(ShellDesktopCommand.SwitchMode(ShellDesktopMode.TILED, listOf(d, c, b, a)))
        assertEquals(reading.topology.rows[1].focusU, added.topology.rows[1].focusU, 1e-8)
        assertEquals(a, added.topology.selected)
        assertEquals(listOf(a, b, c, d), added.topology.activeMembers())
    }

    @Test fun cancelledAndInterruptedCanopyEditsNeverBecomeReturnTargets() {
        val rig = Rig(desktopFact(a, 441, 303))
        val original = rig.commit(ShellDesktopCommand.SwitchMode(ShellDesktopMode.CANOPY, listOf(a)))
        val edit = ShellDesktopCommand.EditCanopyMember(a, 5.0, 2.0, ShellContentSize(511, 347))
        assertTrue(rig.controller.request(edit) is ShellCommandResult.Preview)
        rig.controller.request(ShellDesktopCommand.Cancel)
        val preview = rig.controller.request(edit) as ShellCommandResult.Preview
        rig.controller.request(ShellDesktopCommand.Apply(preview.id))
        rig.transitions.interrupt(a, ShellPlanRejection.CONTENT_NOT_READY)
        rig.commit(ShellDesktopCommand.SwitchMode(ShellDesktopMode.TILED, listOf(a)))
        val back = rig.commit(ShellDesktopCommand.SwitchMode(ShellDesktopMode.CANOPY, listOf(a)))
        assertEquals(original.topology.canopy, back.topology.canopy)
        assertEquals(ShellContentSize(441, 303), back.windows.getValue(a).size)
    }

    @Test fun canopyUsesTheSharedEmptySelectionAddMoveAndLeaveTransactions() {
        val rig=Rig(desktopFact(a),desktopFact(b))
        fun commit(command: ShellDesktopCommand): ShellDesktopPlan {
            val result=rig.controller.request(command) as ShellCommandResult.Preview
            assertTrue(rig.controller.request(ShellDesktopCommand.Apply(result.id)) is ShellCommandResult.Accepted)
            repeat(result.plan.windows.size+2) {rig.transitions.tick(it.toLong())}
            return rig.transitions.applied!!
        }
        val empty=commit(ShellDesktopCommand.SwitchMode(ShellDesktopMode.CANOPY))
        assertEquals(ShellDesktopMode.CANOPY,empty.topology.mode)
        assertTrue(empty.windows.isEmpty())
        val added=commit(ShellDesktopCommand.Join(listOf(a,b),ShellDestination.Canopy()))
        assertEquals(setOf(a,b),added.topology.membership.keys)
        assertTrue(added.topology.membership.values.all {it==ShellMembership.Canopy(ShellCanopyWorkspace.FIRST)})
        val neighbour=added.windows.getValue(b)
        val moved=commit(ShellDesktopCommand.EditCanopyMember(a,-12.0,8.0))
        assertEquals(neighbour,moved.windows.getValue(b))
        assertEquals(-12.0,moved.topology.canopy.first {it.id==a}.x,0.0)
        val remaining=commit(ShellDesktopCommand.Remove(listOf(a,b)))
        assertEquals(ShellDesktopMode.CANOPY,remaining.topology.mode)
        assertTrue(remaining.topology.membership.isEmpty())
        val free=commit(ShellDesktopCommand.SwitchMode(ShellDesktopMode.FREEFORM))
        assertTrue(free.topology.canopy.isEmpty())
        assertEquals(ShellDesktopMode.FREEFORM,free.topology.mode)
    }

    @Test fun aCanopyWindowKeepsItsPixelDimensionsWhenMovedOrItsSurfaceCurvatureChanges() {
        val rig=Rig(desktopFact(a))
        fun commit(command: ShellDesktopCommand): ShellDesktopPlan {
            val preview=rig.controller.request(command) as ShellCommandResult.Preview
            assertTrue(rig.controller.request(ShellDesktopCommand.Apply(preview.id)) is ShellCommandResult.Accepted)
            repeat(preview.plan.windows.size+2) {rig.transitions.tick(it.toLong())}
            return rig.transitions.applied!!
        }
        val source=commit(ShellDesktopCommand.SwitchMode(ShellDesktopMode.CANOPY,listOf(a)))
        // Real clients can report a natural pixel size that is not an exact multiple of a grid
        // step. A subsequent move must not snap those pixels back to the old integer footprint.
        val initial=source.windows.getValue(a)
        val expected=initial.size.copy(width=initial.size.width-3,height=initial.size.height-5)
        rig.port.committedSizes=mapOf(a to expected)
        rig.factsById=rig.factsById.mapValues {(_,fact) ->fact.copy(sizing=fact.sizing.copy(width=expected.width,height=expected.height))}
        rig.port.factsById=rig.factsById
        rig.port.requested.clear()
        val surface=ShellCanopySurface(source.preferences)
        for((x,y) in listOf(-7 to surface.topRow-10,-7 to surface.bottomRow,
            surface.halfColumns-14 to 3,-surface.halfColumns to 3)) {
            val moved=commit(ShellDesktopCommand.EditCanopyMember(a,x.toDouble(),y.toDouble()))
            assertEquals(expected,moved.windows.getValue(a).size)
            assertEquals(initial.pose!!.scale,moved.windows.getValue(a).pose!!.scale)
            assertTrue(initial.pose!!.position!=moved.windows.getValue(a).pose!!.position)
            assertTrue(rig.port.requested.isEmpty())
        }
        for(degrees in listOf(100f,110f,150f,200f)) {
            val tuned=commit(ShellDesktopCommand.Configure(preferences=DesktopPreferences(canopyVerticalBendDegrees=degrees)))
            assertEquals(expected,tuned.windows.getValue(a).size)
            assertEquals(initial.pose!!.scale,tuned.windows.getValue(a).pose!!.scale)
            assertTrue(rig.port.requested.isEmpty())
        }
    }

    @Test fun canopyJoinPreservesNaturalPixelsAndExplicitResizeIsNotQuantizedToGridCells() {
        val fact=desktopFact(a,width=445,height=317)
        val rig=Rig(fact)
        val joined=rig.controller.request(ShellDesktopCommand.SwitchMode(ShellDesktopMode.CANOPY,listOf(a))) as ShellCommandResult.Preview
        assertEquals(ShellContentSize(445,317),joined.plan.windows.getValue(a).size)
        val slot=joined.plan.topology.canopy.single()
        assertEquals(14.0,slot.width,0.0)
        assertTrue(rig.port.requested.isEmpty())
        rig.controller.request(ShellDesktopCommand.Apply(joined.id))
        repeat(3) {rig.transitions.tick(it.toLong())}
        val edit=rig.controller.request(ShellDesktopCommand.EditCanopyMember(a,slot.x,slot.y,ShellContentSize(479,333))) as ShellCommandResult.Preview
        assertEquals(ShellContentSize(479,333),edit.plan.windows.getValue(a).size)
        val resized=edit.plan.topology.canopy.single()
        assertEquals(15.0,resized.width,0.0);assertEquals(11.0,resized.height,0.0)
    }

    @Test fun canopyReleaseKeepsThePreviewedLandingCentreRotationAndNaturalPixelSize() {
        val natural = ShellContentSize(445, 317)
        val rig = Rig(desktopFact(a, width = natural.width, height = natural.height))
        rig.port.committedSizes = mapOf(a to natural)
        val entered = rig.commit(ShellDesktopCommand.SwitchMode(ShellDesktopMode.CANOPY, listOf(a)))
        val preview = rig.controller.request(ShellDesktopCommand.EditCanopyMember(a, 20.375, 9.0),
            frameGestureOwner = a) as ShellCommandResult.Preview
        val landing = preview.plan.windows.getValue(a)
        val pose = checkNotNull(landing.pose)
        assertEquals(natural, landing.size)
        assertNotEquals(entered.windows.getValue(a).pose!!.position, pose.position)
        assertTrue(pose.rotation.rotateVector(Vector3(0f, 1f, 0f)).z > .05f)
        val accepted = rig.commit(ShellDesktopCommand.Apply(preview.id))
        assertSame(preview.plan, accepted)
        assertEquals(landing, rig.transitions.applied!!.windows.getValue(a))
        assertTrue(rig.port.requested.isEmpty())
    }

    @Test fun canopyChainPreviewAndCommitMoveAllNeighboursWithoutAnyPixelResize() {
        val c=WindowId("canopy-chain-c")
        val rig=Rig(desktopFact(a,width=320,height=160),desktopFact(b,width=320,height=160),desktopFact(c,width=320,height=160))
        val members=listOf(ShellCanopyMember(a,-22.0,0.0,10.0,5.0),ShellCanopyMember(b,-11.0,0.0,10.0,5.0),
            ShellCanopyMember(c,0.0,0.0,10.0,5.0))
        rig.desktop.commit(0,ShellDesktopSnapshot(mode=ShellDesktopMode.CANOPY,topology=ShellDesktopTopology(canopy=members)))
        rig.port.committedSizes=rig.factsById.mapValues {(_,fact)->ShellContentSize(fact.sizing.width,fact.sizing.height)}
        val preview=rig.controller.request(ShellDesktopCommand.EditCanopyMember(c,-8.0,0.0)) as ShellCommandResult.Preview
        assertEquals(listOf(-28.0,-18.0,-8.0),preview.plan.topology.canopy.map {it.x})
        assertEquals(setOf(a,b,c),preview.plan.affected)
        assertTrue(preview.plan.windows.values.all {it.size==ShellContentSize(320,160)})
        rig.controller.request(ShellDesktopCommand.Apply(preview.id))
        repeat(5) {rig.transitions.tick(it.toLong())}
        assertEquals(preview.plan.topology.canopy,rig.desktop.state.value.canopy)
        assertTrue(rig.port.requested.isEmpty())
    }

    @Test fun blockedCanopyGoalCommitsTheRetainedLegalPreviewOnRelease() {
        val rig=Rig(desktopFact(a,width=320,height=160),desktopFact(b,width=320,height=160))
        val members=listOf(ShellCanopyMember(a,-38.0,0.0,10.0,5.0),ShellCanopyMember(b,-26.0,0.0,10.0,5.0))
        rig.desktop.commit(0,ShellDesktopSnapshot(mode=ShellDesktopMode.CANOPY,topology=ShellDesktopTopology(canopy=members)))
        val legal=rig.controller.request(ShellDesktopCommand.EditCanopyMember(b,-27.0,0.0)) as ShellCommandResult.Preview
        val blocked=rig.controller.request(ShellDesktopCommand.EditCanopyMember(b,-29.0,0.0)) as ShellCommandResult.Rejected
        assertEquals(ShellPlanRejection.NO_FEASIBLE_LAYOUT,blocked.reason)
        assertEquals(legal.id,rig.controller.pendingPreview!!.first)
        assertEquals(legal.plan,rig.controller.pendingPreview!!.second)
        assertEquals(members,rig.desktop.state.value.canopy)
        // Normal release commits the preview already shown, even when the latest goal was blocked.
        rig.port.committedSizes=rig.factsById.mapValues {(_,fact)->ShellContentSize(fact.sizing.width,fact.sizing.height)}
        assertTrue(rig.controller.request(ShellDesktopCommand.Apply(legal.id)) is ShellCommandResult.Accepted)
        repeat(4) {rig.transitions.tick(it.toLong())}
        assertNull(rig.controller.pendingPreview)
        assertEquals(legal.plan.topology.canopy,rig.desktop.state.value.canopy)
        assertEquals(-27.0,rig.desktop.state.value.canopy.first {it.id==b}.x,0.0)
        assertTrue(rig.port.requested.isEmpty())
    }

    @Test fun blockedCanopyDragCanResumeALegalPreviewBeforeReleaseWithoutCommittingTheOldOne() {
        val rig=Rig(desktopFact(a,width=320,height=160),desktopFact(b,width=320,height=160))
        val size = ShellContentSize(320, 160)
        val members=listOf(ShellCanopyMember(a,-38.0,0.0,10.0,5.0,contentSize=size),
            ShellCanopyMember(b,-26.0,0.0,10.0,5.0,contentSize=size))
        rig.desktop.commit(0,ShellDesktopSnapshot(mode=ShellDesktopMode.CANOPY,topology=ShellDesktopTopology(canopy=members)))
        rig.port.committedSizes=rig.factsById.mapValues {(_,fact)->ShellContentSize(fact.sizing.width,fact.sizing.height)}
        val first=rig.controller.request(ShellDesktopCommand.EditCanopyMember(b,-27.0,0.0)) as ShellCommandResult.Preview
        val blocked=rig.controller.request(ShellDesktopCommand.EditCanopyMember(b,-29.0,0.0)) as ShellCommandResult.Rejected
        assertEquals(ShellPlanRejection.NO_FEASIBLE_LAYOUT,blocked.reason)
        assertEquals(first.id,rig.controller.pendingPreview!!.first)
        assertEquals(members,rig.desktop.state.value.canopy)
        val recovered=rig.controller.request(ShellDesktopCommand.EditCanopyMember(b,-25.0,0.0)) as ShellCommandResult.Preview
        assertNotEquals(first.id,recovered.id)
        assertEquals(recovered.id,rig.controller.pendingPreview!!.first)
        assertTrue(rig.controller.request(ShellDesktopCommand.Apply(recovered.id)) is ShellCommandResult.Accepted)
        repeat(4) {rig.transitions.tick(it.toLong())}
        assertEquals(-25.0,rig.desktop.state.value.canopy.first {it.id==b}.x,0.0)
        assertEquals(members.first(),rig.desktop.state.value.canopy.first {it.id==a})
        assertTrue(rig.port.requested.isEmpty())
    }

    @Test fun canopyPreviewUsesTheReferenceRelationshipInsteadOfTheDragOrigin() {
        val rig=Rig(desktopFact(a,width=320,height=160),desktopFact(b,width=320,height=160))
        val first=ShellCanopyMember(a,0.0,0.0,10.0,5.0)
        val upper=ShellCanopyMember(b,20.0,10.0,10.0,5.0)
        rig.desktop.commit(0,ShellDesktopSnapshot(mode=ShellDesktopMode.CANOPY,
            topology=ShellDesktopTopology(canopy=listOf(first,upper))))
        val sample=ShellCanopyDragSample(mapOf(a to first,b to upper.copy(x=0.0)),mapOf(a to first))
        val preview=rig.controller.request(ShellDesktopCommand.EditCanopyMember(b,0.0,3.0,drag=sample)) as ShellCommandResult.Preview
        val moved=preview.plan.topology.canopy.first {it.id==a}
        assertEquals(0.0,moved.x,0.0);assertEquals(-2.0,moved.y,0.0)
        assertTrue(preview.plan.windows.values.all {it.size==ShellContentSize(320,160)})
    }

    @Test fun enteringTiledCentersTheFirstBodyAndConfirmationKeepsThePreviewReference() {
        val initial=ShellPose(Vector3(.6f,.2f,-1.8f),com.pico.spatial.core.math.EulerAngles(0f,35f,0f).toQuat())
        var viewerReference=initial
        val rig=Rig(desktopFact(a, accessoryRightM = .28),reference={viewerReference})
        val preview=rig.controller.request(ShellDesktopCommand.SwitchMode(ShellDesktopMode.TILED,listOf(a)))
            as ShellCommandResult.Preview
        assertEquals(initial,preview.plan.reference)
        val body=preview.plan.windows.getValue(a).pose!!
        assertEquals(0f,initial.relative(body).position.x,1e-5f)
        viewerReference=ShellPose(Vector3(-.5f,0f,-2.2f))
        rig.controller.request(ShellDesktopCommand.Apply(preview.id))
        rig.transitions.tick(0)
        assertEquals(initial,rig.transitions.applied!!.reference)
    }

    @Test fun creatingTiledCentersTheMiddleVisibleColumnInItsActualReadingOrder() {
        for (mode in listOf(ShellDesktopMode.FREEFORM, ShellDesktopMode.CANOPY)) {
            val rig = Rig(desktopFact(a, pose = ShellPose(Vector3(-1f, 0f, 0f))),
                desktopFact(b), desktopFact(c, pose = ShellPose(Vector3(1f, 0f, 0f))))
            val source = ShellDesktopSnapshot(mode = mode, selected = c)
            assertTrue(rig.desktop.commit(0, source))
            val preview = rig.controller.request(ShellDesktopCommand.SwitchMode(ShellDesktopMode.TILED, listOf(c, a, b)))
                as ShellCommandResult.Preview
            val plan = preview.plan
            assertEquals(listOf(a, b, c), plan.topology.orderedMembers())
            assertEquals(b, plan.topology.selected)
            assertEquals(0f, plan.reference.relative(plan.windows.getValue(b).pose!!).position.x, 1e-5f)
            assertTrue(plan.reference.relative(plan.windows.getValue(a).pose!!).position.x < 0f)
            assertTrue(plan.reference.relative(plan.windows.getValue(c).pose!!).position.x > 0f)

            assertTrue(rig.controller.request(ShellDesktopCommand.Apply(preview.id)) is ShellCommandResult.Accepted)
            repeat(plan.windows.size + 1) { rig.transitions.tick(it.toLong()) }
            assertEquals(b, rig.desktop.state.value.selected)
            assertEquals(plan.windows.getValue(b).pose, rig.transitions.applied!!.windows.getValue(b).pose)
        }
    }

    @Test fun fillingAnEmptyTiledRowCentersTheRightMiddleVisibleColumn() {
        val rig = Rig(desktopFact(a, pose = ShellPose(Vector3(-1f, 0f, 0f))),
            desktopFact(b), desktopFact(c, pose = ShellPose(Vector3(1f, 0f, 0f)), minimized = true))
        val empty = rig.controller.request(ShellDesktopCommand.SwitchMode(ShellDesktopMode.TILED)) as ShellCommandResult.Preview
        assertTrue(rig.controller.request(ShellDesktopCommand.Apply(empty.id)) is ShellCommandResult.Accepted)
        rig.transitions.tick(0)
        val row = rig.desktop.state.value.activeRow
        val joined = rig.controller.request(ShellDesktopCommand.Join(listOf(a, c, b), ShellDestination.Workspace(row)))
            as ShellCommandResult.Preview
        assertEquals(listOf(a, b, c), joined.plan.topology.orderedMembers())
        assertEquals(b, joined.plan.topology.selected)
        assertEquals(0f, joined.plan.reference.relative(joined.plan.windows.getValue(b).pose!!).position.x, 1e-5f)
        assertNull(joined.plan.windows.getValue(c).pose)
    }

    @Test fun jointSpanResizeCommitsWidthAndHeightInOneTransaction() {
        val rig = Rig(desktopFact(a, width = 480, height = 160), desktopFact(b, width = 480, height = 160))
        assertTrue(rig.desktop.commit(0, tiled(
            desktopRow(1, desktopColumn(1, desktopSlot(a, height = 10), width = 28), desktopColumn(2, desktopSlot(b, height = 8), width = 28)),
            active = 1, selected = a)))
        val preview = rig.controller.request(ShellDesktopCommand.ResizeMemberSpan(a, widthCells = 30, heightCells = 12))
            as ShellCommandResult.Preview
        val slots = preview.plan.topology.rows.single { it.columns.isNotEmpty() }.columns.map { it.slot }
        assertEquals(30, slots.first().widthCells)
        assertEquals(12, slots.first().heightCells)
        assertEquals(28, slots.last().widthCells)
        assertEquals(8, slots.last().heightCells)
        assertTrue(rig.controller.request(ShellDesktopCommand.Apply(preview.id)) is ShellCommandResult.Accepted)
        rig.transitions.tick(0)
        assertEquals("each changed member gets exactly one real request", 1, rig.port.requested.count { it.first == a })
    }

    @Test fun liveBendTuningIsAPurePreviewAndDoesNotRevealTheSelectedSideWindow() {
        val rig = Rig(desktopFact(a), desktopFact(b))
        assertTrue(rig.desktop.commit(0, tiled(desktopRow(1,
            desktopColumn(1, desktopSlot(a), width = 28),
            desktopColumn(2, desktopSlot(b), width = 28)), active = 1, selected = b)))
        val source = rig.desktop.state.value
        rig.transitions.adopt(committed(rig))
        val value = DesktopPreferences(verticalBendDegrees = 30f)
        val preview = rig.controller.request(ShellDesktopCommand.Configure(preferences = value))
            as ShellCommandResult.Preview
        assertEquals(value, preview.plan.preferences)
        assertEquals(0.0, preview.plan.topology.rows.single { it.columns.isNotEmpty() }.focusU, 0.0)
        assertEquals(source, rig.desktop.state.value)
        assertTrue(rig.port.requested.isEmpty())
        rig.controller.request(ShellDesktopCommand.Cancel)
        assertEquals(source, rig.desktop.state.value)
    }

    @Test fun jointSpanResizeRejectsASpanThatBreaksTheRowCapacity() {
        val rig = Rig(desktopFact(a), desktopFact(b))
        assertTrue(rig.desktop.commit(0, tiled(
            desktopRow(1, desktopColumn(1, desktopSlot(a, height = 10), width = 28), desktopColumn(2, desktopSlot(b, height = 10), width = 28)),
            active = 1, selected = a)))
        val result = rig.controller.request(ShellDesktopCommand.ResizeMemberSpan(a, widthCells = 30, heightCells = 24))
        assertEquals(ShellPlanRejection.NO_FEASIBLE_LAYOUT, (result as ShellCommandResult.Rejected).reason)
        assertEquals(10, rig.desktop.state.value.rows.single { it.columns.isNotEmpty() }.columns.first().slot.heightCells)
    }

    @Test fun creatingOneTaskWhileAlreadyFocusedDoesNotBecomeAModeNoOp() {
        val rig=Rig(desktopFact(a,width=320),desktopFact(b,width=320))
        val first=ShellTask(ShellTaskId(1),listOf(ShellTaskMember(a,0.0,0.0)))
        val second=ShellTask(ShellTaskId(2),listOf(ShellTaskMember(b,0.0,0.0)))
        assertTrue(rig.desktop.commit(0,focusTopology(first,second,active=first.id,selected=a)))
        assertEquals(ShellCommandResult.Unchanged,rig.controller.request(ShellDesktopCommand.SwitchMode(ShellDesktopMode.FOCUS,listOf(a,b))))
        val preview=rig.controller.request(ShellDesktopCommand.CreateTask(listOf(a,b))) as ShellCommandResult.Preview
        assertEquals(setOf(a,b),preview.plan.topology.tasks.single().members.map {it.id}.toSet())
        assertEquals(setOf(a,b),preview.plan.windows.filterValues {it.interactive && it.pose!=null}.keys)
        assertEquals(2,rig.desktop.state.value.tasks.size)
    }

    @Test fun mergingFreeAndManagedSelectionsKeepsTheExplicitDestinationTask() {
        val rig=Rig(desktopFact(a,width=320),desktopFact(b,width=320))
        val task=ShellTask(ShellTaskId(7),listOf(ShellTaskMember(a,0.0,0.0)))
        assertTrue(rig.desktop.commit(0,focusTopology(task,active=task.id,selected=a)))
        val preview=rig.controller.request(ShellDesktopCommand.MergeTask(listOf(a,b),task.id)) as ShellCommandResult.Preview
        assertEquals(task.id,preview.plan.topology.tasks.single().id)
        assertEquals(setOf(a,b),preview.plan.topology.membership.keys)
        assertEquals(setOf(a),rig.desktop.state.value.membership.keys)
        assertEquals(setOf(a,b),preview.plan.windows.filterValues {it.interactive}.keys)
    }

    @Test fun aLegalRealSizeProposalKeepsBothMembersAndTheOriginalFreePreferences() {
        val rig=Rig(desktopFact(a,width=1040,height=600),desktopFact(b,width=1040,height=600))
        assertTrue(rig.desktop.commit(0, ShellDesktopSnapshot(mode = ShellDesktopMode.FOCUS)))
        val preview=rig.controller.request(ShellDesktopCommand.CreateTask(listOf(a,b))) as ShellCommandResult.Preview
        assertEquals(setOf(a,b),preview.plan.topology.tasks.single().members.map {it.id}.toSet())
        for(id in listOf(a,b)) {
            val size=preview.plan.windows.getValue(id).size
            assertTrue(size.width in 200 until 1040)
            assertTrue(size.height in 100..600)
            assertEquals(1f,preview.plan.windows.getValue(id).pose!!.scale)
        }
        rig.controller.request(ShellDesktopCommand.Apply(preview.id))
        rig.transitions.tick(0);rig.transitions.tick(1)
        for(id in listOf(a,b)) {
            assertEquals(1040,rig.metadata.get(id,ShellMetadata.freeLayout)?.widthPx)
            assertEquals(600,rig.metadata.get(id,ShellMetadata.freeLayout)?.heightPx)
        }
    }

    @Test fun freeExitExpandsOnlyTheCurrentSetAndKeepsBackgroundMinimized() {
        val rig = Rig(desktopFact(a), desktopFact(b))
        val source = tiled(
            desktopRow(1, desktopColumn(1, desktopSlot(a), width = 30)),
            desktopRow(2, desktopColumn(2, desktopSlot(b), width = 30)),
            active = 1, selected = a)
        assertTrue(rig.desktop.commit(0, source))
        val result = rig.controller.request(ShellDesktopCommand.SwitchMode(ShellDesktopMode.FREEFORM)) as ShellCommandResult.Preview
        val plan = result.plan
        assertEquals(ShellDesktopMode.FREEFORM, plan.topology.mode)
        assertNotNull(plan.windows.getValue(a).pose)
        assertNull(plan.windows.getValue(b).pose)
        assertEquals(ShellDesktopMode.TILED, rig.desktop.state.value.mode)
        assertNull(rig.transitions.applied)
    }

    @Test fun exitingCanopyStartsWithSelectedWindowAtCurrentViewNotContainerPlane() {
        val eye = ShellPose(Vector3(2f, 1.8f, 1f), Quat(Vector3(0f, 1f, 0f), .8f))
        val far = ShellPose(Vector3(0f, 1.6f, -9f))
        val rig = Rig(desktopFact(a, pose = far), desktopFact(b, pose = far),
            desktopFact(c, minimized = true), viewerFrame = { eye })
        val source = ShellDesktopSnapshot(mode = ShellDesktopMode.CANOPY).withTopology(canopy = listOf(
            ShellCanopyMember(a, -20.0, 0.0, 10.0, 5.0),
            ShellCanopyMember(b, 0.0, 0.0, 10.0, 5.0),
            ShellCanopyMember(c, 0.0, 0.0, 10.0, 5.0, ShellCanopyWorkspace.SECOND)))
            .copy(selected = b)
        assertTrue(rig.desktop.commit(0, source))
        val plan = (rig.controller.request(ShellDesktopCommand.SwitchMode(ShellDesktopMode.FREEFORM))
            as ShellCommandResult.Preview).plan
        val expected = ModelWindowPlacement.position(eye.position, eye.rotation.rotateVector(Vector3(0f, 0f, -1f)))
        val first = plan.windows.getValue(b).pose!!
        assertEquals(expected.x, first.position.x, 1e-5f)
        assertEquals(expected.y, first.position.y, 1e-5f)
        assertEquals(expected.z, first.position.z, 1e-5f)
        assertNotEquals(first.position, plan.windows.getValue(a).pose!!.position)
        assertNull(plan.windows.getValue(c).pose)
        assertEquals(ShellDesktopMode.CANOPY, rig.desktop.state.value.mode)
    }

    @Test fun enteringManagementKeepsTheOriginalFreeSizePreference() {
        val rig = Rig(desktopFact(a, width = 520, height = 300))
        assertTrue(rig.desktop.commit(0, ShellDesktopSnapshot(mode = ShellDesktopMode.FREEFORM, selected = a)))
        val preview = rig.controller.request(ShellDesktopCommand.SwitchMode(ShellDesktopMode.TILED, listOf(a)))
            as ShellCommandResult.Preview
        rig.controller.request(ShellDesktopCommand.Apply(preview.id))
        rig.transitions.tick(0)
        val memory = rig.metadata.get(a, ShellMetadata.freeLayout)
        assertEquals(520, memory?.widthPx)
        assertEquals(300, memory?.heightPx)
    }

    @Test fun joiningStoresTheLiveFreeScaleEvenBeforeTheFirstPresentationMemory() {
        val fact = desktopFact(a).copy(freeReferenceDistance = 2.5f, freeDistanceScaleBase = 2f)
        val preferences = DesktopPreferences(trackSize = DesktopTrackSize.SMALL)
        val reference = preferences.centralReference(1.6f)
        for ((mode, factor) in listOf(ShellDesktopMode.CANOPY to 1f, ShellDesktopMode.TILED to .65f)) {
            val rig = Rig(fact, reference = { reference }, preferences = preferences)
            val joined = rig.commit(ShellDesktopCommand.SwitchMode(mode, listOf(a)))
            val memory = checkNotNull(rig.metadata.get(a, ShellMetadata.freeLayout))
            assertEquals(2.5f, memory.referenceDistance)
            assertEquals(2f, memory.baseScale, 0f)
            assertEquals(fact.pixelsPerMeter, memory.pixelsPerMeter, 0f)
            assertEquals(reference.scale * factor, joined.windows.getValue(a).pose!!.scale, 0f)
        }
    }

    @Test fun explicitMemberRemovalMovesTowardViewerInEitherEnvironment() {
        val prefs = DesktopPreferences()
        for(mode in listOf(ShellDesktopMode.CANOPY, ShellDesktopMode.TILED)) {
            val reference = prefs.forMode(mode).centralReference(1.6f)
            val original = desktopFact(a, width=240, height=160,
                pose=reference.compose(ShellPose(Vector3(.4f,.1f,0f))))
            val rig=Rig(original, reference={reference}, preferences=prefs)
            val entering=rig.controller.request(ShellDesktopCommand.SwitchMode(mode,listOf(a))) as ShellCommandResult.Preview
            assertTrue(rig.controller.request(ShellDesktopCommand.Apply(entering.id)) is ShellCommandResult.Accepted)
            repeat(4) { rig.transitions.tick(it.toLong()) }
            val actual=entering.plan.windows.getValue(a)
            val presented=original.copy(pose=actual.pose!!,sizing=original.sizing.copy(width=actual.size.width,height=actual.size.height))
            rig.factsById=mapOf(a to presented)
            rig.port.factsById=rig.factsById
            val leaving=(rig.controller.request(ShellDesktopCommand.Remove(listOf(a))) as ShellCommandResult.Preview).plan
            val eye=leaving.reference.compose(ShellPose(Vector3(0f,0f,leaving.preferences.distanceM/leaving.reference.scale))).position
            assertEquals(shellReleasePose(presented.pose,eye),leaving.windows.getValue(a).pose)
            assertTrue(leaving.topology.membership.isEmpty())
            assertEquals(mode,leaving.topology.mode)
        }
    }

    @Test fun removingOneMemberStillAppendsItAsFreeInTheSamePlan() {
        val rig = Rig(desktopFact(a), desktopFact(b))
        val row = desktopRow(1, desktopColumn(1, desktopSlot(a), width = 30), desktopColumn(2, desktopSlot(b), width = 30))
        assertTrue(rig.desktop.commit(0, tiled(row, active = 1, selected = a)))
        val plan = (rig.controller.request(ShellDesktopCommand.Remove(listOf(a))) as ShellCommandResult.Preview).plan
        assertEquals(ShellDesktopMode.TILED, plan.topology.mode)
        assertEquals(setOf(b), plan.topology.membership.keys)
        assertNotNull(plan.windows.getValue(a).pose)
        assertEquals(row.columns.last().slot, plan.topology.rows.single { it.columns.isNotEmpty() }.columns.single().slot)
        assertNotNull(plan.windows.getValue(b))
        assertEquals(setOf(a, b), rig.desktop.state.value.membership.keys)
    }

    @Test fun movingTheOnlyMemberToANewColumnKeepsTheWorkspace() {
        val rig = Rig(desktopFact(a))
        val row = desktopRow(1, desktopColumn(1, desktopSlot(a), width = 30))
        assertTrue(rig.desktop.commit(0, tiled(row, active = 1, selected = a)))
        val plan = (rig.controller.request(ShellDesktopCommand.Move(listOf(a),
            ShellDestination.Workspace(ShellWorkspaceId(1), index = 1))) as ShellCommandResult.Preview).plan
        assertEquals(ShellDesktopMode.TILED, plan.topology.mode)
        assertEquals(ShellWorkspaceId(1), plan.topology.rows.single { it.columns.isNotEmpty() }.id)
        assertEquals(setOf(a), plan.topology.membership.keys)
    }

    @Test fun insertingBetweenTwoColumnsShiftsOnlyTheDraggedColumnAndCommitsItsShownLanding() {
        val rig = Rig(desktopFact(a), desktopFact(b), desktopFact(c))
        val row = desktopRow(1,
            desktopColumn(1, desktopSlot(a, height = 12), width = 30),
            desktopColumn(2, desktopSlot(b, height = 8), width = 24),
            desktopColumn(3, desktopSlot(c, height = 10), width = 28))
        assertTrue(rig.desktop.commit(0, tiled(row, active = 1, selected = c)))
        val before = rig.desktop.state.value
        val source = committed(rig)
        rig.transitions.adopt(source)
        rig.port.committedSizes = source.windows.mapValues { it.value.size }
        val geometry = source.tiledGeometry!!.rows.getValue(row.id)
        val left = geometry.positions.getValue(a)
        val right = geometry.positions.getValue(b)
        val leftEdge = geometry.arcs[left] + geometry.bodyWidthsM[left] / 2
        val rightEdge = geometry.arcs[right] - geometry.bodyWidthsM[right] / 2
        val arc = (leftEdge + rightEdge) / 2
        val drop = ShellTiledDragTarget.resolve(source, c, row.id, arc - row.focusU, 0.0, null)
            as ShellDestination.Workspace
        val move = ShellDesktopCommand.Move(listOf(c), drop,
            keepViewport = true)

        val first = rig.controller.request(move, frameGestureOwner = c) as ShellCommandResult.Preview
        assertEquals(listOf(row.columns[0], row.columns[2], row.columns[1]), first.plan.topology.rows.single { it.columns.isNotEmpty() }.columns)
        assertEquals(source.windows.mapValues { it.value.size }, first.plan.windows.mapValues { it.value.size })
        assertEquals(before, rig.desktop.state.value)
        rig.controller.request(ShellDesktopCommand.Cancel)
        assertEquals(before, rig.desktop.state.value)

        val next = rig.controller.request(move, frameGestureOwner = c) as ShellCommandResult.Preview
        val outline = checkNotNull(shellDesktopLandingTarget(next.plan, c, 400f))
        assertTrue(rig.controller.request(ShellDesktopCommand.Apply(next.id)) is ShellCommandResult.Accepted)
        repeat(next.plan.windows.size + 1) { rig.transitions.tick(it.toLong()) }
        val applied = checkNotNull(rig.transitions.applied)
        assertEquals(listOf(a, c, b), applied.topology.orderedMembers())
        assertEquals(source.topology.membership, applied.topology.membership)
        assertEquals(row.id, applied.topology.activeRow)
        assertEquals(outline.pose, applied.windows.getValue(c).pose)
        assertTrue(rig.port.requested.isEmpty())
    }

    @Test fun movingAMemberToANewColumnKeepsItsEditedWidthAndHeight() {
        val rig = Rig(desktopFact(a))
        assertTrue(rig.desktop.commit(0, tiled(
            desktopRow(1, desktopColumn(1, desktopSlot(a, height = 12), width = 30)),
            active = 1, selected = a)))
        val plan = (rig.controller.request(ShellDesktopCommand.Move(listOf(a),
            ShellDestination.Workspace(ShellWorkspaceId(1), index = 1))) as ShellCommandResult.Preview).plan
        val column = plan.topology.rows.single { it.columns.isNotEmpty() }.columns.single()
        assertEquals(30, column.slot.widthCells)
        assertEquals(12, column.slot.heightCells)
    }

    @Test fun stalePreviewIsRejectedWithoutPublishingItsTopology() {
        val rig = Rig(desktopFact(a), desktopFact(b))
        val source = tiled(
            desktopRow(1, desktopColumn(1, desktopSlot(a), width = 30)),
            desktopRow(2, desktopColumn(2, desktopSlot(b), width = 30)),
            active = 1, selected = a)
        assertTrue(rig.desktop.commit(0, source))
        val preview = rig.controller.request(ShellDesktopCommand.SwitchMode(ShellDesktopMode.FREEFORM)) as ShellCommandResult.Preview
        rig.desktop.remove(b)
        val applied = rig.controller.request(ShellDesktopCommand.Apply(preview.id)) as ShellCommandResult.Rejected
        assertEquals(ShellPlanRejection.STALE_REVISION, applied.reason)
        assertEquals(ShellDesktopMode.TILED, rig.desktop.state.value.mode)
        assertNull(rig.transitions.applied)
    }

    @Test fun restoringAFreeWindowPresentsItsSavedPose() {
        val rig = Rig(desktopFact(a, minimized = true))
        assertTrue(rig.desktop.commit(0, ShellDesktopSnapshot(mode = ShellDesktopMode.FREEFORM, selected = a)))
        assertTrue(rig.controller.request(ShellDesktopCommand.Restore(a)) is ShellCommandResult.Accepted)
        rig.transitions.tick(0)
        val applied = rig.transitions.applied
        assertNotNull(applied)
        assertNotNull(applied!!.windows.getValue(a).pose)
        assertEquals(ShellDesktopMode.FREEFORM, rig.desktop.state.value.mode)
    }

    @Test fun explicitRestoreRecallsBothVisibleAndMinimizedFreeWindows() {
        for (minimized in listOf(false, true)) {
            val fact = desktopFact(a, minimized = minimized)
            val recalled = fact.pose.copy(position = Vector3(0f, 0f, -2f))
            val rig = Rig(fact, recallPose = { recalled })

            val result = rig.controller.request(ShellDesktopCommand.Restore(a)) as ShellCommandResult.Accepted
            val plan = result.plan!!
            assertEquals(a, plan.recalledWindow)
            assertEquals(recalled, plan.windows.getValue(a).pose)
            assertEquals(ShellContentSize(fact.sizing.width, fact.sizing.height), plan.windows.getValue(a).size)
            assertTrue(plan.topology.membership.isEmpty())
        }
    }

    @Test fun showingWithoutRelocationPreservesTheExistingFocusPath() {
        val visible = desktopFact(a)
        val blocked = visible.copy(modal = true)
        val recall: (ShellWindowFacts) -> ShellPose? = { it.pose.copy(position = Vector3(0f, 0f, -2f)) }
        assertEquals(ShellCommandResult.Unchanged, Rig(visible).controller.request(ShellDesktopCommand.Restore(a)))
        assertEquals(ShellCommandResult.Unchanged,
            Rig(visible, recallPose = recall).controller.request(ShellDesktopCommand.Restore(a, recall = false)))
        assertEquals(ShellCommandResult.Unchanged,
            Rig(blocked, recallPose = recall).controller.request(ShellDesktopCommand.Restore(a)))
    }

    @Test fun minimizingAFreeWindowOnlyHidesThatWindow() {
        val rig = Rig(desktopFact(a))
        assertTrue(rig.desktop.commit(0, ShellDesktopSnapshot(mode = ShellDesktopMode.FREEFORM, selected = a)))
        assertTrue(rig.controller.request(ShellDesktopCommand.Minimize(a)) is ShellCommandResult.Accepted)
        rig.transitions.tick(0)
        assertNull(rig.transitions.applied!!.windows.getValue(a).pose)
    }

    @Test fun rotatingOneWorkspaceDoesNotMoveAnother() {
        val rig = Rig(desktopFact(a), desktopFact(b), desktopFact(c))
        assertTrue(rig.desktop.commit(0, tiled(
            desktopRow(1, desktopColumn(1, desktopSlot(a), width = 28), desktopColumn(2, desktopSlot(b), width = 28)),
            desktopRow(2, desktopColumn(1, desktopSlot(c), width = 28)),
            active = 1, selected = a)))
        assertTrue(rig.controller.request(ShellDesktopCommand.Navigate(DesktopAction.NEXT_WINDOW)) is ShellCommandResult.Accepted)
        rig.transitions.tick(0)
        rig.transitions.tick(0)
        rig.transitions.tick(0)
        val plan = rig.transitions.applied!!
        val first = plan.topology.rows.first { it.id.raw == 1L }
        val second = plan.topology.rows.first { it.id.raw == 2L }
        assertTrue("the active row focus moved", first.focusU > 0.0)
        assertEquals("the other workspace keeps its focus", 0.0, second.focusU, 0.0)
        val cWindow = plan.windows.getValue(c)
        assertNull("the row below has only a boundary hint", cWindow.pose)
        assertEquals(0f, cWindow.visibility, 0f)
        assertNull(cWindow.edgeFade)
        assertEquals(listOf(-1), shellRowHints(plan).map { it.relativeRow })
    }

    @Test fun switchingToAnEmptyTrackKeepsAllThreeTracksAndStopsAtTheirBoundaries() {
        val rig = Rig(desktopFact(a))
        val row = desktopRow(2, desktopColumn(1, desktopSlot(a), width = 30))
        assertTrue(rig.desktop.commit(0, tiled(row, active = 2, selected = a)))
        val previous = ShellDesktopCommand.Navigate(DesktopAction.PREVIOUS_CONTEXT)
        val next = ShellDesktopCommand.Navigate(DesktopAction.NEXT_CONTEXT)
        val out = rig.controller.request(previous) as ShellCommandResult.Accepted
        val outPlan = checkNotNull(out.plan)
        assertEquals(ShellWorkspaceId.tracks, outPlan.topology.rows.map { it.id })
        assertEquals(ShellWorkspaceId(1), outPlan.topology.activeRow)
        assertTrue(outPlan.topology.rows.first().columns.isEmpty())
        assertNull(outPlan.windows.getValue(a).pose)
        repeat(3) { rig.transitions.tick(it.toLong()) }
        assertEquals(ShellCommandResult.Unchanged, rig.controller.request(previous))

        val back = rig.controller.request(next) as ShellCommandResult.Accepted
        assertEquals(row.id, back.plan?.topology?.activeRow)
        assertEquals(a, back.plan?.topology?.selected)
        repeat(3) { rig.transitions.tick(it.toLong()) }
        val bottom = rig.controller.request(next) as ShellCommandResult.Accepted
        assertEquals(ShellWorkspaceId(3), bottom.plan?.topology?.activeRow)
        repeat(3) { rig.transitions.tick(it.toLong()) }
        assertEquals(ShellCommandResult.Unchanged, rig.controller.request(next))
        assertEquals(ShellWorkspaceId.tracks, rig.desktop.state.value.rows.map { it.id })
    }

    @Test fun switchingBetweenTwoVisibleRowsKeepsCommittedSizes() {
        val rig = Rig(desktopFact(a), desktopFact(b))
        val first = desktopRow(1, desktopColumn(1, desktopSlot(a), width = 30))
        val second = desktopRow(2, desktopColumn(2, desktopSlot(b), width = 30))
        assertTrue(rig.desktop.commit(0, tiled(first, second, active = 1, selected = a)))
        val before = rig.controller.request(ShellDesktopCommand.Navigate(DesktopAction.NEXT_CONTEXT))
            as ShellCommandResult.Accepted
        val plan = checkNotNull(before.plan)
        assertEquals(second.id, plan.topology.activeRow)
        assertEquals(plan.windows.getValue(a).size, plan.windows.getValue(b).size)
        assertNotNull(plan.windows.getValue(a).pose)
        assertNotNull(plan.windows.getValue(b).pose)
    }

    @Test fun savedRowsPastTrackThreeJoinItsEndInSavedOrder() {
        val rig = Rig(desktopFact(a), desktopFact(b), desktopFact(c))
        assertTrue(rig.metadata.commit(0, listOf(
            WindowMetadataMutation.Put(a, ShellMetadata.tiledLayout, ShellTiledLayoutMemory(10, 2, 1, 0, 28, 10)),
            WindowMetadataMutation.Put(b, ShellMetadata.tiledLayout, ShellTiledLayoutMemory(20, 0, 2, 0, 28, 10)),
            WindowMetadataMutation.Put(c, ShellMetadata.tiledLayout, ShellTiledLayoutMemory(30, 6, 1, 0, 24, 12)))))
        assertTrue(rig.desktop.commit(0, focusTopology(
            desktopTask(1, desktopTaskMember(a), desktopTaskMember(b), desktopTaskMember(c)),
            active = ShellTaskId(1), selected = a)))
        val preview = rig.controller.request(ShellDesktopCommand.SwitchMode(ShellDesktopMode.TILED, listOf(a,b,c)))
            as ShellCommandResult.Preview
        val rows = preview.plan.topology.rows
        assertEquals(ShellWorkspaceId.tracks, rows.map { it.id })
        assertEquals(listOf(b), rows.first().columns.map { it.slot.id })
        assertTrue(rows[1].columns.isEmpty())
        assertEquals(listOf(a,c), rows.last().columns.map { it.slot.id })
        assertEquals(listOf(28,24), rows.last().columns.map { it.slot.widthCells })
        assertEquals(ShellWorkspaceId(3), preview.plan.topology.activeRow)
    }

    @Test fun restoredWindowsWithTheSameColumnMemoryGetIndependentColumnsAndSizes() {
        val rig = Rig(desktopFact(a, width = 320), desktopFact(b, width = 576))
        assertTrue(rig.metadata.commit(0, listOf(
            WindowMetadataMutation.Put(a, ShellMetadata.tiledLayout,
                ShellTiledLayoutMemory(10, 0, 30, 0, 20, 10)),
            WindowMetadataMutation.Put(b, ShellMetadata.tiledLayout,
                ShellTiledLayoutMemory(10, 0, 30, 0, 36, 12)))))
        val preview = rig.controller.request(ShellDesktopCommand.SwitchMode(ShellDesktopMode.TILED, listOf(a, b)))
            as ShellCommandResult.Preview
        val columns = preview.plan.topology.rows.single { it.columns.isNotEmpty() }.columns
        assertEquals(listOf(a, b), columns.map { it.slot.id })
        assertNotEquals(columns[0].id, columns[1].id)
        assertEquals(listOf(20, 36), columns.map { it.slot.widthCells })
        assertEquals(listOf(10, 12), columns.map { it.slot.heightCells })
    }

    @Test fun joiningBetweenWindowsKeepsTheReadingWindowAndPushesTheOutsideWindow() {
        val rig=Rig(desktopFact(a),desktopFact(b),desktopFact(c))
        val row=desktopRow(1,desktopColumn(1,desktopSlot(a),width=28),desktopColumn(2,desktopSlot(b),width=28))
        assertTrue(rig.desktop.commit(0,tiled(row,active=1,selected=a)))
        val applied = committed(rig)
        rig.transitions.adopt(applied)
        val source=rig.desktop.state.value
        val preview=rig.controller.request(ShellDesktopCommand.Join(listOf(c),
            ShellDestination.Workspace(row.id,index=1))) as ShellCommandResult.Preview
        val geometry=preview.plan.tiledGeometry!!.rows.getValue(row.id)
        assertEquals(geometry.arcs[geometry.positions.getValue(a)],preview.plan.topology.rows.single { it.columns.isNotEmpty() }.focusU,1e-9)
        assertEquals(applied.windows.getValue(a).pose, preview.plan.windows.getValue(a).pose)
        assertTrue(preview.plan.windows.getValue(b).pose!!.position.x > applied.windows.getValue(b).pose!!.position.x)
        assertEquals(source,rig.desktop.state.value)
        assertTrue(rig.controller.request(ShellDesktopCommand.Apply(preview.id)) is ShellCommandResult.Accepted)
        repeat(preview.plan.windows.size+1) {rig.transitions.tick(it.toLong())}
        assertEquals(preview.plan.topology.rows.single { it.columns.isNotEmpty() }.focusU,rig.desktop.state.value.rows.single { it.columns.isNotEmpty() }.focusU,0.0)
    }

    @Test fun joiningWithoutATrackUsesTheCurrentTrack() {
        val rig = Rig(desktopFact(a), desktopFact(b), desktopFact(c))
        val first = desktopRow(1, desktopColumn(1, desktopSlot(a), width = 30))
        val second = desktopRow(2, desktopColumn(2, desktopSlot(b), width = 30))
        assertTrue(rig.desktop.commit(0, tiled(first, second, active = 1, selected = a)))
        val preview = rig.controller.request(ShellDesktopCommand.Join(listOf(c),
            ShellDestination.Workspace(null))) as ShellCommandResult.Preview
        val rows = preview.plan.topology.rows
        assertEquals(ShellWorkspaceId.tracks, rows.map { it.id })
        assertEquals(first.id, preview.plan.topology.activeRow)
        assertEquals(listOf(a,c), rows.first().columns.map { it.slot.id })
    }

    @Test fun joiningAFreeWindowIntoAnEmptyWorkspaceAddsItsFirstColumn() {
        val rig = Rig(desktopFact(a), desktopFact(b))
        val row = desktopRow(2, desktopColumn(1, desktopSlot(a), width = 30))
        assertTrue(rig.desktop.commit(0, tiled(row, active = 2, selected = a)))
        rig.controller.request(ShellDesktopCommand.Navigate(DesktopAction.PREVIOUS_CONTEXT))
        rig.transitions.tick(0)
        val empty = rig.desktop.state.value.activeRow!!
        val joined = rig.controller.request(ShellDesktopCommand.Join(listOf(b),
            ShellDestination.Workspace(empty))) as ShellCommandResult.Preview
        val plan = joined.plan
        val target = plan.topology.rows.first { it.id == empty }
        assertEquals(listOf(b), target.columns.map { it.slot.id })
        assertEquals(ShellWorkspaceId.tracks, plan.topology.rows.map { it.id })
        assertEquals(empty, plan.topology.activeRow)
    }

    @Test fun normalSelectionOfAVisibleUpperRowKeepsAllViewportPositions() {
        val rig = Rig(desktopFact(a), desktopFact(b), desktopFact(c))
        val upper = desktopRow(1, desktopColumn(1, desktopSlot(a), width = 28),
            desktopColumn(2, desktopSlot(b), width = 28))
        val active = desktopRow(2, desktopColumn(3, desktopSlot(c), width = 28))
        assertTrue(rig.desktop.commit(0, tiled(upper, active, active = 2, selected = c)))
        val before = rig.desktop.state.value
        val outcome = rig.controller.request(ShellDesktopCommand.Select(b)) as ShellCommandResult.Accepted
        assertNull("selection submits no pose or size transaction", outcome.plan)
        assertEquals(active.id, rig.desktop.state.value.activeRow)
        assertEquals(b, rig.desktop.state.value.selected)
        assertSame(before.topology, rig.desktop.state.value.topology)
    }

    @Test fun selectingAnotherTiledMemberOnlyChangesSelection() {
        val rig = Rig(desktopFact(a), desktopFact(b))
        assertTrue(rig.desktop.commit(0, tiled(
            desktopRow(1, desktopColumn(1, desktopSlot(a), width = 28), desktopColumn(2, desktopSlot(b), width = 30)),
            active = 1, selected = a)))
        val before = rig.desktop.state.value
        val outcome = rig.controller.request(ShellDesktopCommand.Select(b)) as ShellCommandResult.Accepted
        assertNull(outcome.plan)
        assertEquals(b, rig.desktop.state.value.selected)
        assertSame("rotation, order and integer sizes stay unchanged", before.topology, rig.desktop.state.value.topology)
    }

    @Test fun rotationKeepsTheCentralReference() {
        val initial = ShellPose(Vector3(.6f, .2f, -1.8f))
        var viewer = initial
        val rig = Rig(desktopFact(a), desktopFact(b), reference = { viewer })
        assertTrue(rig.desktop.commit(0, tiled(
            desktopRow(1, desktopColumn(1, desktopSlot(a), width = 28), desktopColumn(2, desktopSlot(b), width = 28)),
            active = 1, selected = a)))
        assertTrue(rig.controller.request(ShellDesktopCommand.Navigate(DesktopAction.NEXT_WINDOW)) is ShellCommandResult.Accepted)
        rig.transitions.tick(0)
        rig.transitions.tick(0)
        assertEquals(initial, rig.transitions.applied!!.reference)
    }

    @Test fun configureProducesAPreviewWithoutPublishing() {
        val rig = Rig(desktopFact(a))
        val row = desktopRow(1, desktopColumn(1, desktopSlot(a), width = 30))
        assertTrue(rig.desktop.commit(0, tiled(row, active = 1, selected = a)))
        val preview = rig.controller.request(ShellDesktopCommand.Configure()) as ShellCommandResult.Preview
        assertEquals(ShellDesktopMode.TILED, preview.plan.topology.mode)
        assertEquals(ShellDesktopMode.TILED, rig.desktop.state.value.mode)
        assertNull(rig.transitions.applied)
    }

    @Test fun selectingAFreeWindowIsAStateOnlyCommand() {
        val rig = Rig(desktopFact(a))
        assertEquals(ShellCommandResult.Accepted(1), rig.controller.request(ShellDesktopCommand.Select(a)))
        assertEquals(a, rig.desktop.state.value.selected)
        assertNull(rig.transitions.applied)
    }

    @Test fun focusWindowKeysPublishSelectionWithoutFactsOrALayout() {
        val rig = Rig(desktopFact(a), desktopFact(b))
        assertTrue(rig.desktop.commit(0, focusTopology(desktopTask(1, desktopTaskMember(a), desktopTaskMember(b)),
            active = ShellTaskId(1), selected = a)))
        val revision = rig.desktop.state.value.revision
        assertEquals(ShellCommandResult.Accepted(1), rig.controller.request(ShellDesktopCommand.Navigate(DesktopAction.NEXT_WINDOW)))
        assertEquals(b, rig.desktop.state.value.selected)
        assertEquals(revision + 1, rig.desktop.state.value.revision)
        assertEquals(0, rig.factReads)
        assertNull(rig.transitions.applied)
        assertEquals(ShellCommandResult.Unchanged, rig.controller.request(ShellDesktopCommand.Navigate(DesktopAction.NEXT_WINDOW)))
    }

    @Test fun switchingTheFocusTaskPublishesAPlanNotOnlyState() {
        val rig = Rig(desktopFact(a), desktopFact(b))
        assertTrue(rig.desktop.commit(0, focusTopology(
            desktopTask(1, desktopTaskMember(a)),
            desktopTask(2, desktopTaskMember(b)),
            active = ShellTaskId(1), selected = a)))
        assertTrue(rig.controller.request(ShellDesktopCommand.Navigate(DesktopAction.NEXT_CONTEXT)) is ShellCommandResult.Accepted)
        rig.transitions.tick(0)
        val applied = rig.transitions.applied!!
        assertEquals(ShellTaskId(2), rig.desktop.state.value.activeTask)
        assertNotNull(applied.windows.getValue(b).pose)
        assertNull(applied.windows.getValue(a).pose)
    }

    @Test fun stateCommandsAreBusyWhileRealContentPrepares() {
        val rig = Rig(desktopFact(a))
        rig.port.prepared = false
        assertTrue(rig.desktop.commit(0, tiled(desktopRow(1, desktopColumn(1, desktopSlot(a), width = 30)), active = 1, selected = a)))
        val preview = rig.controller.request(ShellDesktopCommand.Configure()) as ShellCommandResult.Preview
        assertTrue(rig.controller.request(ShellDesktopCommand.Apply(preview.id)) is ShellCommandResult.Accepted)
        rig.transitions.tick(0)
        assertEquals(ShellTransitionPhase.PREPARING_CONTENT, rig.transitions.phase)
        val revision = rig.desktop.state.value.revision
        assertEquals(ShellPlanRejection.BUSY, (rig.controller.request(ShellDesktopCommand.Select(a)) as ShellCommandResult.Rejected).reason)
        assertEquals(revision, rig.desktop.state.value.revision)
        assertEquals(ShellCommandResult.Unchanged, rig.controller.request(ShellDesktopCommand.Cancel))
    }

    @Test fun freeformFocusEntryCreatesOneExplicitTask() {
        val rig = Rig(desktopFact(a), desktopFact(b))
        assertTrue(rig.desktop.commit(0, ShellDesktopSnapshot(mode = ShellDesktopMode.FREEFORM, selected = a)))
        val preview = rig.controller.request(ShellDesktopCommand.SwitchMode(ShellDesktopMode.FOCUS, listOf(a, b)))
            as ShellCommandResult.Preview
        val topology = preview.plan.topology
        assertEquals(ShellDesktopMode.FOCUS, topology.mode)
        assertEquals(1, topology.tasks.size)
        assertEquals(setOf(a, b), topology.membership.keys)
        assertEquals(ShellDesktopMode.FREEFORM, rig.desktop.state.value.mode)
    }

    @Test fun freeformCanopyEntryRejectsTheWholeSelectionWhenItCannotFitOnOnePage() {
        // Each natural body occupies 40 × 20 cells. Neither axis can fit the pair on a 76 × 32 page.
        fun member(id: WindowId) = desktopFact(id, width = 960, height = 480, ppm = 300f)
        val rig = Rig(member(a), member(b))
        rig.controller.request(ShellDesktopCommand.Select(a))
        val source = rig.desktop.state.value
        val result = rig.controller.request(ShellDesktopCommand.SwitchMode(ShellDesktopMode.CANOPY, listOf(a, b)))
        assertEquals(ShellCommandResult.Rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, listOf(a, b)), result)
        assertSame(source, rig.desktop.state.value)
        assertNull(rig.controller.pendingPreview)
        assertNull(rig.transitions.applied)
        assertTrue(rig.port.requested.isEmpty())
    }

    @Test fun tiledFocusRestoresTheRememberedContentSizeThroughARealResize() {
        val rig = Rig(desktopFact(a))
        assertTrue(rig.metadata.commit(0, listOf(WindowMetadataMutation.Put(a, ShellMetadata.focusLayout,
            ShellFocusLayoutMemory(1, 0, 0.0, 0.0, 640, 320)))))
        assertTrue(rig.desktop.commit(0, tiled(desktopRow(1, desktopColumn(1, desktopSlot(a), width = 30)), active = 1, selected = a)))
        val preview = rig.controller.request(ShellDesktopCommand.SwitchMode(ShellDesktopMode.FOCUS, listOf(a))) as ShellCommandResult.Preview
        assertEquals(ShellContentSize(640, 320), preview.plan.windows.getValue(a).size)
        assertTrue(rig.controller.request(ShellDesktopCommand.Apply(preview.id)) is ShellCommandResult.Accepted)
        rig.transitions.tick(0)
        assertEquals(ShellContentSize(640, 320), rig.port.requested.last().second)
        assertEquals(ShellContentSize(640, 320), rig.transitions.applied!!.windows.getValue(a).size)
    }

    @Test fun restoringAManagedBackgroundMemberBringsItBackWithoutResizing() {
        val rig = Rig(desktopFact(a), desktopFact(b))
        assertTrue(rig.desktop.commit(0, tiled(
            desktopRow(1, desktopColumn(1, desktopSlot(a), width = 30)),
            desktopRow(2, desktopColumn(2, desktopSlot(b), width = 30)),
            active = 1, selected = a)))
        assertTrue(rig.controller.request(ShellDesktopCommand.Restore(b)) is ShellCommandResult.Accepted)
        rig.transitions.tick(0)
        rig.transitions.tick(0)
        rig.transitions.tick(0)
        val applied = rig.transitions.applied!!
        assertEquals(ShellWorkspaceId(2), rig.desktop.state.value.activeRow)
        assertEquals(b, rig.desktop.state.value.selected)
        assertNotNull(applied.windows.getValue(b).pose)
        assertNull(rig.metadata.get(b, ShellMetadata.windowOptions))
    }

    @Test fun minimizingATiledMemberKeepsItsSlotWithoutRevivingTheBody() {
        val rig = Rig(desktopFact(a), desktopFact(b))
        assertTrue(rig.desktop.commit(0, tiled(
            desktopRow(1, desktopColumn(1, desktopSlot(a), width = 30), desktopColumn(2, desktopSlot(b), width = 30)),
            active = 1, selected = a)))
        assertTrue(rig.controller.request(ShellDesktopCommand.Minimize(b)) is ShellCommandResult.Accepted)
        rig.transitions.tick(0)
        val applied = rig.transitions.applied!!
        assertEquals(setOf(a, b), applied.topology.membership.keys)
        assertNull(applied.windows.getValue(b).pose)
        assertTrue(b in applied.affected)
        assertEquals(true, rig.metadata.get(b, ShellMetadata.windowOptions)?.minimized)
    }

    private fun focusRig(): Rig {
        val rig = Rig(desktopFact(a, width = 240), desktopFact(b, width = 240))
        assertTrue(rig.desktop.commit(0, focusTopology(
            desktopTask(1, desktopTaskMember(a, -.45, 0.0), desktopTaskMember(b, .45, 0.0)),
            active = ShellTaskId(1), selected = a)))
        return rig
    }

    private fun nonOverlapping(first: ShellRect, second: ShellRect) =
        first.right <= second.left + 1e-9 || second.right <= first.left + 1e-9 ||
            first.top <= second.bottom + 1e-9 || second.top <= first.bottom + 1e-9

    @Test fun movingTheActiveFocusMemberPreviewsTheUserTargetWithoutPublishing() {
        val rig = focusRig()
        val revision = rig.desktop.state.value.revision
        val preview = rig.controller.request(ShellDesktopCommand.MoveFocusMember(a, -.6, .2))
            as ShellCommandResult.Preview
        val members = preview.plan.topology.tasks.single().members
        assertEquals(-.6, members.first { it.id == a }.xM, 1e-9)
        assertEquals(.2, members.first { it.id == a }.yM, 1e-9)
        assertEquals(.45, members.first { it.id == b }.xM, 1e-9)
        assertEquals(-.6, preview.plan.windows.getValue(a).pose!!.position.x.toDouble(), 1e-6)
        assertEquals(revision, rig.desktop.state.value.revision)
        assertEquals(-.45, rig.desktop.state.value.tasks.single().members.first().xM, 1e-9)
        assertNull(rig.transitions.applied)
    }

    @Test fun movingAnActiveFocusMemberOverANeighbourMakesRoomInTheSamePlan() {
        val rig = focusRig()
        val preview = rig.controller.request(ShellDesktopCommand.MoveFocusMember(a, .45, 0.0))
            as ShellCommandResult.Preview
        val members = preview.plan.topology.tasks.single().members
        assertEquals(.45, members.first { it.id == a }.xM, 1e-9)
        assertTrue(members.first { it.id == b }.xM != .45)
        assertTrue(nonOverlapping(preview.plan.windows.getValue(a).rect, preview.plan.windows.getValue(b).rect))
        assertEquals(setOf(a, b), preview.plan.topology.membership.keys)
    }

    @Test fun focusMovesRejectBackgroundMembersAndUnusableTargets() {
        val rig = Rig(desktopFact(a, width = 240, height = 160, minWidth = 240, maxWidth = 240),
            desktopFact(b, width = 240))
        val source = focusTopology(
            desktopTask(1, desktopTaskMember(a, -.45, 0.0)),
            desktopTask(2, desktopTaskMember(b, .0, 0.0)),
            active = ShellTaskId(1), selected = a)
        assertTrue(rig.desktop.commit(0, source))
        val revision = rig.desktop.state.value.revision
        fun reason(command: ShellDesktopCommand) =
            (rig.controller.request(command) as ShellCommandResult.Rejected).reason
        assertEquals(ShellPlanRejection.INVALID_CONSTRAINTS, reason(ShellDesktopCommand.MoveFocusMember(a, Double.NaN, 0.0)))
        assertEquals(ShellPlanRejection.NO_FEASIBLE_LAYOUT, reason(ShellDesktopCommand.MoveFocusMember(a, 4.0, 0.0)))
        assertEquals(ShellPlanRejection.INVALID_CONSTRAINTS, reason(ShellDesktopCommand.MoveFocusMember(b, 0.0, 0.0)))
        assertEquals(ShellPlanRejection.UNKNOWN_WINDOW, reason(ShellDesktopCommand.MoveFocusMember(WindowId("win-x"), 0.0, 0.0)))
        assertEquals(revision, rig.desktop.state.value.revision)
        assertEquals(source.topology, rig.desktop.state.value.topology)
        assertNull(rig.transitions.applied)
        assertTrue(rig.port.requested.isEmpty())
    }

    @Test fun focusEditsAreRejectedOutsideFocusMode() {
        val rig = Rig(desktopFact(a))
        assertTrue(rig.desktop.commit(0, tiled(desktopRow(1, desktopColumn(1, desktopSlot(a), width = 30)),
            active = 1, selected = a)))
        val mode = rig.desktop.state.value
        assertEquals(ShellPlanRejection.INVALID_CONSTRAINTS,
            (rig.controller.request(ShellDesktopCommand.MoveFocusMember(a, .0, .0)) as ShellCommandResult.Rejected).reason)
        assertEquals(mode, rig.desktop.state.value)
    }

    @Test fun selectingAnActiveFocusMemberDoesNotRearrangeIt() {
        val rig = Rig(desktopFact(a, width = 240), desktopFact(b, width = 240))
        assertTrue(rig.desktop.commit(0, focusTopology(
            desktopTask(1, desktopTaskMember(a, 0.0, 0.0), desktopTaskMember(b, 0.0, 0.0)),
            active = ShellTaskId(1), selected = a)))
        val topology = rig.desktop.state.value.topology
        assertEquals(ShellCommandResult.Accepted(1), rig.controller.request(ShellDesktopCommand.Select(b)))
        assertEquals(b, rig.desktop.state.value.selected)
        assertSame(topology, rig.desktop.state.value.topology)
        assertEquals(0, rig.factReads)
        assertNull(rig.transitions.applied)
    }

    @Test fun zeroSelectionCreatesBothKindsOfManagedContainerWithoutChoosingTheFocusedFreeWindow() {
        for (mode in listOf(ShellDesktopMode.TILED, ShellDesktopMode.FOCUS)) {
            val rig = Rig(desktopFact(a))
            assertTrue(rig.desktop.commit(0, ShellDesktopSnapshot(selected = a)))
            val preview = rig.controller.request(ShellDesktopCommand.SwitchMode(mode, emptyList())) as ShellCommandResult.Preview
            assertEquals(mode, preview.plan.topology.mode)
            assertTrue(preview.plan.topology.membership.isEmpty())
            assertTrue(preview.plan.windows.isEmpty())
            assertTrue(rig.controller.request(ShellDesktopCommand.Apply(preview.id)) is ShellCommandResult.Accepted)
            rig.transitions.tick(0)
            assertEquals(mode, rig.desktop.state.value.mode)
            assertTrue(rig.desktop.state.value.membership.isEmpty())
        }
    }

    @Test fun replacingTheSameModeChangesMembershipAndCanEmptyIt() {
        val rig = Rig(desktopFact(a), desktopFact(b), desktopFact(c))
        val mode = ShellDesktopMode.TILED
        rig.commit(ShellDesktopCommand.SwitchMode(mode, listOf(a, b)))
        rig.controller.request(ShellDesktopCommand.Select(a))
        val preview = rig.controller.request(ShellDesktopCommand.SwitchMode(mode, listOf(b, c))) as ShellCommandResult.Preview
        assertEquals(setOf(a, b), rig.desktop.state.value.membership.keys)
        assertEquals(setOf(b, c), preview.plan.topology.membership.keys)
        assertEquals(b, preview.plan.topology.selected)
        assertTrue(preview.plan.windows.getValue(a).interactive)
        assertEquals(ShellContentSize(480, 160), preview.plan.windows.getValue(a).size)
        rig.commit(ShellDesktopCommand.Apply(preview.id))
        assertEquals(setOf(b, c), rig.desktop.state.value.membership.keys)

        val empty = rig.commit(ShellDesktopCommand.SwitchMode(mode, emptyList()))
        val state = rig.desktop.state.value
        assertEquals(mode, state.mode)
        assertTrue(state.membership.isEmpty())
        assertNull(state.selected)
        assertEquals(ShellWorkspaceId.tracks, state.rows.map { it.id })
        for (id in listOf(b, c)) {
            assertTrue(empty.windows.getValue(id).interactive)
            assertEquals(ShellContentSize(480, 160), empty.windows.getValue(id).size)
        }
    }

    @Test fun mouseTitleSamplesReachHiddenAndVisibleRowsAndTheirOutlineCommitsTheSameSlot() {
        for(receivingId in listOf(1L,3L)) {
            val reference=DesktopPreferences().centralReference(1.6f)
            val rig=Rig(desktopFact(a),desktopFact(b),desktopFact(c),reference={reference})
            val upper=desktopRow(1,desktopColumn(1,desktopSlot(b),width=28))
            val middle=desktopRow(2,desktopColumn(2,desktopSlot(a),width=28))
            val lower=desktopRow(3,desktopColumn(3,desktopSlot(c),width=28))
            assertTrue(rig.desktop.commit(0,tiled(upper,middle,lower,active=2,selected=a)))
            val state=rig.desktop.state.value
            val source=(ShellTilingLayout().plan(ShellLayoutInput(state,state,0,rig.factsById,reference,
                DesktopPreferences())) as ShellPlanResult.Success).plan
            rig.transitions.adopt(source)
            val viewport=ShellCurvedViewport(source.preferences)
            val tracks=source.tiledGeometry!!.tracks
            val receiving=ShellWorkspaceId(receivingId)
            val body=source.windows.getValue(a).pose!!
            val titleOffset=body.rotation.rotateVector(Vector3(0f,-.5f*body.scale,0f))
            val startPointer=body.position+titleOffset
            val endBody=reference.compose(viewport.trackPoint(-.2,0.0,0.0,tracks.getValue(receiving))).position
            var previous=startPointer
            var raw=body.position
            var hit=viewport.closestTrack(reference.relative(ShellPose(raw)).position,tracks,middle.id)!!
            for(packet in 1..32) {
                val point=startPointer+(endBody-body.position)*(packet/32f)
                raw+=point-previous;previous=point
                hit=viewport.closestTrack(reference.relative(ShellPose(raw)).position,tracks,hit.workspace)!!
            }
            assertEquals(receiving,hit.workspace)
            val drop=ShellTiledDragTarget.resolve(source,a,hit.workspace,hit.relativeU,hit.localY,null)
                as ShellDestination.Workspace
            val preview=rig.controller.request(ShellDesktopCommand.Move(listOf(a),
                drop,keepViewport=true)) as ShellCommandResult.Preview
            val outline=shellDesktopLandingTarget(preview.plan,a,400f)!!
            assertEquals(middle.id,preview.plan.topology.activeRow)
            if(receivingId==3L)assertNull(preview.plan.windows.getValue(a).pose)
            assertTrue(rig.controller.request(ShellDesktopCommand.Apply(preview.id)) is ShellCommandResult.Accepted)
            repeat(preview.plan.windows.size+1) {rig.transitions.tick(it.toLong())}
            val applied=rig.transitions.applied!!
            assertEquals(receiving,(applied.topology.membership.getValue(a) as ShellMembership.Tiled).workspace)
            assertEquals(outline.pose,shellDesktopLandingTarget(applied,a,400f)!!.pose)
            assertEquals(middle.id,applied.topology.activeRow)
        }
    }

    @Test fun aSpatialCrossRowDropCommitsToTheReceivingRowWithoutNavigating() {
        for (receivingId in listOf(1L, 3L)) {
            val rig = Rig(desktopFact(a), desktopFact(b), desktopFact(c))
            val upper = desktopRow(1, desktopColumn(1, desktopSlot(b), width = 28), focusU = .24)
            val edited = desktopColumn(2, desktopSlot(a, height = 12, locked = true), width = 30, locked = true)
            val middle = desktopRow(2, edited)
            val lower = desktopRow(3, desktopColumn(3, desktopSlot(c), width = 28), focusU = -.16)
            assertTrue(rig.desktop.commit(0, tiled(upper, middle, lower, active = 2, selected = a)))
            val source = rig.commit(ShellDesktopCommand.Configure())
            val before = rig.desktop.state.value
            val workspace = ShellWorkspaceId(receivingId)
            val row = source.topology.rows.first { it.id == workspace }
            val reader = row.columns.single().slot.id
            val reading = checkNotNull(shellDesktopLandingTarget(source, reader, 400f))
            val tracks = source.tiledGeometry!!.tracks
            val viewport = ShellCurvedViewport(source.preferences)
            val point = viewport.trackPoint(-row.focusU - .7, 0.0, 0.0, tracks.getValue(workspace)).position
            val hit = viewport.closestTrack(point, tracks, middle.id)!!
            val drop = ShellTiledDragTarget.resolve(source, a, hit, null) as ShellDestination.Workspace
            assertEquals(ShellDestination.Workspace(workspace, 0), drop)
            val move = ShellDesktopCommand.Move(listOf(a), drop, keepViewport = true)
            fun preview() = rig.controller.request(move, frameGestureOwner = a) as ShellCommandResult.Preview

            val draft = preview().plan
            assertTrue(rig.desktop.canCommit(before.revision, draft.topology))
            assertEquals(middle.id, draft.topology.activeRow)
            assertTrue(draft.topology.rows.first { it.id == middle.id }.columns.isEmpty())
            val destination = draft.topology.rows.first { it.id == workspace }
            assertEquals(listOf(edited.slot, row.columns.single().slot), destination.columns.map { it.slot })
            // Inserting on the left shifts the arc origin, not the reading window in space.
            val arcs = draft.tiledGeometry!!.rows.getValue(workspace).arcs
            assertEquals(row.focusU + arcs[1], destination.focusU, 0.0)
            assertEquals(reading, shellDesktopLandingTarget(draft, reader, 400f))
            val outline = checkNotNull(shellDesktopLandingTarget(draft, a, 400f))
            assertSame(before, rig.desktop.state.value)
            rig.controller.request(ShellDesktopCommand.Cancel)
            assertNull(rig.controller.pendingPreview)
            assertSame(before, rig.desktop.state.value)
            assertSame(source, rig.transitions.applied)

            val retry = preview()
            val applied = rig.commit(ShellDesktopCommand.Apply(retry.id))
            assertSame(retry.plan, applied)
            assertEquals(outline, shellDesktopLandingTarget(applied, a, 400f))
            assertEquals(reading, shellDesktopLandingTarget(applied, reader, 400f))
            val result = rig.desktop.state.value
            assertEquals(middle.id, result.activeRow)
            assertTrue(result.rows.first { it.id == middle.id }.columns.isEmpty())
            val column = result.rows.first { it.id == workspace }.columns.first()
            assertEquals(edited.slot, column.slot)
            assertEquals(ShellMembership.Tiled(workspace, column.id), result.membership[a])
            assertEquals(1, result.rows.sumOf { target -> target.columns.count { it.slot.id == a } })
        }
    }

    @Test fun droppingIntoAnEmptyFixedTrackCommitsItsShownOutline() {
        for(above in listOf(true,false)) for(onlyMember in listOf(true,false)) {
            val rig=Rig(desktopFact(a),desktopFact(b))
            val columns=if(onlyMember) listOf(desktopColumn(1,desktopSlot(a,height=12),width=30))
                else listOf(desktopColumn(1,desktopSlot(a,height=12),width=30),desktopColumn(2,desktopSlot(b),width=28))
            val row=desktopRow(2,*columns.toTypedArray())
            assertTrue(rig.desktop.commit(0,tiled(row,active=2,selected=a)))
            val source=committed(rig)
            rig.transitions.adopt(source)
            val tracks=source.tiledGeometry!!.tracks
            val target=ShellWorkspaceId(if(above)1 else 3)
            val viewport=ShellCurvedViewport(source.preferences)
            val hit=viewport.closestTrack(viewport.trackPoint(0.0,0.0,0.0,tracks.getValue(target)).position,tracks)!!
            val drop=ShellTiledDragTarget.resolve(source,a,hit,null) as ShellDestination.Workspace
            val command=ShellDesktopCommand.Move(listOf(a),drop,keepViewport=true)
            val preview=rig.controller.request(command) as ShellCommandResult.Preview
            val receivingRow=preview.plan.topology.rows.first {it.id==target}
            assertEquals(a, receivingRow.columns.single().slot.id)
            assertEquals(row.id,preview.plan.topology.activeRow)
            assertEquals(onlyMember,preview.plan.topology.rows.first {it.id==row.id}.columns.isEmpty())
            assertEquals(ShellWorkspaceId.tracks,rig.desktop.state.value.rows.map {it.id})
            assertTrue(rig.desktop.canCommit(source.sourceRevision,preview.plan.topology))
            val outline=shellDesktopLandingTarget(preview.plan,a,400f)!!
            if(above)assertNotNull(preview.plan.windows.getValue(a).pose) else assertNull(preview.plan.windows.getValue(a).pose)
            rig.controller.request(ShellDesktopCommand.Cancel)
            assertEquals(ShellWorkspaceId.tracks,rig.desktop.state.value.rows.map {it.id})
            val next=rig.controller.request(command) as ShellCommandResult.Preview
            val shown=shellDesktopLandingTarget(next.plan,a,400f)!!
            assertTrue(rig.controller.request(ShellDesktopCommand.Apply(next.id)) is ShellCommandResult.Accepted)
            repeat(next.plan.windows.size+1) {rig.transitions.tick(it.toLong())}
            val applied=rig.transitions.applied!!
            assertEquals(ShellWorkspaceId.tracks,applied.topology.rows.map {it.id})
            assertEquals(row.id,applied.topology.activeRow)
            val owner=applied.topology.membership.getValue(a) as ShellMembership.Tiled
            assertEquals(target,owner.workspace)
            val column=applied.topology.rows.first {it.id==owner.workspace}.columns.single()
            assertEquals(30,column.slot.widthCells)
            assertEquals(12,column.slot.heightCells)
            assertEquals(shown.pose,shellDesktopLandingTarget(applied,a,400f)!!.pose)
        }
    }

    @Test fun leavingTheSourceRowCentersItsRemainingWindowInPreviewAndInTheAppliedPlan() {
        for(destination in listOf("occupied","empty","free")) {
            val rig=Rig(desktopFact(a),desktopFact(b),desktopFact(c))
            val row=desktopRow(1,desktopColumn(1,desktopSlot(a),width=28),desktopColumn(2,desktopSlot(b),width=28))
            val other=desktopRow(2,desktopColumn(3,desktopSlot(c),width=28))
            assertTrue(rig.desktop.commit(0,tiled(row,other,active=1,selected=a)))
            rig.transitions.adopt(committed(rig))
            val original=rig.desktop.state.value
            val command=when(destination) {
                "occupied" -> ShellDesktopCommand.Move(listOf(a),ShellDestination.Workspace(other.id),keepViewport=true)
                "empty" -> ShellDesktopCommand.Move(listOf(a),ShellDestination.Workspace(ShellWorkspaceId(3)),keepViewport=true)
                else -> ShellDesktopCommand.Remove(listOf(a))
            }
            fun assertCentered(plan: ShellDesktopPlan) {
                val geometry=plan.tiledGeometry!!.rows.getValue(row.id)
                val source=plan.topology.rows.first {it.id==row.id}
                assertEquals(geometry.arcs[geometry.positions.getValue(b)],source.focusU,1e-9)
                val body=plan.reference.relative(plan.windows.getValue(b).pose!!)
                assertEquals(0f,body.position.x,1e-5f)
                assertEquals(0f,body.rotation.rotateVector(Vector3(0f,0f,1f)).x,1e-5f)
                assertEquals(row.id,plan.topology.activeRow)
            }
            val preview=rig.controller.request(command) as ShellCommandResult.Preview
            assertCentered(preview.plan)
            rig.controller.request(ShellDesktopCommand.Cancel)
            assertEquals(original,rig.desktop.state.value)
            val next=rig.controller.request(command) as ShellCommandResult.Preview
            assertCentered(next.plan)
            assertTrue(rig.controller.request(ShellDesktopCommand.Apply(next.id)) is ShellCommandResult.Accepted)
            repeat(next.plan.windows.size+1) {rig.transitions.tick(it.toLong())}
            assertCentered(rig.transitions.applied!!)
        }
    }

    @Test fun draggingTheReadingWindowTowardEitherNeighbourReturnsItEvenWhenTheLayoutDoesNotChange() {
        for(side in listOf(-1,1)) {
            val rig=Rig(desktopFact(a,width=448,height=192),desktopFact(b,width=448,height=192))
            val ordered=if(side>0)listOf(a,b) else listOf(b,a)
            val row=desktopRow(1,*ordered.mapIndexed { index,id ->
                desktopColumn(10L+index,desktopSlot(id,height=12),width=28)
            }.toTypedArray())
            assertTrue(rig.desktop.commit(0,tiled(row,active=1,selected=a)))
            val initial=committed(rig)
            val data=initial.tiledGeometry!!.rows.getValue(row.id)
            val focus=data.arcs[data.positions.getValue(a)]
            assertTrue(rig.desktop.commit(rig.desktop.state.value.revision,
                rig.desktop.state.value.withViewports(rig.desktop.state.value.rows.map { if (it.id == row.id) it.copy(focusU=focus) else it })))
            val source=committed(rig);rig.transitions.adopt(source)
            rig.port.committedSizes=source.windows.mapValues {it.value.size}
            val geometry=source.tiledGeometry!!.rows.getValue(row.id)
            val bArc=geometry.arcs[geometry.positions.getValue(b)]
            val destination = ShellTiledDragTarget.resolve(source, a, row.id, bArc - focus - side * .25, 0.0, null)
            assertEquals(ShellDestination.Workspace(row.id, if (side > 0) 0 else 1), destination)
            val move = ShellDesktopCommand.Move(listOf(a), checkNotNull(destination), keepViewport = true)
            val regular=rig.controller.request(move) as ShellCommandResult.Preview
            assertTrue("an ordinary non-drag request still uses logical differences",regular.plan.affected.isEmpty())
            rig.controller.request(ShellDesktopCommand.Cancel)
            val scheduler=ShellFrameScheduler()
            val presented=source.windows.mapValues {it.value.pose!!}.toMutableMap()
            for(id in ordered)scheduler.bind(ShellTargetId.Window(id),presented.getValue(id)) {position,rotation,scale,_ ->
                presented[id]=ShellPose(position,rotation,scale)
            }
            scheduler.tick(1)
            val direct=scheduler.acquire(ShellTargetId.Window(a),ShellPoseDriver.DIRECT)!!
            val origin=source.windows.getValue(a).pose!!
            val released=origin.copy(position=origin.position+Vector3(side*.6f,.1f,.05f))
            assertTrue(scheduler.presentDirect(direct,released.position,released.rotation,released.scale))
            val preview=rig.controller.request(move,frameGestureOwner=a)
                as ShellCommandResult.Preview
            assertEquals(setOf(a),preview.plan.affected)
            assertEquals(source.topology.rows,preview.plan.topology.rows)
            for(id in ordered) {
                assertEquals(source.windows.getValue(id).pose,preview.plan.windows.getValue(id).pose)
                assertEquals(source.windows.getValue(id).size,preview.plan.windows.getValue(id).size)
            }
            rig.port.onPublish={ plan ->
                scheduler.submit(ShellTransitionBatch(plan.affected.map {id ->
                    val target=plan.windows.getValue(id)
                    ShellTransitionTarget(ShellTargetId.Window(id),target.pose!!,target.visibility)
                }))
            }
            direct.close()
            assertTrue(rig.controller.request(ShellDesktopCommand.Apply(preview.id)) is ShellCommandResult.Accepted)
            repeat(preview.plan.windows.size+1) {rig.transitions.tick(it.toLong())}
            assertEquals(setOf(a),rig.port.published!!.affected)
            assertEquals(released,presented.getValue(a))
            assertTrue(scheduler.moving(ShellTargetId.Window(a)))
            val neighbour=source.windows.getValue(b).pose!!
            for(frame in 1..12) {
                scheduler.tick(frame*20_000_000L)
                assertEquals(neighbour,presented.getValue(b))
                assertTrue(!scheduler.moving(ShellTargetId.Window(b)))
                assertTrue(!scheduler.rowMoving)
            }
            scheduler.tick(3_000_000_000L)
            assertEquals(origin,presented.getValue(a))
            assertEquals(neighbour,presented.getValue(b))
            assertTrue(rig.port.requested.isEmpty())
            scheduler.close()
        }
    }

    @Test fun draggingAcrossThreeWindowsMakesRoomOnEitherSide() {
        val rig = Rig(desktopFact(a), desktopFact(b), desktopFact(c))
        val row = desktopRow(1,
            desktopColumn(1, desktopSlot(a), width = 30),
            desktopColumn(2, desktopSlot(b), width = 24),
            desktopColumn(3, desktopSlot(c), width = 28))
        assertTrue(rig.desktop.commit(0, tiled(row, active = 1, selected = a)))
        val initial = committed(rig)
        val initialGeometry = initial.tiledGeometry!!.rows.getValue(row.id)
        val reading = initialGeometry.arcs[initialGeometry.positions.getValue(b)]
        val initialState = rig.desktop.state.value
        assertTrue(rig.desktop.commit(initialState.revision,
            initialState.withViewports(initialState.rows.map { if (it.id == row.id) it.copy(focusU = reading) else it })))
        val source = committed(rig)
        rig.transitions.adopt(source)
        rig.port.committedSizes = source.windows.mapValues { it.value.size }
        val data = source.tiledGeometry!!.rows.getValue(row.id)
        val right = data.arcs[data.positions.getValue(c)] - reading
        val left = data.arcs[data.positions.getValue(a)] - reading

        for ((side, neighbour, opposite) in listOf(Triple(-1, a, c), Triple(1, c, a))) {
            val position = if (side < 0) left else right
            val track = source.tiledGeometry!!.tracks.getValue(row.id)
            val viewport = ShellCurvedViewport(source.preferences)
            val neighbourIndex = data.positions.getValue(neighbour)
            val halfWidth = data.bodyWidthsM[neighbourIndex] / 2
            val heldHalfWidth = data.bodyWidthsM[data.positions.getValue(b)] / 2
            val edge = viewport.bodyArc(position, 0.0, side * halfWidth, track)
            val clearance = edge - viewport.bodyArc(0.0, 0.0, -side * heldHalfWidth, track)
            fun drop(u: Double, previous: ShellDestination? = null) =
                ShellTiledDragTarget.resolve(source, b, row.id, u, 0.0, previous)
            val inner = drop(position - side * halfWidth / 2)
            val outer = drop(position + side * halfWidth / 2, inner)
            val passed = drop(clearance + side * .01, outer)
            assertEquals(outer, drop(clearance - side * .01, outer))
            assertEquals(outer, drop(position + side * halfWidth / 2, passed))
            assertEquals(inner, drop(position - side * halfWidth / 2, outer))
            fun preview(destination: ShellDestination?): ShellDesktopPlan {
                val move = ShellDesktopCommand.Move(listOf(b), checkNotNull(destination), keepViewport = true)
                return (rig.controller.request(move, frameGestureOwner = b) as ShellCommandResult.Preview).plan
            }
            val pushed = preview(inner)
            val originalX = source.windows.getValue(neighbour).pose!!.position.x
            assertTrue((pushed.windows.getValue(neighbour).pose!!.position.x - originalX) * side > 0f)
            assertEquals(0f, pushed.reference.relative(pushed.windows.getValue(opposite).pose!!).position.x, 1e-5f)
            val shifted = preview(outer)
            val shiftedX = shifted.windows.getValue(neighbour).pose!!.position.x
            assertTrue((shiftedX - originalX) * side < 0f)
            assertEquals(0f, shifted.reference.relative(shifted.windows.getValue(neighbour).pose!!).position.x, 1e-5f)
            val crossed = preview(passed)
            val neighbourX = crossed.windows.getValue(neighbour).pose!!.position.x
            assertTrue((crossed.windows.getValue(b).pose!!.position.x - neighbourX) * side > 0f)
            assertTrue((neighbourX - shiftedX) * side > 0f)
            assertTrue((pushed.windows.getValue(neighbour).pose!!.position.x - neighbourX) * side > 0f)
            rig.controller.request(ShellDesktopCommand.Cancel)
        }

        for ((dragged, outer, position) in listOf(Triple(a, c, right), Triple(c, a, left))) {
            val destination = ShellTiledDragTarget.resolve(source, dragged, row.id, position, 0.0, null)
            assertEquals(ShellDestination.Workspace(row.id, 1), destination)
            val command = ShellDesktopCommand.Move(listOf(dragged), checkNotNull(destination), keepViewport = true)
            val preview = rig.controller.request(command, frameGestureOwner = dragged) as ShellCommandResult.Preview
            val centerBefore = source.windows.getValue(b).pose
            assertEquals(centerBefore, preview.plan.windows.getValue(b).pose)
            assertTrue(b !in preview.plan.affected)
            val before = source.windows.getValue(outer).pose!!.position.x
            val after = preview.plan.windows.getValue(outer).pose!!.position.x
            assertTrue(kotlin.math.abs(after) > kotlin.math.abs(before))
            rig.controller.request(ShellDesktopCommand.Cancel)
        }

        for ((dragged, side) in listOf(a to 1, c to -1)) {
            val previous = ShellTiledDragTarget.resolve(source, dragged, row.id, -side * .12, 0.0, null)
            val central = ShellTiledDragTarget.resolve(source, dragged, row.id, side * .12, 0.0, previous)
            assertEquals(ShellDestination.Workspace(row.id, index = 1, centerOnDrop = true), central)
            val centered = rig.controller.request(ShellDesktopCommand.Move(listOf(dragged), checkNotNull(central),
                keepViewport = true), frameGestureOwner = dragged) as ShellCommandResult.Preview
            val centerPose = centered.plan.windows.getValue(dragged).pose!!
            val displacedPose = centered.plan.windows.getValue(b).pose!!
            assertEquals(0f, centered.plan.reference.relative(centerPose).position.x, 1e-6f)
            assertTrue(centered.plan.reference.relative(displacedPose).position.x * side < 0f)
            if (side > 0) {
                rig.controller.request(ShellDesktopCommand.Cancel)
            } else {
                assertTrue(rig.controller.request(ShellDesktopCommand.Apply(centered.id)) is ShellCommandResult.Accepted)
                repeat(centered.plan.windows.size + 1) { rig.transitions.tick(it.toLong()) }
                assertEquals(centerPose, rig.transitions.applied!!.windows.getValue(dragged).pose)
                assertEquals(displacedPose, rig.transitions.applied!!.windows.getValue(b).pose)
            }
        }
    }

}
