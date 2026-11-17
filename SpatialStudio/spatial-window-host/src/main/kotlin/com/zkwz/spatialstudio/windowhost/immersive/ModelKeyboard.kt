package com.zkwz.spatialstudio.windowhost

import android.os.SystemClock
import android.view.MotionEvent
import androidx.compose.runtime.*
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlin.math.*

/** One Stage-owned device: its input target is a business editor, never its own panel. */
internal class ModelKeyboard(private val scene: ImmersiveScene) {
    var visible by mutableStateOf(false);private set
    private val transform=TransformComponent()
    val root=Entity().also {it.enabled=false;it.components.set(transform);scene.owner.addChild(it)}
    var placed by mutableStateOf(false);private set
    val pose: ShellPose? get()=if(placed)ShellPose(transform.position,transform.quaternion,transform.scaleVector.x)else null
    val input=SpatialKeyboardInput(scene.activity,
        enabled={visible && target!=null && target==scene.focused},
        chineseState={scene.inputMethod==LinuxInputMethod.BUILTIN},
        deliverKey={if(scene.textInput.session!=null)scene.textInput.key(it)else scene.key(it)},
        deliverLiteral={text ->val editor=scene.textInput.session;if(editor!=null)editor.commit(text)else scene.sink.imeCommit(text)},
        changeLanguage={scene.host.workspace.selectImmersiveInputMethod(
            if(scene.inputMethod==LinuxInputMethod.BUILTIN)LinuxInputMethod.ENGLISH else LinuxInputMethod.BUILTIN)},
        dismiss=::close)
    val full get()=input.full
    var dragging by mutableStateOf(false);private set
    private var target: WindowId?=null
    private var placementRequest: WindowId?=null
    private var motion: ModelSpatialDrag?=null
    private var samplePoint=Vector3.ZERO
    private var mouse=false
    private var mousePending=false
    private var mouseSampleMillis=0L
    private var mouseVelocity: ModelMouseDragVelocity?=null
    private var lastFrame=0L
    private var frameSeconds=1f/90f
    private val distanceScale=ModelDistanceScale(ModelKeyboardPlacement.REFERENCE_DISTANCE,BASE_SCALE)
    val family=ShellRegionId(-2)
    val pinned=true // Same stacking, hit ordering and effect exclusion as a pinned free window.
    val displayTarget=ShellTargetId.Region(family)
    fun owns(key: Any): Boolean {
        val semantic=scene.panels.entries[key]?.semanticKey
        return semantic==BODY || semantic==HANDLE
    }
    fun focus(key: Any) {if(owns(key))scene.focusKeyboard()}
    fun open() {target=scene.focused?:return;placementRequest=target;visible=true;root.enabled=true;initializePose();scene.focusKeyboard()}
    fun close() {
        visible=false;root.enabled=false;motion?.cancel();motion=null;dragging=false;mouse=false;mousePending=false;mouseVelocity=null
        placementRequest=null;input.reset();scene.releaseKeyboardFocus()
    }
    fun physicalTyping(window: WindowId) {
        if(visible && target==window)close()
    }
    fun retarget(id: WindowId?) {if(target!=id)placementRequest=null;target=id;input.clearModifiers();if(id==null)close()}
    /** Only real editing interaction requests a comfort check; gaze/cursor refreshes do not. */
    fun editorActivated(window: WindowId) {
        if(visible && target==window && scene.focused==window)placementRequest=window
    }
    private fun viewer()=scene.placementPose()?.position?.let {scene.owner.convertPositionFrom(it,null)}
    fun cancelDrag() {dragging=false;motion?.cancel();motion=null;mouseVelocity=null;mousePending=false}
    private fun initializePose() {
        if(pose!=null)return
        val head=scene.placementPose()?:return
        val eye=viewer()?:return
        val forward=scene.owner.convertPositionFrom(head.position+head.rotation.rotateVector(Vector3(0f,0f,-1f)),null)-eye
        val yaw=atan2(-forward.x,-forward.z)
        val offset=ModelKeyboardPlacement.frontOffset(ModelKeyboardPlacement.INITIAL_DISTANCE)
        val position=eye+Vector3(sin(yaw)*offset.z,offset.y,cos(yaw)*offset.z)
        presentPose(ShellPose(position,scene.spatialFacing(position,eye)?:com.pico.spatial.core.math.Quat(),
            distanceScale.factor(length(position-eye))))
    }
    private fun checkPlacement(): Boolean {
        val current=pose?:return false
        val head=scene.placementPose()?:return false
        val headLocal=head.rotation.conjugate().rotateVector(root.convertPositionTo(Vector3.ZERO,null)-head.position)
        if(!ModelKeyboardPlacement.outsideView(headLocal))return true
        val eye=scene.owner.convertPositionFrom(head.position,null)
        val front=scene.owner.convertPositionFrom(head.position+head.rotation.rotateVector(ModelKeyboardPlacement.frontOffset(1f)),null)-eye
        val position=ModelKeyboardPlacement.recentered(current.position,eye,front)
        cancelDrag()
        presentPose(current.copy(position=position,rotation=scene.spatialFacing(position,eye)?:current.rotation))
        scene.focusKeyboard()
        return true
    }
    /** Same absolute mouse samples / event-driven hand deltas as a free window. */
    fun handle(key: Any,action: Int,point: Vector3,depth: ModelSpatialDepth.Sample?=null,
        pointer: Boolean=false,timeMillis: Long=SystemClock.uptimeMillis()): Boolean {
        if(scene.panels.entries[key]?.semanticKey!=HANDLE)return false
        if(action==MotionEvent.ACTION_CANCEL) {cancelDrag();return true}
        if(action==MotionEvent.ACTION_UP) {
            if(dragging) {
                viewer()?.let {if(mouse && mousePending)presentMouse(it)}
                motion?.release(if(mouse)mouseVelocity?.releaseVelocity()?:Vector3.ZERO else null)
                dragging=false;mouseVelocity=null
            }
            return true
        }
        val current=pose?:return true
        val eye=viewer()?:return true
        when(action) {
            MotionEvent.ACTION_DOWN -> if(!dragging) {
                motion=ModelSpatialDrag(current.position,point,current.scale,if(pointer)null else depth,
                    minimumDistance=.3f,maximumDistance=MAX_DISTANCE)
                mouse=pointer;samplePoint=point;mousePending=false;mouseSampleMillis=timeMillis
                mouseVelocity=motion?.takeIf {mouse}?.let {ModelMouseDragVelocity(it,timeMillis)}
                dragging=true
            }
            MotionEvent.ACTION_MOVE -> if(dragging) {
                val movement=motion?:return true
                if(mouse) {
                    if(timeMillis<mouseSampleMillis)return true
                    mouseSampleMillis=timeMillis
                    mouseVelocity?.sample(point,eye,current.scale,timeMillis,frameSeconds)
                    samplePoint=point;mousePending=true
                } else {
                    movement.move(point-samplePoint,eye,current.scale,frameSeconds,depth)
                    samplePoint=point;present(movement,eye)
                }
            }
            else -> return false
        }
        return true
    }
    private fun presentMouse(eye: Vector3) {
        val movement=motion?:return
        movement.point(samplePoint,eye,pose?.scale?:1f,frameSeconds)
        mousePending=false
        if(movement.followSettled)mouseVelocity?.reset(mouseSampleMillis)
        present(movement,eye)
    }
    fun dragDepth(key: Any,delta: Float): Boolean {
        if(scene.panels.entries[key]?.semanticKey!=HANDLE || !dragging || !mouse)return false
        val eye=viewer()?:return true
        if(mousePending)presentMouse(eye)
        motion?.let {it.depth(delta,eye);present(it,eye)}
        mouseVelocity?.reset(SystemClock.uptimeMillis())
        return true
    }
    private fun present(movement: ModelSpatialDrag,eye: Vector3) {
        val position=movement.position
        presentPose(ShellPose(position,scene.spatialFacing(position,eye)?:pose?.rotation?:com.pico.spatial.core.math.Quat(),
            distanceScale.factor(length(position-eye))))
    }
    private fun presentPose(value: ShellPose) {
        if(scene.setPanelTransform(root,value.position,Vector3(value.scale,value.scale,value.scale),value.rotation))scene.invalidateMasks()
        placed=true
    }
    fun dispose() {input.close();root.removeFromParent();root.destroy()}
    fun tick(time: Long) {
        val dt=if(lastFrame==0L)0f else (time-lastFrame)/1_000_000_000f
        lastFrame=time
        if(dt>0f)frameSeconds=dt
        if(!visible)return
        if(target!=scene.focused || scene.windows[target]==null)retarget(scene.focused)
        initializePose()
        if(!dragging && placementRequest==target && placementRequest!=null && checkPlacement())placementRequest=null
        val eye=viewer()?:return
        val movement=motion?:return
        if(dragging && mouse && dt>0f)presentMouse(eye)
        if(!dragging && !movement.settled) {movement.tick(dt,eye);present(movement,eye)}
    }
    companion object {
        const val BODY="spatial-keyboard-body"
        const val HANDLE="spatial-keyboard-handle"
        const val WIDTH=.5f
        const val BASE_SCALE=.56f
        const val MAX_DISTANCE=ModelWindowPlacement.DISTANCE_M-.5f
        private fun length(v: Vector3)=sqrt(v.x*v.x+v.y*v.y+v.z*v.z)
    }
}
