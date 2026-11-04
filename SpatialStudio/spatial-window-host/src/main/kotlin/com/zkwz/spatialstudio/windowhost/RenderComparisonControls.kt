package com.zkwz.spatialstudio.windowhost

import kotlinx.coroutines.flow.StateFlow

enum class RenderComparisonKind { HOST, LINUX }

/** App-owned supervised startup. The window module only exposes its panel controls. */
interface RenderComparisonControls {
    val opening: StateFlow<Set<RenderComparisonKind>>
    suspend fun open(kind: RenderComparisonKind): Boolean
}
