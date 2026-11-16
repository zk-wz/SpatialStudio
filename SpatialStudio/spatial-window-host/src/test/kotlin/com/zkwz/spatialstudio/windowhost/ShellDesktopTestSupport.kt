package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId

/** Small shared fixtures; they describe real 400 ppm windows and explicit topology only. */
internal fun desktopFact(
    id: WindowId, width: Int = 480, height: Int = 160,
    minWidth: Int = 200, minHeight: Int = 100, maxWidth: Int = 1200, maxHeight: Int = 800,
    ppm: Float = 400f, minimized: Boolean = false, pose: ShellPose = ShellPose(Vector3.ZERO),
    modal: Boolean = false, captured: Boolean = false, guestDrag: Boolean = false, resizing: Boolean = false,
    accessoryLeftM: Double = 0.0, accessoryRightM: Double = 0.0,
    accessoryTopM: Double = 0.0, accessoryBottomM: Double = 0.0,
) = ShellWindowFacts(
    id = id, sizing = LinuxWindowSizing(width, height, minWidth, minHeight, maxWidth, maxHeight),
    pixelsPerMeter = ppm, pose = pose, minimized = minimized, contentReady = true, manageable = true,
    modal = modal, captured = captured, guestDrag = guestDrag, resizing = resizing,
    accessoryLeftM = accessoryLeftM, accessoryRightM = accessoryRightM,
    accessoryTopM = accessoryTopM, accessoryBottomM = accessoryBottomM)

internal fun desktopSlot(id: WindowId, height: Int = 10, locked: Boolean = false) = ShellSlot(id, height, locked)

internal fun desktopColumn(id: Long, vararg members: ShellSlot, width: Int = 0, locked: Boolean = false) =
    ShellColumn(ShellColumnId(id), members.map {
        it.copy(widthCells = it.widthCells.takeIf { cells -> cells > 0 } ?: width,
            widthLocked = it.widthLocked || locked)
    })

internal fun desktopColumnOf(id: Long, members: List<ShellSlot>, width: Int = 0) =
    desktopColumn(id, *members.toTypedArray(), width = width)

internal fun desktopRow(id: Long, vararg columns: ShellColumn, focusU: Double = 0.0) =
    ShellDesktopRow(ShellWorkspaceId(id), columns.toList(), focusU)

internal fun desktopTaskMember(id: WindowId, xM: Double = 0.0, yM: Double = 0.0) = ShellTaskMember(id, xM, yM)

internal fun desktopTask(id: Long, vararg members: ShellTaskMember) = ShellTask(ShellTaskId(id), members.toList())

internal fun plannedWindow(
    id: WindowId, pose: ShellPose? = null, size: ShellContentSize = ShellContentSize(480, 160),
    rect: ShellRect = ShellRect(0.0, 0.0, 1.2, .44), interactive: Boolean = pose != null, preview: Boolean = false,
) = ShellPlannedWindow(id, rect, size, pose, interactive, preview)

internal fun desktopPlan(
    sourceRevision: Long, metadataRevision: Long = 0, topology: ShellDesktopSnapshot,
    windows: Map<WindowId, ShellPlannedWindow>, affected: Set<WindowId> = windows.keys,
) = ShellDesktopPlan(sourceRevision, metadataRevision, topology, windows, affected, emptyList(),
    ShellPose(Vector3.ZERO), DesktopPreferences())

internal fun tiledTopology(vararg rows: ShellDesktopRow, active: ShellWorkspaceId, selected: WindowId?): ShellDesktopSnapshot =
    ShellDesktopSnapshot(mode = ShellDesktopMode.TILED).withTopology(rows = rows.toList())
        .copy(activeRow = active, selected = selected)

internal fun focusTopology(vararg tasks: ShellTask, active: ShellTaskId, selected: WindowId?): ShellDesktopSnapshot =
    ShellDesktopSnapshot(mode = ShellDesktopMode.FOCUS).withTopology(tasks = tasks.toList())
        .copy(activeTask = active, selected = selected)
