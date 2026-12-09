package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.*

/** PLANAR DragComponent consumer recovered from the supplied WorldSpace firmware. */
internal class ModelSpatialDrag(initialPosition: Vector3,grabPoint: Vector3,initialScale: Float,depthSample: ModelSpatialDepth.Sample?=null,
    private val minimumDistance: Float=ModelWindowLimits.MIN_DISTANCE_M,
    private val maximumDistance: Float=ModelWindowLimits.MAX_DISTANCE_M,
    private val profile: ModelDistanceProfile=ModelDistanceProfile.WINDOW) {
    var position=initialPosition; private set
    private var runtimePoint=grabPoint
    val inputPoint get()=runtimePoint
    private var depth=depthSample?.let {ModelSpatialDepth(grabPoint,it,maximumDistance,profile)}
    private var target=grabPoint
    val targetPoint get()=target
    private var filtered=grabPoint
    val displayedGrab get() = filtered
    private var anchor=(initialPosition-grabPoint)/initialScale
    private var direction=Vector3.ZERO
    private var speed=0f
    val speedMetersPerSecond get()=speed
    enum class StopReason { NONE, RELEASE_THRESHOLD, CANCELLED, BOUNDARY, DECAYED }
    var stopReason=StopReason.NONE;private set
    var boundaryContacts=0;private set
    var lastBoundarySide=0;private set
    var followSettled=true;private set
    private var released=false
    var settled=false; private set

    /** Position is solved once by the grip. Turning the displayed front must not translate it. */
    inline fun alignedPose(current: ShellPose, scale: Float, designTurn: Quat? = null,
        facing: (Vector3) -> Quat?): ShellPose {
        val base = facing(position)
        val rotation = if (base == null) current.rotation else designTurn?.let { base.times(it).normalize() } ?: base
        return ShellPose(position, rotation, scale)
    }

    /** One real mouse packet, including unchanged positions which the SDK drag detector filters out. */
    fun point(value: Vector3,viewer: Vector3,scale: Float,frameSeconds: Float,followWeight: Float=.3f) {
        move(value-runtimePoint,viewer,scale,frameSeconds,followWeight=followWeight)
    }

    /** Use detector reach from its own stream. Its absolute start includes travel since pointer Down. */
    fun beginHandGesture(current: Vector3?,sample: ModelSpatialDepth.Sample?,frameSeconds: Float): Vector3? {
        observeHand(sample,frameSeconds)
        return current?.minus(runtimePoint)
    }

    /** A detector packet below click slop still belongs to the hand stream, not to pointer Down. */
    fun observeHand(sample: ModelSpatialDepth.Sample?,frameSeconds: Float) {
        if(depth==null && sample!=null)depth=ModelSpatialDepth(target,sample,maximumDistance,profile)
        val radial=depth ?: return
        val previous=radial.pivot
        radial.observe(sample,frameSeconds)
        if(radial.pivot!=previous)filtered+=radial.pivot-previous
    }

    /** Native next-step displacement from the CURRENT displayed state; does not advance the follow filter. */
    fun velocityForMousePoint(value: Vector3,viewer: Vector3,scale: Float,frameSeconds: Float): Vector3 {
        if(released || !finite(value) || !finite(viewer) || !scale.isFinite() || scale<=0f || frameSeconds<=0f || !frameSeconds.isFinite())return Vector3.ZERO
        val nextTarget=correctedTarget(value,value-runtimePoint,viewer,scale)?:return Vector3.ZERO
        val next=bounded(filtered+(nextTarget-filtered)*.3f+anchor*scale,viewer)
        return (next-position)/frameSeconds
    }

    /** delta is the runtime's location3D change in owner meters, not raw hand motion. */
    fun move(delta: Vector3,viewer: Vector3,scale: Float,frameSeconds: Float,depthSample: ModelSpatialDepth.Sample?=null,followWeight: Float=.3f) {
        if(released || !finite(delta) || !finite(viewer) || !scale.isFinite() || scale<=0f)return
        val raw=runtimePoint+delta
        if(!finite(raw))return
        runtimePoint=raw
        if(depth==null && depthSample!=null)depth=ModelSpatialDepth(target,depthSample,maximumDistance,profile)
        val offset=anchor*scale
        val radial=depth
        target=if(radial==null) correctedTarget(raw,delta,viewer,scale) ?: return else {
            // Physical reach already supplies the absolute grab radius; do not re-integrate it.
            val previousPivot=radial.pivot
            val input=radial.map(raw,depthSample,frameSeconds)
            if(!finite(input))return
            // Follow the relative grab, not the motion of the observer's coordinate frame.
            if(radial.pivot!=previousPivot)filtered+=radial.pivot-previousPivot
            bounded(input+offset,viewer)-offset
        }
        follow(offset,viewer,frameSeconds,followWeight)
    }

    /** A captured ray with an explicit wheel depth is already a target; do not amplify it again. */
    fun followPoint(grab: Vector3,viewer: Vector3,scale: Float,frameSeconds: Float,followWeight: Float=.3f) {
        if(released || !finite(grab) || !finite(viewer) || !scale.isFinite() || scale<=0f)return
        runtimePoint=grab
        val offset=anchor*scale
        target=bounded(grab+offset,viewer)-offset
        follow(offset,viewer,frameSeconds,followWeight)
    }

    /** Resolve a blocked movement at the actual grip; keep the last raw SDK input sample. */
    fun constrainTo(center: Vector3, grip: Vector3, scale: Float) {
        position=center
        anchor=(center-grip)/scale
        target=grip
        filtered=grip
        depth?.constrainTo(grip)
        speed=0f
        direction=Vector3.ZERO
        followSettled=true
    }

    private fun follow(offset: Vector3,viewer: Vector3,frameSeconds: Float,followWeight: Float) {
        filtered+=(target-filtered)*followWeight.coerceIn(0f,1f)
        val next=bounded(filtered+offset,viewer)
        val movement=next-position
        val distance=length(movement)
        // Compare the actual step, as native onDragging does; a target residual may be stuck at one ULP.
        val epsilon=Math.ulp(1f)
        followSettled=abs(movement.x)<=epsilon && abs(movement.y)<=epsilon && abs(movement.z)<=epsilon
        speed=if(frameSeconds>0f && frameSeconds.isFinite())distance/frameSeconds else 0f
        direction=if(distance>.00001f)movement/distance else Vector3.ZERO
        position=next
        filtered=position-offset
    }

    private fun correctedTarget(input: Vector3,inputDelta: Vector3,viewer: Vector3,scale: Float): Vector3? {
        val ray=input-viewer
        val radius=length(ray)
        if(!radius.isFinite() || radius<.00001f)return null
        val gain=minOf(1f,length(target-viewer)/radius)
        val proposed=target+inputDelta*gain
        val offset=anchor*scale
        return bounded(viewer+ray*(length(proposed-viewer)/radius)+offset,viewer)-offset
    }

    fun release(measuredVelocity: Vector3?=null) {
        if(released)return
        measuredVelocity?.let {
            speed=if(finite(it))length(it)else 0f
            direction=if(speed>.00001f)it/speed else Vector3.ZERO
        }
        released=true
        speed=if(speed>=2f && speed.isFinite())minOf(speed,20f)else 0f
        settled=speed==0f
        stopReason=if(settled)StopReason.RELEASE_THRESHOLD else StopReason.NONE
    }
    fun cancel() {released=true;speed=0f;settled=true;stopReason=StopReason.CANCELLED}
    fun tick(frameSeconds: Float,viewer: Vector3) {
        if(!released || settled || frameSeconds<=0f || !frameSeconds.isFinite())return
        val next=position+direction*(speed*frameSeconds)
        position=bounded(next,viewer)
        var blocked=false
        if(position!=next) {
            boundaryContacts++
            lastBoundarySide=if(length(next-viewer)>maximumDistance)1 else -1
            val normal=unit(position-viewer)?:return cancel()
            val radial=dot(direction,normal)
            // A radial limit constrains only velocity entering the forbidden region, not all motion.
            val forbidden=if(lastBoundarySide>0)maxOf(radial,0f)else minOf(radial,0f)
            val tangent=direction-normal*forbidden
            val retained=length(tangent)
            speed*=retained
            direction=if(retained>.00001f)tangent/retained else Vector3.ZERO
            blocked=retained<=.00001f
        }
        speed*=.9f // Native update attenuates once per display frame, not per second.
        if(blocked || speed<.01f) {
            stopReason=if(blocked)StopReason.BOUNDARY else StopReason.DECAYED
            speed=0f;settled=true
        }
    }

    private fun bounded(point: Vector3,viewer: Vector3): Vector3 {
        val offset=point-viewer
        val distance=length(offset)
        if(distance<.00001f)return position
        if(distance>=minimumDistance && distance<=maximumDistance)return point
        // Leaning toward an idle object can put it inside the near limit before pickup.
        // Permit recovery toward the legal interval, never teleport away on the first inward step.
        val current=length(position-viewer)
        val limited=distance.coerceIn(minOf(minimumDistance,current),maxOf(maximumDistance,current))
        return viewer+offset*(limited/distance)
    }
    companion object {
        /** Raw pointer Down provides hit geometry only. Only the detector can establish hand reach. */
        fun fromPointerHit(position: Vector3, hit: Vector3, scale: Float, pivot: Vector3?,
            profile: ModelDistanceProfile = ModelDistanceProfile.WINDOW) =
            ModelSpatialDrag(position,hit,scale,pivot?.let { ModelSpatialDepth.Sample(null,it) }, profile = profile)
        private fun finite(v: Vector3)=v.x.isFinite() && v.y.isFinite() && v.z.isFinite()
        private fun length(v: Vector3)=sqrt(dot(v,v))
        private fun dot(a: Vector3,b: Vector3)=a.x*b.x+a.y*b.y+a.z*b.z
        private fun cross(a: Vector3,b: Vector3)=Vector3(a.y*b.z-a.z*b.y,a.z*b.x-a.x*b.z,a.x*b.y-a.y*b.x)
        private fun unit(v: Vector3)=length(v).takeIf {it>.00001f && it.isFinite()}?.let {v/it}

        /** Native planar pitch/roll weighting is spatial, with no extra rotation delay. */
        private val defaultPitch=listOf(-30f,-10f,15f,30f)
        fun facing(position: Vector3,viewer: Vector3,headForward: Vector3,headUp: Vector3,
            pitchDegrees: List<Float> = defaultPitch, standardUp: Boolean = false): Quat? {
            val direction=unit(position-viewer)?:return null
            val heading=unit(Vector3(headForward.x,0f,headForward.z))
            val horizontal=unit(Vector3(direction.x,0f,direction.z))
                ?: if(standardUp) heading ?: Vector3(0f,0f,-1f) else return null
            val headHorizontal=heading ?: if(standardUp) horizontal else return null
            val upAngle=acos(direction.y.coerceIn(-1f,1f))*180f/PI.toFloat()
            val behind=dot(direction,headHorizontal)<0f
            val pitch=if(behind) {if(upAngle<90f)upAngle+90f else upAngle-270f}else 90f-upAngle
            fun weight(lowOuter: Float,lowInner: Float,highInner: Float,highOuter: Float)=when {
                pitch<lowInner -> ((lowInner-pitch)/(lowInner-lowOuter)).coerceIn(0f,1f)
                pitch>highInner -> ((pitch-highInner)/(highOuter-highInner)).coerceIn(0f,1f)
                else -> 0f
            }
            val forward=unit(slerp(horizontal,direction,weight(pitchDegrees[0],pitchDegrees[1],pitchDegrees[2],pitchDegrees[3])))?:return null
            val worldUp=Vector3(0f,1f,0f)
            val right=if(standardUp) unit(cross(horizontal,worldUp))?:return null else {
                val up=unit(slerp(worldUp,unit(headUp)?:worldUp,weight(-70f,-40f,30f,50f)))?:return null
                unit(cross(forward,up))?:return null
            }
            val y=cross(right,forward)
            val z=forward*-1f
            return rotationFromBasis(right,y,z)
        }
        internal fun rotationFromBasis(right: Vector3, y: Vector3, z: Vector3): Quat {
            val trace=right.x+y.y+z.z
            // Quaternion from the orthonormal columns [right, up, backward].
            val rotation=when {
                trace>0f -> {val s=sqrt(trace+1f)*2f;Quat((y.z-z.y)/s,(z.x-right.z)/s,(right.y-y.x)/s,s/4f)}
                right.x>y.y && right.x>z.z -> {val s=sqrt(1f+right.x-y.y-z.z)*2f;Quat(s/4f,(y.x+right.y)/s,(z.x+right.z)/s,(y.z-z.y)/s)}
                y.y>z.z -> {val s=sqrt(1f+y.y-right.x-z.z)*2f;Quat((y.x+right.y)/s,s/4f,(z.y+y.z)/s,(z.x-right.z)/s)}
                else -> {val s=sqrt(1f+z.z-right.x-y.y)*2f;Quat((z.x+right.z)/s,(z.y+y.z)/s,s/4f,(right.y-y.x)/s)}
            }
            return rotation.normalize()
        }
        private fun slerp(a: Vector3,b: Vector3,t: Float): Vector3 {
            if(t<=0f)return a
            if(t>=1f)return b
            val angle=acos(dot(a,b).coerceIn(-1f,1f))
            val sine=sin(angle)
            if(abs(sine)<.00001f)return unit(a*(1f-t)+b*t)?:a
            return a*(sin((1f-t)*angle)/sine)+b*(sin(t*angle)/sine)
        }
    }
}
