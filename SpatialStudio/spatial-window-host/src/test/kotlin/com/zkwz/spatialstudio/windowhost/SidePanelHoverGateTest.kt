package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.*
import org.junit.Test

class SidePanelHoverGateTest {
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

    private fun closedAfterExit() = SidePanelHoverGate().apply {
        enter(1, overHandle = true)
        exit(2)
        collapsed(10)
    }
}
