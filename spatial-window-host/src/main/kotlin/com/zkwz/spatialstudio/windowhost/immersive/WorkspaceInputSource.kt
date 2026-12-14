@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package com.zkwz.spatialstudio.windowhost

import android.view.InputDevice
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.foundation.gesture.SpatialDragValue
import com.pico.spatial.ui.foundation.gesture.data.InputDevicePose
import com.pico.spatial.ui.foundation.gesture.data.InteractionKind
import com.pico.spatial.ui.input.pointer.InteractionKindExtra
import com.pico.spatial.ui.input.pointer.readInteractionKindExtra

enum class WorkspaceInputSource { POINTER, SPATIAL }
private val spatialSourcePrefixes=listOf("Hand","Handle","Hmd","Head","Gaze")
private val pointerSources=setOf(InteractionKindExtra.PointerHoverInteractor,
    InteractionKindExtra.PointerSelectInteractor,InteractionKindExtra.PointerScrollInteractor)

/** Frame controls require a real pinch; content keeps its own touch/poke semantics. */
internal fun isFrameGrabInput(kind: InteractionKind): Boolean = when(kind) {
    InteractionKind.DirectPinch,InteractionKind.GazePinch,InteractionKind.RayBasedPinch,InteractionKind.Pointer -> true
    InteractionKind.Poke,InteractionKind.Unknown -> false
}

/** SDK 6.2.8 can deliver start(current position) and move(current − previous) for one packet.
 * Those callbacks share the packet's pose object; a later, numerically equal pose is a new sample. */
internal fun SpatialDragValue.displacementAfter(positioned: InputDevicePose?): Vector3 =
    if (inputDevicePose === positioned) Vector3.ZERO else Vector3(dragAmount.x,dragAmount.y,dragAmount.z)

/** Positive spatial metadata wins over Android's shared SOURCE_MOUSE encoding. */
internal fun PointerEvent.isWorkspacePointerInput(): Boolean {
    if(changes.any {it.readInteractionKindExtra() in pointerSources})return true
    if(changes.any {change ->spatialSourcePrefixes.any(change.readInteractionKindExtra().name::startsWith)})return false
    if(motionEvent?.let(HandInputPolicy::isHand)==true)return false
    return motionEvent?.isFromSource(InputDevice.SOURCE_MOUSE)==true || changes.any {it.type==PointerType.Mouse}
}

/** Passive eye/hand proximity must not take ownership away from an active mouse. */
internal fun PointerEvent.workspaceInputSource(): WorkspaceInputSource? {
    if(changes.any {it.pressed && !it.previousPressed} && motionEvent?.let(HandInputPolicy::isHand)==true)
        return WorkspaceInputSource.SPATIAL
    val spatialSelection=changes.any {change ->
        val kind=change.readInteractionKindExtra().name
        change.pressed && !change.previousPressed &&
            spatialSourcePrefixes.any(kind::startsWith)
    }
    if(spatialSelection)return WorkspaceInputSource.SPATIAL
    if(changes.any {change ->spatialSourcePrefixes
            .any(change.readInteractionKindExtra().name::startsWith)})return null
    if(isWorkspacePointerInput())return WorkspaceInputSource.POINTER
    if(changes.any {it.pressed && !it.previousPressed && it.type==PointerType.Touch})return WorkspaceInputSource.SPATIAL
    return null
}

/** Carries the real source of the Shared entry/confirmation into the new Stage. */
fun Modifier.workspaceInputSource(workspace: WorkspaceController): Modifier = pointerInput(workspace) {
    awaitPointerEventScope {while(true) {
        val event=awaitPointerEvent(PointerEventPass.Initial)
        if(workspace.state.value.mode==WorkspaceMode.SHARED)
            event.workspaceInputSource()?.let(workspace::recordInputSource)
    }}
}
