package com.interior.studio.core

import kotlin.math.abs

/** ADE20K DeepLab has 151 outputs: index 0 is void, 1=wall and 4=floor. */
object SemanticRules {
    const val WALL=1
    const val FLOOR=4
    const val CLASSES=151
    // Freshness starts when inference completes, but bound total capture age and pose drift.
    const val MAX_RESULT_AGE_MS=1800L
    const val MAX_CAPTURE_AGE_MS=8000L
    const val MAX_TRANSLATION_M=.18f
    const val MIN_QUAT_DOT=.9914f
    fun inferenceInterval(lastInferenceMs:Long):Long =
        (lastInferenceMs.coerceIn(0L,6000L)/3L).coerceIn(350L,2000L)
    fun acceptsTarget(hasMask:Boolean,maskMatches:Boolean):Boolean = !hasMask || maskMatches
    fun requiredClass(target:ScanTarget):Int = when(target) {
        ScanTarget.WALL -> WALL
        ScanTarget.UPWARD -> FLOOR
        ScanTarget.NONE -> 0
    }
    fun label(id:Int):String = when(id) {
        1 -> "wall"; 4 -> "floor"; 6 -> "ceiling"; 9 -> "window"
        11 -> "cabinet"; 13 -> "person"; 15 -> "door"; 16 -> "table"
        19 -> "curtain"; 20 -> "chair"; 23 -> "painting"; 24 -> "sofa"
        28 -> "mirror"; 29 -> "rug"; 0 -> "unknown"; else -> "other object"
    }
    fun usable(captureAgeMs:Long,resultAgeMs:Long,translationSq:Float,quatDot:Float):Boolean =
        captureAgeMs in 0..MAX_CAPTURE_AGE_MS && resultAgeMs in 0..MAX_RESULT_AGE_MS &&
            resultAgeMs<=captureAgeMs && translationSq.isFinite() && translationSq in 0f..(MAX_TRANSLATION_M*MAX_TRANSLATION_M) &&
            quatDot.isFinite() && abs(quatDot) in MIN_QUAT_DOT..1.001f
    fun majority(labels:ByteArray,width:Int,height:Int,u:Float,v:Float,required:Int):Boolean {
        if(required!=WALL && required!=FLOOR) return false
        if(width<1 || height<1 || labels.size!=width*height || !u.isFinite() || !v.isFinite() ||
            u !in 0f..1f || v !in 0f..1f) return false
        val cx=(u*width).toInt().coerceIn(0,width-1)
        val cy=(v*height).toInt().coerceIn(0,height-1)
        if((labels[cy*width+cx].toInt() and 255)!=required) return false
        var matching=0; var count=0
        for(y in maxOf(0,cy-1)..minOf(height-1,cy+1)) for(x in maxOf(0,cx-1)..minOf(width-1,cx+1)) {
            count++
            if((labels[y*width+x].toInt() and 255)==required) matching++
        }
        return matching*3>=count*2
    }
}
