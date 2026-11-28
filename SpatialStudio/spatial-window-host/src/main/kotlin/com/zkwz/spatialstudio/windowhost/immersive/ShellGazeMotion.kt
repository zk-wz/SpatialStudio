package com.zkwz.spatialstudio.windowhost

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sqrt

/** Visual feedback only: repeated presentation frames are not additional tracking samples. */
internal object ShellGazeDwell {
    const val MIN_NS = 160_000_000L
    const val STALE_NS = 250_000_000L
    fun reached(samples: Int, first: Long, last: Long, dwell: Long = MIN_NS) = samples >= 4 && last - first >= dwell
}

/** Presentation only. Samples are transient local-plane metres; no input target or focus lives here. */
internal class ShellGazeMotion {
    private val times=LongArray(64)
    private val xs=FloatArray(64)
    private val ys=FloatArray(64)
    private var first=0
    private var count=0
    private var sampledAt=0L
    private var frameAt=0L
    private var goalX=0f
    private var goalY=0f
    private var velocityX=0f
    private var velocityY=0f
    var x=0f;private set
    var y=0f;private set
    var visible=false;private set
    var stable=false;private set

    fun reset() {
        first=0;count=0;sampledAt=0L;frameAt=0L
        goalX=0f;goalY=0f;velocityX=0f;velocityY=0f;x=0f;y=0f
        visible=false;stable=false
    }

    /** Re-reading the same tracking sample on another display frame does not increase confidence. */
    fun sample(localX: Float,localY: Float,metresPerRadian: Float,time: Long) {
        if(!localX.isFinite() || !localY.isFinite() || !metresPerRadian.isFinite() || metresPerRadian<=0f || time<=0L) {
            reset();return
        }
        if(time<=sampledAt)return
        if(sampledAt!=0L && time-sampledAt>ShellGazeDwell.STALE_NS)reset()
        sampledAt=time
        while(count>0 && time-times[first]>WINDOW_NS) {first=(first+1)%times.size;count--}
        if(count==times.size) {first=(first+1)%times.size;count--}
        val tail=(first+count)%times.size
        times[tail]=time;xs[tail]=localX;ys[tail]=localY;count++
        stable=false
        if(!ShellGazeDwell.reached(count,times[first],time))return
        var sumX=0f;var sumY=0f
        for(i in 0 until count) {val index=(first+i)%times.size;sumX+=xs[index];sumY+=ys[index]}
        val meanX=sumX/count;val meanY=sumY/count
        val midpoint=times[first]+(time-times[first])/2
        var spread=0f;var olderX=0f;var olderY=0f;var olderCount=0
        var newerX=0f;var newerY=0f;var newerCount=0
        for(i in 0 until count) {
            val index=(first+i)%times.size
            val dx=xs[index]-meanX;val dy=ys[index]-meanY
            spread+=dx*dx+dy*dy
            if(times[index]<=midpoint) {olderX+=xs[index];olderY+=ys[index];olderCount++}
            else {newerX+=xs[index];newerY+=ys[index];newerCount++}
        }
        if(olderCount==0 || newerCount==0)return
        val driftX=newerX/newerCount-olderX/olderCount
        val driftY=newerY/newerCount-olderY/olderCount
        // Centroid drift, not instantaneous path speed: fixation jitter naturally reverses often.
        stable=sqrt(spread/count)/metresPerRadian<=SPREAD_RADIANS &&
            sqrt(driftX*driftX+driftY*driftY)/metresPerRadian<=DRIFT_RADIANS
        if(!stable)return
        // The window mean certifies fixation, but chasing it makes the dot trail the actual gaze.
        // Follow the newest stable sample; the critically damped motion still removes jitter.
        val latest=(first+count-1)%times.size
        val targetX=xs[latest];val targetY=ys[latest]
        if(!visible) {
            x=targetX;y=targetY;goalX=targetX;goalY=targetY
            velocityX=0f;velocityY=0f;visible=true
        } else {
            val targetDx=targetX-goalX;val targetDy=targetY-goalY
            if(sqrt(targetDx*targetDx+targetDy*targetDy)/metresPerRadian>DEADBAND_RADIANS) {
                goalX=targetX;goalY=targetY
            }
        }
    }

    fun advance(time: Long) {
        if(sampledAt==0L || time-sampledAt>ShellGazeDwell.STALE_NS) {reset();return}
        val dt=if(frameAt==0L)0f else (max(0L,time-frameAt)/1_000_000_000f).coerceAtMost(.05f)
        frameAt=time
        if(!visible || dt==0f)return
        // Analytic critically damped motion: no frame-count-dependent gain and no spring bounce.
        val decay=exp(-OMEGA*dt)
        val dx=x-goalX;val dy=y-goalY
        val stepX=(velocityX+OMEGA*dx)*dt;val stepY=(velocityY+OMEGA*dy)*dt
        x=goalX+(dx+stepX)*decay;y=goalY+(dy+stepY)*decay
        velocityX=(velocityX-OMEGA*stepX)*decay;velocityY=(velocityY-OMEGA*stepY)*decay
    }

    private companion object {
        const val WINDOW_NS=240_000_000L
        const val SPREAD_RADIANS=.010472f // 0.6 degrees, applied to windowed RMS rather than raw jitter.
        const val DRIFT_RADIANS=.007854f // 0.45 degrees between the two half-window centroids.
        const val DEADBAND_RADIANS=.003491f // 0.2 degrees: do not chase every fixation correction.
        const val OMEGA=9f
    }
}
