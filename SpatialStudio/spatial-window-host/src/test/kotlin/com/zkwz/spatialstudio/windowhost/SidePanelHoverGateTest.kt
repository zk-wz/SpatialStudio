package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.*
import org.junit.Test

class SidePanelHoverGateTest {
    @Test fun clickOpenExpiresAfterFiveSecondsAndCanReopenAfterTheSmallFrame() {
        val gate = SidePanelHoverGate()
        assertTrue(gate.openByClick(1))
        assertEquals(5_001L, gate.autoCollapseAt)
        gate.exit(2)
        gate.move(3, moved = true, insidePanel = false, overHandle = false)
        assertTrue(gate.targetOpen)
        assertFalse(gate.collapseIfDue(5_000))
        assertTrue(gate.collapseIfDue(5_001))
        assertFalse(gate.targetOpen)
        assertFalse(gate.clickExpanded)
        assertNull(gate.autoCollapseAt)
        assertFalse(gate.openByClick(5_002))
        gate.collapsed(5_003)
        assertTrue(gate.openByClick(5_004))
    }

    @Test fun controlClickShortensTheDeadlineToOneSecondAndRepeatedClicksCannotExtendIt() {
        val gate = SidePanelHoverGate()
        gate.openByClick(1)
        gate.controlClicked(100)
        assertEquals(1_100L, gate.autoCollapseAt)
        gate.controlClicked(300)
        assertEquals(1_100L, gate.autoCollapseAt)
        assertFalse(gate.collapseIfDue(1_099))
        assertTrue(gate.collapseIfDue(1_100))
    }

    @Test fun lateControlClickCannotExtendTheOriginalFiveSecondLimit() {
        val gate = SidePanelHoverGate()
        gate.openByClick(1)
        gate.controlClicked(4_501)
        assertEquals(5_001L, gate.autoCollapseAt)
        assertTrue(gate.collapseIfDue(5_001))
    }

    @Test fun relocationClearsTheTimerAndOldDeadlineCannotCloseANewSession() {
        val gate = SidePanelHoverGate()
        gate.openByClick(1)
        gate.relocated(100)
        assertFalse(gate.clickExpanded)
        assertNull(gate.autoCollapseAt)
        assertFalse(gate.collapseIfDue(5_001))
        gate.collapsed(200)
        assertTrue(gate.openByClick(201))
        assertFalse(gate.collapseIfDue(5_001))
        assertTrue(gate.targetOpen)
    }

    @Test fun mouseHoverHasNoTimerEvenWhenAControlIsClicked() {
        val gate = SidePanelHoverGate()
        gate.enter(1, overHandle = true)
        gate.controlClicked(100)
        assertNull(gate.autoCollapseAt)
        assertFalse(gate.collapseIfDue(20_000))
        assertTrue(gate.targetOpen)
        gate.exit(20_001)
        assertFalse(gate.targetOpen)
    }

    @Test fun centeredResizeDoesNotCountAsPointerMovement() {
        val gate = SidePanelHoverGate()
        assertFalse(gate.observePosition(12f, 40f, 80))
        assertFalse(gate.observePosition(12f, 120f, 240))
        assertFalse(gate.observePosition(12f, 40f, 80))
    }

    @Test fun hoverMovementIsDetectedWithoutATouchDragHistory() {
        val gate = SidePanelHoverGate()
        assertFalse(gate.observePosition(12f, 40f, 80))
        assertTrue(gate.observePosition(14f, 40f, 80))
        assertFalse(gate.observePosition(14f, 40f, 80))
        assertTrue(gate.observePosition(14f, 42f, 80))
    }

    @Test fun firstEntryRequiresTheArrowRatherThanTheReservedCanvas() {
        val gate = SidePanelHoverGate()
        gate.enter(1, overHandle = false)
        gate.move(2, moved = true, insidePanel = true, overHandle = false)
        assertFalse(gate.targetOpen)
        gate.enter(3, overHandle = true)
        assertTrue(gate.targetOpen)
    }

    @Test fun movingBetweenButtonsKeepsThePanelOpen() {
        val gate = SidePanelHoverGate()
        gate.enter(1, overHandle = true)
        gate.move(2, moved = true, insidePanel = true, overHandle = false)
        assertTrue(gate.targetOpen)
    }

    @Test fun exitCannotBeReversedByEnterOrMoveWhileClosing() {
        val gate = SidePanelHoverGate()
        gate.enter(1, overHandle = true)
        gate.exit(2)
        gate.enter(3, overHandle = true)
        gate.move(4, moved = true, insidePanel = true, overHandle = true)
        assertFalse(gate.targetOpen)
    }

    @Test fun shrinkingCannotReopenThroughAnEnterOrStationaryMove() {
        val gate = closedAfterExit()
        gate.enter(11, overHandle = true)
        gate.move(12, moved = false, insidePanel = true, overHandle = true)
        assertFalse(gate.targetOpen)
    }

    @Test fun anOldMoveReplayedAfterResizeCannotReopen() {
        val gate = closedAfterExit()
        gate.move(9, moved = true, insidePanel = true, overHandle = true)
        gate.move(10, moved = true, insidePanel = true, overHandle = true)
        assertFalse(gate.targetOpen)
    }

    @Test fun freshMovementOverTheArrowReopensNormally() {
        val gate = closedAfterExit()
        gate.move(11, moved = true, insidePanel = true, overHandle = false)
        assertFalse(gate.targetOpen)
        gate.move(12, moved = true, insidePanel = true, overHandle = true)
        assertTrue(gate.targetOpen)
    }

    @Test fun leavingTheBoundsAlsoStartsTheSameCloseGate() {
        val gate = SidePanelHoverGate()
        gate.enter(1, overHandle = true)
        gate.move(2, moved = true, insidePanel = false, overHandle = false)
        assertFalse(gate.targetOpen)
        gate.enter(3, overHandle = true)
        assertFalse(gate.targetOpen)
    }

    @Test fun relocationDropsOldHoverAndWaitsForFreshMovementAfterTheNewFrame() {
        val gate = SidePanelHoverGate()
        gate.enter(1, true)
        assertTrue(gate.targetOpen)
        gate.relocated(10)
        assertFalse(gate.targetOpen)
        gate.enter(11, true)
        gate.move(12, true, true, true)
        assertFalse(gate.targetOpen)
        gate.observePosition(9f, 20f, 40)
        gate.collapsed(20)
        gate.move(19, true, true, true)
        gate.enter(21, true)
        gate.move(22, false, true, true)
        assertFalse(gate.targetOpen)
        assertFalse(gate.observePosition(2f, 20f, 40))
        val moved = gate.observePosition(3f, 20f, 40)
        gate.move(23, moved, true, true)
        assertTrue(gate.targetOpen)
    }

    private fun closedAfterExit() = SidePanelHoverGate().apply {
        enter(1, overHandle = true)
        exit(2)
        collapsed(10)
    }
}
