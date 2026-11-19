package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId

/** Pure slot data survives viewport changes; no rendered endpoint or business state lives here. */
internal data class ShellTiledRowGeometry(
    val ids: List<WindowId>,
    val rects: List<ShellRect>,
    val arcs: List<Double>,
    /** Envelope centre minus body centre per position; the presented pose is the body. */
    val bodyOffsets: List<com.pico.spatial.core.math.Vector3>,
    val bodyWidthsM: List<Double>,
) {
    /** Window -> position in [ids]/[rects]/[arcs], built once so window navigation stays O(1). */
    val positions: Map<WindowId,Int> = buildMap { ids.forEachIndexed { index, id -> put(id,index) } }
}
internal data class ShellTiledGeometry(
    val windows: Map<WindowId,ShellPlannedWindow>,
    val rows: Map<ShellWorkspaceId,ShellTiledRowGeometry>,
    val preferences: DesktopPreferences,
    /** Per-row track profile used by the last projection; absent in hand-built test geometry. */
    val tracks: Map<ShellWorkspaceId, ShellRowTrack> = emptyMap(),
)

/** Current-row projection over immutable slots; navigation never copies background workspace slots. */
internal class ShellProjectedWindows(
    val base: Map<WindowId,ShellPlannedWindow>,
    val projected: Map<WindowId,ShellPlannedWindow>,
): AbstractMap<WindowId,ShellPlannedWindow>() {
    override val size get()=base.size
    override fun get(key: WindowId)=projected[key]?:base[key]
    override val entries: Set<Map.Entry<WindowId,ShellPlannedWindow>> = object: AbstractSet<Map.Entry<WindowId,ShellPlannedWindow>>() {
        override val size get()=base.size
        override fun iterator(): Iterator<Map.Entry<WindowId,ShellPlannedWindow>> {
            val source=base.entries.iterator()
            return object: Iterator<Map.Entry<WindowId,ShellPlannedWindow>> {
                override fun hasNext()=source.hasNext()
                override fun next(): Map.Entry<WindowId,ShellPlannedWindow> {
                    val entry=source.next()
                    return projected[entry.key]?.let {java.util.AbstractMap.SimpleImmutableEntry(entry.key,it)}?:entry
                }
            }
        }
    }
}
