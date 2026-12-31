package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.tracking.controller.ControllerTrackingData

/** One tracking session's latest callback, never reused after its provider has stopped. */
internal class ModelControllerHoverSamples {
    @Volatile private var latest: ControllerTrackingData?=null
    @Volatile private var receivedAt=0L
    fun received(data: ControllerTrackingData, now: Long) {latest=data;receivedAt=now}
    fun current(now: Long)=if(now-receivedAt<=250_000_000L)latest else null
}

/** Scene-local approach ownership. Retains IDs only, never a history of eye/pointer positions. */
internal class ModelControlHover {
    // A null control is an opened toolbar action zone: keep chrome, without making it draggable.
    data class Candidate(val owner: Any, val control: ModelControl?, val distance: Float) {
        val isTitle get() = control == ModelControl.DRAG || control == null
    }
    data class Sample(
        val owner: Any,
        val bodyDistance: Float,
        val nearBody: Boolean,
        val controls: List<Candidate>,
        val nearResize: Boolean = false,
        val nearClickedBody: Boolean = false,
    )
    private var source: WorkspaceInputSource? = null
    private var approach: Any? = null
    var selected: Candidate? = null
        private set
    var resizeApproach: Any? = null
        private set
    var clickedOwner: Any? = null
        private set

    fun pointerClicked(owner: Any) {
        if (source != WorkspaceInputSource.POINTER) clear()
        source = WorkspaceInputSource.POINTER
        clickedOwner = owner
        approach = owner
        selected = null
        resizeApproach = null
    }

    /** Both controllers may be tracked. Keep the current bar while either ray still hits it. */
    fun updateController(left: Candidate?, right: Candidate?): Candidate? {
        val hit=if(source==WorkspaceInputSource.SPATIAL && left!=null && left.owner==selected?.owner)left else right?:left
        source=WorkspaceInputSource.SPATIAL
        clickedOwner=null
        resizeApproach=null
        approach=hit?.owner
        selected=hit
        return hit
    }

    // Samples arrive in front-to-back order, used only to break equal-distance ties.
    fun update(input: WorkspaceInputSource, samples: List<Sample>, pointerTitle: Candidate? = null,
        focused: Any? = null): Candidate? {
        if (source != input) {
            clear()
            source = input
        }
        val preferred = samples.firstOrNull { it.owner == approach }
        val controls = samples.flatMap { it.controls }
        val titles = controls.filter { it.isTitle }
        val pointer = input == WorkspaceInputSource.POINTER
        val clicked = samples.firstOrNull { it.owner == clickedOwner && (it.nearClickedBody || it.nearResize) }
        clickedOwner = clicked?.owner
        val reservation = preferred?.takeIf { pointer && it.nearResize }
        val next = when {
            pointerTitle != null -> pointerTitle
            titles.isNotEmpty() -> choose(titles)
            clicked != null -> choose(clicked.controls)
            pointer && focused != null && controls.any { it.owner == focused } ->
                choose(controls.filter { it.owner == focused })
            // The neighbour may be discoverable before this frame's own corner lights up.
            reservation != null -> choose(reservation.controls)
            else -> choose(controls)
        }
        approach = when {
            clicked != null -> clicked.owner
            pointerTitle != null || titles.isNotEmpty() -> next?.owner
            reservation != null -> reservation.owner
            pointer && preferred?.bodyDistance == 0f -> preferred.owner
            next != null -> next.owner
            else -> samples.filter { it.nearBody }.minByOrNull { it.bodyDistance }?.owner
        }
        selected = next
        resizeApproach = when {
            next?.control?.isResize == true -> next.owner
            next == null -> reservation?.owner
            else -> null
        }
        return next
    }

    private fun choose(controls: List<Candidate>): Candidate? {
        val previous = selected
        return previous?.let { old -> controls.firstOrNull { it.owner == old.owner && it.control == old.control } }
            ?: controls.filter { it.owner == approach }.minByOrNull { it.distance }
            ?: controls.minByOrNull { it.distance }
    }

    fun suspendHover() {
        approach = null
        selected = null
        resizeApproach = null
    }

    fun clear() {
        source = null
        clickedOwner = null
        suspendHover()
    }
}
