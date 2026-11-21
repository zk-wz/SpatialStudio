package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId

/** Scene-local approach ownership. Retains IDs only, never a history of eye/pointer positions. */
internal class ModelControlHover {
    // A null control is an opened toolbar action zone: keep chrome, without making it draggable.
    data class Candidate(val window: WindowId,val control: ModelControl?,val distance: Float)
    data class Sample(val window: WindowId,val bodyDistance: Float,val nearBody: Boolean,val controls: List<Candidate>)
    private var source: WorkspaceInputSource?=null
    private var approach: WindowId?=null
    var selected: Candidate?=null;private set

    // Samples arrive in front-to-back order, used only to break equal-distance ties.
    fun update(input: WorkspaceInputSource,samples: List<Sample>): Candidate? {
        if(source!=input) {clear();source=input}
        if(samples.isEmpty()) {clear();return null}
        val controls=samples.flatMap {it.controls}
        val handles=controls.filter {it.control==ModelControl.DRAG || it.control==null}
        val eligible=handles.ifEmpty {controls}
        val previous=selected
        val next=previous?.let {old ->eligible.firstOrNull {it.window==old.window && it.control==old.control}}
            ?:eligible.filter {it.window==approach}.minByOrNull {it.distance}
            ?:eligible.minByOrNull {it.distance}
        selected=next
        if(next!=null)approach=next.window
        else approach=samples.filter {it.nearBody}.minByOrNull {it.bodyDistance}?.window
        return next
    }
    fun clear() {source=null;approach=null;selected=null}
}
