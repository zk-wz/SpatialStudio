package com.zkwz.spatialstudio.windowhost

import androidx.compose.runtime.*

/** A slot is assigned once. Its SDK/View/input identity is never recycled to another window. */
internal class ModelChromeSlot(val serial: Long) {
    var window by mutableStateOf<ModelWindow?>(null)
        internal set
    var parts by mutableIntStateOf(1)
        internal set
    val bindings=ModelChromePart.entries.associateWith {mutableStateOf<ModelWindow?>(null)}
    val idleVisual=ModelOcclusionVisual()
    fun key(part: ModelChromePart)=ModelChromeKey(serial,part)
}
internal data class ModelChromeKey(val serial: Long,val part: ModelChromePart)

/** At most one unassigned titlebar; assigned groups live exactly as long as their window. */
internal class ModelChromeAttachments(private val scene: ImmersiveScene) {
    val slots=mutableStateListOf<ModelChromeSlot>()
    private var serial=0L
    private var lastClaim=0L
    init {slots+=ModelChromeSlot(++serial)}
    fun claim(window: ModelWindow) {
        check(slots.none {it.window===window})
        val slot=slots.firstOrNull {it.window==null}?:ModelChromeSlot(++serial).also {slots+=it}
        slot.parts=ModelChromePart.entries.size
        slot.window=window
        lastClaim=java.lang.System.nanoTime()
    }
    fun release(window: ModelWindow) {slots.removeAll {it.window===window}}
    fun key(id: com.zkwz.spatialstudio.runtime.api.WindowId,part: ModelChromePart): Any=
        slots.firstOrNull {it.window?.id==id}?.key(part)?:"chrome-${part.name.lowercase()}-${id.raw}"
    /** Bind one existing UI per real display frame, waiting for its real commit before the next. */
    fun bindStep() {
        for(slot in slots) {
            val window=slot.window?:continue
            val order=listOf(ModelChromePart.TITLE,ModelChromePart.LEFT,ModelChromePart.RIGHT)
            val pending=order.indexOfFirst {slot.bindings.getValue(it).value!==window}
            if(pending<0)continue
            // A finished/minimized window cannot hold up an unrelated new window.
            if(order.take(pending).any {scene.hostRasters[slot.key(it)]?.hasCommittedFrame!=true})continue
            val part=order[pending]
            ModelRenderTrace.section("ss.chrome.bind_part") {
                scene.hostRasters[slot.key(part)]?.assignOwner(window.id)
                slot.bindings.getValue(part).value=window
            }
            return
        }
    }
    fun prepareStep(): Boolean {
        if(java.lang.System.nanoTime()-lastClaim<2_000_000_000L)return false
        val slot=slots.firstOrNull {it.window==null}?:run {
            slots+=ModelChromeSlot(++serial);return true
        }
        if(slot.parts>=ModelChromePart.entries.size)return false
        // Wait for the preceding real UI/GPU frame; never publish a fake content-ready event.
        if(ModelChromePart.entries.take(slot.parts).any {scene.hostRasters[slot.key(it)]?.hasCommittedFrame!=true})return false
        slot.parts++
        return true
    }
}
