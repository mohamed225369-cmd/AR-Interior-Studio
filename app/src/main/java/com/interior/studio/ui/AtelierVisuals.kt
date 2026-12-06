package com.interior.studio.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.View
import android.widget.ScrollView
import com.interior.studio.core.Finish

/** Small consistent line icons. No font glyph substitutions or emoji. */
enum class Glyph { PAINT, MATERIAL, FURNITURE, CAMERA, MORE, UNDO, CHECK, PLUS, GRIP, CHEVRON, PREVIEW }
class AtelierGlyph(private val glyph:Glyph,color:Int,private val pixels:Int):Drawable() {
    private val pen=Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color=color; style=Paint.Style.STROKE; strokeWidth=1.7f
        strokeCap=Paint.Cap.ROUND; strokeJoin=Paint.Join.ROUND
    }
    override fun getIntrinsicWidth()=pixels
    override fun getIntrinsicHeight()=pixels
    override fun setAlpha(alpha:Int) { pen.alpha=alpha; invalidateSelf() }
    override fun setColorFilter(filter:ColorFilter?) { pen.colorFilter=filter; invalidateSelf() }
    @Suppress("DEPRECATION")
    override fun getOpacity()=PixelFormat.TRANSLUCENT
    override fun draw(c:Canvas) {
        c.save(); c.translate(bounds.left.toFloat(),bounds.top.toFloat())
        c.scale(bounds.width()/24f,bounds.height()/24f)
        fun line(x:Float,y:Float,a:Float,b:Float)=c.drawLine(x,y,a,b,pen)
        fun path(vararg pts:Float) {
            val p=Path(); p.moveTo(pts[0],pts[1])
            var i=2; while(i<pts.size) { p.lineTo(pts[i],pts[i+1]); i+=2 }
            c.drawPath(p,pen)
        }
        fun rect(l:Float,t:Float,r:Float,b:Float,rad:Float=1.5f)=c.drawRoundRect(l,t,r,b,rad,rad,pen)
        when(glyph) {
            Glyph.PAINT -> { rect(3f,3.5f,17f,9.5f); path(17f,6.5f,21f,6.5f,21f,12f,12f,12f,12f,15f); rect(10f,15f,14f,22f) }
            Glyph.MATERIAL -> { path(2.5f,8f,12f,3f,21.5f,8f,12f,13f,2.5f,8f); path(3f,12f,12f,17f,21f,12f); path(3f,16f,12f,21f,21f,16f) }
            Glyph.FURNITURE -> { rect(5f,3.5f,19f,14f,3f); rect(2f,10f,6f,18.5f); rect(18f,10f,22f,18.5f); path(6f,14f,18f,14f); path(6f,18.5f,18f,18.5f); line(5f,19f,5f,21f); line(19f,19f,19f,21f) }
            Glyph.CAMERA -> { path(3f,7f,7f,7f,9f,4f,15f,4f,17f,7f,21f,7f,21f,20f,3f,20f,3f,7f); c.drawCircle(12f,13f,3.6f,pen) }
            Glyph.MORE -> { pen.style=Paint.Style.FILL; for(y in listOf(5f,12f,19f)) c.drawCircle(12f,y,1.5f,pen); pen.style=Paint.Style.STROKE }
            Glyph.UNDO -> { path(8f,5f,3f,10f,8f,15f); val p=Path(); p.moveTo(3f,10f); p.lineTo(14f,10f); p.cubicTo(22f,10f,22f,20f,14f,20f); c.drawPath(p,pen) }
            Glyph.CHECK -> path(5f,12f,10f,17f,20f,7f)
            Glyph.PLUS -> { line(5f,12f,19f,12f); line(12f,5f,12f,19f) }
            Glyph.GRIP -> line(4f,12f,20f,12f)
            Glyph.CHEVRON -> path(9f,5f,16f,12f,9f,19f)
            Glyph.PREVIEW -> { val p=Path(); p.moveTo(2f,12f); p.quadTo(12f,1f,22f,12f); p.quadTo(12f,23f,2f,12f); c.drawPath(p,pen); c.drawCircle(12f,12f,3f,pen) }
        }
        c.restore()
    }
}

/** Preview of the two actual procedural finishes, not an unsupported texture catalog. */
class FinishSample(private val kind:Finish,private val outline:Int,private val selected:Boolean):Drawable() {
    private val pen=Paint(Paint.ANTI_ALIAS_FLAG)
    private var opacity=255
    override fun setAlpha(alpha:Int) { opacity=alpha; invalidateSelf() }
    override fun setColorFilter(filter:ColorFilter?) { pen.colorFilter=filter; invalidateSelf() }
    @Suppress("DEPRECATION")
    override fun getOpacity()=PixelFormat.TRANSLUCENT
    override fun draw(c:Canvas) {
        val b=RectF(bounds)
        val radius=b.height()*.10f
        val clip=Path().apply { addRoundRect(b,radius,radius,Path.Direction.CW) }
        c.save(); c.clipPath(clip)
        fun color(rgb:Int) { pen.color=rgb; pen.alpha=opacity; pen.style=Paint.Style.FILL }
        if(kind==Finish.WOOD) {
            color(0xffa7794d.toInt()); c.drawRect(b,pen)
            for(i in 0..8) {
                val x=b.left+b.width()*i/9f
                color(if(i%2==0) 0xffbc9366.toInt() else 0xff92623d.toInt())
                c.drawRect(x,b.top,x+b.width()/9f,b.bottom,pen)
                color(0xff65442b.toInt()); c.drawRect(x,b.top,x+b.width()*.012f,b.bottom,pen)
            }
            for(i in 0..12) {
                val x=b.left+(i+.5f)*b.width()/13f
                color(0x445d402b); pen.alpha=60*opacity/255; pen.strokeWidth=1f
                c.drawLine(x,b.top,x+b.width()*.02f,b.bottom,pen)
            }
        } else {
            color(0xffc4beb0.toInt()); c.drawRect(b,pen)
            for(y in 0..2) for(x in 0..3) {
                val tile=RectF(b.left+x*b.width()/4,b.top+y*b.height()/3,
                    b.left+(x+1)*b.width()/4,b.top+(y+1)*b.height()/3)
                tile.inset(b.width()*.008f,b.width()*.008f)
                color(if((x+y)%3==0) 0xffd9d3c5.toInt() else 0xffcfc9ba.toInt())
                c.drawRect(tile,pen)
            }
        }
        c.restore()
        if(selected) {
            pen.color=outline; pen.style=Paint.Style.STROKE; pen.strokeWidth=b.height()*.06f; pen.alpha=opacity
            b.inset(pen.strokeWidth/2,pen.strokeWidth/2)
            c.drawRoundRect(b,radius,radius,pen)
        }
    }
}

class CappedToolScroll(context:Context):ScrollView(context) {
    override fun onMeasure(widthMeasureSpec:Int,heightMeasureSpec:Int) {
        val dm=resources.displayMetrics
        // Keep the camera center clear on compact phones, allowing for fixed tabs/actions and grip.
        val cap=minOf((280*dm.density).toInt(),(dm.heightPixels*.44f-174*dm.density).toInt()).coerceAtLeast((72*dm.density).toInt())
        val parentLimit=View.MeasureSpec.getSize(heightMeasureSpec)
        val maxHeight=if(View.MeasureSpec.getMode(heightMeasureSpec)==View.MeasureSpec.UNSPECIFIED) cap else minOf(cap,parentLimit)
        super.onMeasure(widthMeasureSpec,View.MeasureSpec.makeMeasureSpec(maxHeight,View.MeasureSpec.AT_MOST))
    }
}
