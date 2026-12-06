package com.interior.studio.core

import kotlin.math.abs

/** Conservative targeting heuristics; not a measured confidence score. */
object TargetAccuracy {
    const val HOLD_MS=280L
    fun polygonArea(xz:FloatArray):Float {
        if(xz.size<6 || xz.size%2!=0 || xz.any { !it.isFinite() }) return 0f
        var sum=0.0
        var i=0
        while(i<xz.size) {
            val j=(i+2)%xz.size
            sum+=xz[i].toDouble()*xz[j+1]-xz[j].toDouble()*xz[i+1]
            i+=2
        }
        return (abs(sum)*.5).toFloat()
    }
    fun eligible(area:Float,distance:Float,frontFacing:Boolean):Boolean =
        area.isFinite() && area>=.035f && distance in .25f..8f && frontFacing

    /** Depth is camera-space Z, not ray length. Zero indicates no estimate. */
    fun depthMatches(surfaceZ:Float,observedZ:Float):Boolean {
        if(!surfaceZ.isFinite() || surfaceZ<=0f) return false
        if(!observedZ.isFinite() || observedZ<=0f) return true
        return abs(surfaceZ-observedZ)<=maxOf(.14f,surfaceZ*.065f)
    }
    fun medianDepth(samples:FloatArray):Float {
        val valid=samples.filter { it.isFinite() && it>0f }.sorted()
        return if(valid.size<3) 0f else valid[valid.size/2]
    }
}
class TargetHold<T> {
    private var target:T?=null
    private var since=0L
    fun observe(value:T?,now:Long):Boolean {
        if(value==null) { reset(); return false }
        if(target!=value || now<since) {
            target=value; since=now; return false
        }
        return now-since>=TargetAccuracy.HOLD_MS
    }
    fun reset() { target=null; since=0L }
}
