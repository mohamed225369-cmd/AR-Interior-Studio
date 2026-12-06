package com.interior.studio.core

import kotlin.math.abs

/** ADE20K DeepLab has 151 outputs: index 0 is void, 1=wall and 4=floor. */
object SemanticRules {
    const val WALL=1
    const val FLOOR=4
    const val CLASSES=151
    const val MAX_AGE_MS=1200L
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
    fun usable(ageMs:Long,translationSq:Float,quatDot:Float):Boolean =
        ageMs in 0..MAX_AGE_MS && translationSq.isFinite() && translationSq<=.12f*.12f &&
            quatDot.isFinite() && abs(quatDot)>=.9945f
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
