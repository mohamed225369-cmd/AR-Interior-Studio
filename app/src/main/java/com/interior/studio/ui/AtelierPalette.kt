package com.interior.studio.ui

import kotlin.math.pow

enum class Appearance { SYSTEM, LIGHT, DARK;
    companion object {
        fun fromSaved(value:String?):Appearance = entries.firstOrNull { it.name==value } ?: SYSTEM
    }
    fun dark(systemDark:Boolean):Boolean = when(this) {
        SYSTEM -> systemDark
        LIGHT -> false
        DARK -> true
    }
}

enum class AtelierTool { PAINT, MATERIAL, FURNITURE }

/** Architectural sample-book tones; independently chosen pairs, not inverted light colors. */
data class AtelierPalette(
    val isDark:Boolean,
    val surface:Int,
    val raised:Int,
    val text:Int,
    val muted:Int,
    val accent:Int,
    val onAccent:Int,
    val line:Int,
    val warning:Int,
    val focus:Int
) {
    companion object {
        val Light=AtelierPalette(false,0xfff7f5ef.toInt(),0xffeae8e0.toInt(),0xff22251f.toInt(),
            0xff5d6258.toInt(),0xff515e3d.toInt(),0xfffffdf6.toInt(),0xffcbc9bf.toInt(),
            0xff844b25.toInt(),0xff515e3d.toInt())
        val Dark=AtelierPalette(true,0xff22231f.toInt(),0xff2d2f29.toInt(),0xfff1efe7.toInt(),
            0xffbbbdb2.toInt(),0xffb8c49b.toInt(),0xff24291c.toInt(),0xff50534a.toInt(),
            0xffedbf8a.toInt(),0xffb8c49b.toInt())
        fun resolve(dark:Boolean):AtelierPalette = if(dark) Dark else Light
        fun contrast(a:Int,b:Int):Double {
            fun luminance(c:Int):Double {
                fun channel(n:Int):Double {
                    val v=n/255.0
                    return if(v<=.04045) v/12.92 else ((v+.055)/1.055).pow(2.4)
                }
                return .2126*channel((c shr 16) and 255)+.7152*channel((c shr 8) and 255)+.0722*channel(c and 255)
            }
            val x=luminance(a); val y=luminance(b)
            return (maxOf(x,y)+.05)/(minOf(x,y)+.05)
        }
    }
}
