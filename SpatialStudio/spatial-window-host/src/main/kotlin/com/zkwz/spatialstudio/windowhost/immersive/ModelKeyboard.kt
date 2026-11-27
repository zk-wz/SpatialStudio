package com.zkwz.spatialstudio.windowhost

import android.os.SystemClock
import android.view.MotionEvent
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlin.math.*

/** One Stage-owned device: its input target is a business editor, never its own panel. */
internal class ModelKeyboard(private val scene: ImmersiveScene) : ModelTitleDepthTarget {
    var visible by mutableStateOf(false);private set
    private val transform=TransformComponent()
    val root=Entity().also {it.enabled=false;it.components.set(transform);scene.owner.addChild(it)}
    var placed by mutableStateOf(false);private set
    val pose: ShellPose? get()=if(placed)ShellPose(transform.position,transform.quaternion,transform.scaleVector.x)else null
    val input=SpatialKeyboardInput(scene.activity,
        enabled={visible && target!=null && target==scene.focused},
        chineseState={scene.inputMethod==LinuxInputMethod.BUILTIN},
        deliverKey={scene.dispatchKeyboardEvent(it)},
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
    private var mouseInput: ModelMouseDragInput?=null
    private var titlePivot: Vector3?=null
    private var titleDepthMotion: ModelTitleDepthMotion?=null
    private var lastFrame=0L
    private var frameSeconds=1f/90f
    private val recall = ModelWindowRecall.BELOW
    private val distanceScale=ModelDistanceScale(REFERENCE_DISTANCE,BASE_SCALE)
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
        visible=false;root.enabled=false;scene.retireKeyboardTitle();cancelDrag()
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
    fun cancelDrag() {dragging=false;motion?.cancel();motion=null;mouseInput=null;titleDepthMotion=null;titlePivot=null;mouse=false}
    fun isHandle(key: Any)=scene.panels.entries[key]?.semanticKey==HANDLE
    fun localPivot(point: Vector3,eye: Vector3)=pose?.let {ModelTitleDepthMotion.localPivot(it,eye,point,0f)}
    fun beginMouseDrag(point: Vector3,pivot: Vector3?,timeMillis: Long) {
        if(dragging && mouse)return
        val current=pose?:return
        titleDepthMotion=null
        motion=ModelSpatialDrag(current.position,point,current.scale,null,minimumDistance=MIN_DISTANCE,maximumDistance=MAX_DISTANCE)
        mouseInput=motion?.let {ModelMouseDragInput(it,point,timeMillis)}
        mouse=true;titlePivot=pivot;dragging=true;samplePoint=point
    }
    fun mousePoint(point: Vector3,timeMillis: Long) {
        if(!dragging || !mouse || titleDepthMotion!=null)return
        mouseInput?.record(point,timeMillis,false,pose?.scale?:1f,frameSeconds,::viewer)
    }
    fun endDrag() {
        if(!dragging)return
        if(titleDepthMotion==null) {
            viewer()?.let {if(mouse && mouseInput?.pending==true)presentMouse(it)}
            motion?.release(if(mouse)mouseInput?.releaseVelocity()?:Vector3.ZERO else null)
        }
        dragging=false;mouseInput=null;titlePivot=null
    }
    private fun initializePose() {
        if(pose!=null)return
        val head=scene.placementPose()?:return
        val eye=viewer()?:return
        val forward=scene.owner.convertPositionFrom(head.position+head.rotation.rotateVector(Vector3(0f,0f,-1f)),null)-eye
        val yaw=atan2(-forward.x,-forward.z)
        val offset=recall.frontOffset(INITIAL_DISTANCE)
        val position=eye+Vector3(sin(yaw)*offset.z,offset.y,cos(yaw)*offset.z)
        presentPose(ShellPose(position,scene.spatialFacing(position,eye)?:com.pico.spatial.core.math.Quat(),
            distanceScale.factor(length(position-eye))))
    }
    private fun checkPlacement(): Boolean {
        val current=pose?:return false
        val head=scene.placementPose()?:return false
        val recalled=scene.recallPose(current, recall, head)?:return true
        cancelDrag()
        presentPose(recalled)
        scene.focusKeyboard()
        return true
    }
    /** Same absolute mouse samples / event-driven hand deltas as a free window. */
    fun handle(key: Any,action: Int,point: Vector3,depth: ModelSpatialDepth.Sample?=null,
        pointer: Boolean=false,timeMillis: Long=SystemClock.uptimeMillis()): Boolean {
        if(!isHandle(key))return false
        if(action==MotionEvent.ACTION_CANCEL) {cancelDrag();return true}
        if(action==MotionEvent.ACTION_UP) {
            endDrag()
            return true
        }
        val current=pose?:return true
        val eye=viewer()?:return true
        when(action) {
            MotionEvent.ACTION_DOWN -> if(!dragging) {
                if(pointer)beginMouseDrag(point,localPivot(point,eye),timeMillis)
                else {
                    titleDepthMotion=null
                    motion=ModelSpatialDrag(current.position,point,current.scale,depth,
                        minimumDistance=MIN_DISTANCE,maximumDistance=MAX_DISTANCE)
                    mouse=false;mouseInput=null;samplePoint=point;dragging=true
                }
            }
            MotionEvent.ACTION_MOVE -> if(dragging) {
                val movement=motion?:return true
                if(mouse) {
                    mousePoint(point,timeMillis)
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
        mouseInput?.present(eye,pose?.scale?:1f,frameSeconds)?:return
        present(movement,eye)
    }
    override fun adjustDepth(wheelUnits: Float): Boolean? {
        if(!dragging || !mouse || !wheelUnits.isFinite())return null
        val depth=titleDepthMotion?:run {
            val pivot=titlePivot?:return null
            val current=pose?:return null
            scene.beginTitleDepthMotion(current,pivot,MIN_DISTANCE,MAX_DISTANCE)?.also {
                titleDepthMotion=it;motion=null;mouseInput=null
            }?:return null
        }
        return depth.queue(wheelUnits)
    }
    override fun moveTitleDepth(relative: Offset,cursorRay: () -> ModelTitleCursorRay?) =
        titleDepthMotion?.pointerMove(relative,cursorRay)==true
    override fun moveTitleDepthFromWheel(cursor: ModelTitleCursorRay) =
        titleDepthMotion?.continuedWheelPosition(cursor)==true
    override val titleLimitedCursorCorrections get()=titleDepthMotion?.limitedCursorCorrections?:0
    override fun clearProjectedTitlePointer() {titleDepthMotion?.clearProjectedPointer()}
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
        if(!dragging && titleDepthMotion==null && placementRequest==target && placementRequest!=null && checkPlacement())placementRequest=null
        titleDepthMotion?.let {depth ->
            if(dt>0f && !depth.settled)presentPose(depth.advance(dt))
            if(!dragging && depth.settled)titleDepthMotion=null
            return
        }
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
        const val MIN_DISTANCE=.3f
        const val MAX_DISTANCE=ModelWindowPlacement.DISTANCE_M-.5f
        private const val REFERENCE_DISTANCE = .45f
        private const val INITIAL_DISTANCE = .9f
        private fun length(v: Vector3)=sqrt(v.x*v.x+v.y*v.y+v.z*v.z)
    }
}
