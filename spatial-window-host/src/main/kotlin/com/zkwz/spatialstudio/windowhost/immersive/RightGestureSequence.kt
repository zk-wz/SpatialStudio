package com.zkwz.spatialstudio.windowhost

internal data class RightGestureScore(val start:Long,val direction:GestureDirection,val travel:Float,val probability:Float)
internal data class RightGestureTick(val frame:GestureMotionFrame,val scores:List<RightGestureScore>)

/** A single direction competition and consumed open-hand episode, shared by live and replay. */
internal class RightGestureSequence(private val parameters:RightGestureParameters) {
    private class Pending(val began:Long,var last:Long,var best:RightGestureScore)
    private var previous:Long?=null
    private var pending:Pending?=null
    private var consumed=false
    private var emitted=Long.MIN_VALUE
    private var closing:Long?=null
    private var minimumStart=Long.MIN_VALUE
    fun reset() {previous=null;pending=null;consumed=false;emitted=Long.MIN_VALUE;closing=null;minimumStart=Long.MIN_VALUE}
    fun accept(tick:RightGestureTick):GestureDirection? {
        val f=tick.frame;val time=f.sampleNs
        if(f.point==null || f.right==null || f.manipulation) {reset();return null}
        previous?.let {if(time<=it)return null;if(time-it>ShellHandTracking.SAMPLE_TIMEOUT_NS)reset()}
        previous=time
        if(consumed) {
            val ext=f.pinch?.fingerExtension
            if(time-emitted>=400_000_000L && ext!=null && ext<parameters.closeExtension) {
                if(closing==null)closing=time
                if(time-closing!!>=30_000_000L) {consumed=false;minimumStart=closing!!;pending=null}
            } else closing=null
            return null
        }
        val best=tick.scores.filter {it.start>=minimumStart && it.travel>=parameters.minimumTravel && it.probability>=parameters.confidence}
            .maxByOrNull {it.probability+.04f*minOf(it.travel/.4f,1f)}
        if(best!=null) {
            val old=pending
            if(old==null || old.best.direction!=best.direction) pending=Pending(time,time,best)
            else {old.last=time;if(best.probability>old.best.probability || best.travel>=old.best.travel)old.best=best}
        }
        val active=pending?:return null
        if(time-active.last>80_000_000L) {pending=null;return null}
        if(time-active.began<parameters.confirmationMs*1_000_000L)return null
        pending=null;consumed=true;closing=null;emitted=time
        return active.best.direction
    }
    fun phase()=when {consumed->"consuming_open_episode";pending!=null->"direction_confirmation";else->"observing"}
}

internal class RightHandGestureRecognizer(private val parameters:RightGestureParameters=RightGestureParameters(),
    private val classifier:RightGestureWeights=RightGestureWeights.trained) {
    private val features=RightGestureFeatures()
    private val sequence=RightGestureSequence(parameters)
    fun reset() {features.reset();sequence.reset()}
    fun accept(frame:GestureMotionFrame,observer:((Map<String,Any?>)->Unit)?=null):GestureDirection? {
        val tick=prepareTick(features,frame,classifier);val result=sequence.accept(tick)
        observer?.invoke(mapOf("phase" to sequence.phase(),"model_id" to classifier.id,
            "reason" to if(frame.manipulation) "active_window_manipulation" else if(result!=null) "matched" else "observing",
            "score" to tick.scores.maxOfOrNull {it.probability},"direction" to result?.name))
        return result
    }
    companion object {
        @JvmOverloads fun prepare(frames:List<GestureMotionFrame>,classifier:RightGestureWeights=RightGestureWeights.trained):List<RightGestureTick> {
            val features=RightGestureFeatures();return frames.map {prepareTick(features,it,classifier)}
        }
        private fun prepareTick(features:RightGestureFeatures,frame:GestureMotionFrame,classifier:RightGestureWeights):RightGestureTick {
            return RightGestureTick(frame,features.accept(frame).map {RightGestureScore(it.started,it.direction,it.travel,classifier.probability(it.features))})
        }
    }
}
