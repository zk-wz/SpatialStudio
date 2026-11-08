package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId

/**
 * Solved cold base for every focus member. Real sizes, envelopes and body offsets stay exactly as
 * the task solver produced them; switching the active task only reprojects the active bodies.
 */
internal class ShellFocusGeometry(val windows: Map<WindowId,ShellPlannedWindow>)
