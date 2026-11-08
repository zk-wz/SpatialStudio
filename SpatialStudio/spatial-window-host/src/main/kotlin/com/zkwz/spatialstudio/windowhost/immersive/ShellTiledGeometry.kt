package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlin.math.max

/** Pure slot data survives viewport changes; no rendered endpoint or business state lives here. */
internal class ShellTiledRowGeometry(val ids: List<WindowId>,val rects: List<ShellRect>) {
    /** Window -> position in [ids]/[rects], built once so window navigation stays O(1). */
    val positions: Map<WindowId,Int> = buildMap { ids.forEachIndexed { index, id -> put(id,index) } }
    val index=ShellRowIndex.from(rects)
    val maximumExtent=rects.maxOf {max(it.width,it.height)}
}
internal class ShellTiledGeometry(
    val windows: Map<WindowId,ShellPlannedWindow>,
    val rows: Map<ShellWorkspaceId,ShellTiledRowGeometry>,
)

/** A bounded projection over immutable cold slots. Navigation never copies the cold window map. */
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
