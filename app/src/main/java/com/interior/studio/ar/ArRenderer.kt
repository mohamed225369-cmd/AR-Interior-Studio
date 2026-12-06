package com.interior.studio.ar

import android.graphics.Bitmap
import android.opengl.GLES20.*
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import com.google.ar.core.Anchor
import com.google.ar.core.Frame
import com.google.ar.core.HitResult
import com.google.ar.core.LightEstimate
import com.google.ar.core.Plane
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import com.google.ar.core.exceptions.CameraNotAvailableException
import com.google.ar.core.exceptions.NotYetAvailableException
import com.interior.studio.core.Catalog
import com.interior.studio.core.EditMode
import com.interior.studio.core.Furniture
import com.interior.studio.core.Mesh
import com.interior.studio.core.SurfaceFinish
import com.interior.studio.core.TransformLimits
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicReference
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.hypot

/** All AR handles and scene mutations are confined to the GLSurfaceView thread. */
class ArRenderer(
    private val rotation:()->Int,
    private val status:(String)->Unit,
    private val snapshot:(Bitmap)->Unit
):GLSurfaceView.Renderer {
    @Volatile var session:Session?=null
    @Volatile var depthEnabled=false
    private var bound:Session?=null
    private val gpu=Gpu()
    private var width=1; private var height=1
    private var displayRotation=-1
    private var geometryDirty=true
    private val view=FloatArray(16)
    private val projection=FloatArray(16)
    private val model=FloatArray(16)
    private val vp=FloatArray(16)
    private val paints=LinkedHashMap<Plane,SurfaceFinish>()
    private data class Placed(var anchor:Anchor,val mesh:Mesh,var scale:Float=1f,var angle:Float=0f)
    private val objects=ArrayList<Placed>()
    private var selected:Placed?=null
    private var mode=EditMode.PAINT
    private var finish=SurfaceFinish(floatArrayOf(.76f,.80f,.73f))
    private val catalog=Furniture.entries.associateWith { Catalog.mesh(it) }
    private var chosen=catalog.getValue(Furniture.SOFA)
    private val pendingTap=AtomicReference<Pair<Float,Float>?>(null)
    private var capture=false
    private var lastStatus=""
    private var notice=""
    private var noticeUntil=0L
    fun tap(x:Float,y:Float) { pendingTap.set(x to y) }
    fun setFinish(value:SurfaceFinish) { finish=value; mode=EditMode.PAINT; notice="" }
    fun choose(kind:Furniture) { chosen=catalog.getValue(kind); mode=EditMode.PLACE; notice="" }
    fun chooseMesh(mesh:Mesh) { chosen=mesh; mode=EditMode.PLACE; notice="" }
    fun setMode(value:EditMode) { mode=value; notice="" }
    fun rotate(delta:Float) {
        selected?.let { it.angle=TransformLimits.rotation(it.angle,delta) } ?: notify("Select an object first")
    }
    fun scale(factor:Float) {
        selected?.let { it.scale=TransformLimits.scale(it.scale,factor) } ?: notify("Select an object first")
    }
    fun delete() {
        val item=selected ?: run { notify("Select an object first"); return }
        item.anchor.detach(); objects.remove(item); selected=null; trimMeshes()
    }
    fun next() {
        if(objects.isEmpty()) { notify("Place an object first"); return }
        selected=objects[(objects.indexOf(selected)+1)%objects.size]; mode=EditMode.SELECT
        notify("Object selected")
    }
    fun clear() {
        objects.forEach { it.anchor.detach() }; objects.clear(); paints.clear()
        selected=null; pendingTap.set(null); trimMeshes(); notify("Scene cleared")
    }
    fun requestSnapshot() { capture=true }
    private fun trimMeshes() { gpu.retainMeshes(objects.map { it.mesh }+chosen+catalog.values) }
    private fun notify(message:String) { notice=message; noticeUntil=System.currentTimeMillis()+2500L }
    private fun report(message:String) {
        if(message!=lastStatus) { lastStatus=message; status(message) }
    }
    override fun onSurfaceCreated(gl:GL10?,config:EGLConfig?) {
        gpu.init(); bound=null; geometryDirty=true
    }
    override fun onSurfaceChanged(gl:GL10?,w:Int,h:Int) {
        width=w.coerceAtLeast(1); height=h.coerceAtLeast(1); glViewport(0,0,width,height); geometryDirty=true
    }
    override fun onDrawFrame(gl:GL10?) {
        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
        val s=session ?: return
        if(bound!==s) { s.setCameraTextureName(gpu.cameraTexture); bound=s; geometryDirty=true }
        val r=rotation()
        if(geometryDirty || r!=displayRotation) {
            s.setDisplayGeometry(r,width,height); displayRotation=r; geometryDirty=false
        }
        val frame=try { s.update() } catch(_:CameraNotAvailableException) {
            report("Camera unavailable. Close and reopen the app."); return
        }
        if(frame.timestamp==0L) return
        gpu.updateCoordinates(frame); gpu.drawBackground()
        val camera=frame.camera
        if(camera.trackingState!=TrackingState.TRACKING) {
            pendingTap.set(null); report("Move slowly in a well-lit room to find surfaces"); return
        }
        camera.getViewMatrix(view,0); camera.getProjectionMatrix(projection,0,.05f,50f)
        Matrix.multiplyMM(vp,0,projection,0,view,0)
        gpu.noDepth()
        if(depthEnabled) try {
            val image=frame.acquireDepthImage16Bits()
            try { gpu.uploadDepth(image) } finally { image.close() }
        } catch(_:NotYetAvailableException) { /* Normal during initialization. */ }
        reconcilePlanes()
        pendingTap.getAndSet(null)?.let { handleTap(frame,it.first,it.second) }
        val estimate=frame.lightEstimate
        val light=if(estimate.state==LightEstimate.State.VALID) estimate.pixelIntensity else 1f
        gpu.beginScene(view,projection,light)
        for((plane,style) in paints) if(plane.trackingState==TrackingState.TRACKING) {
            plane.centerPose.toMatrix(model,0)
            gpu.paint(view,model,plane.polygon,style)
        }
        for(item in objects) if(item.anchor.trackingState==TrackingState.TRACKING) {
            matrix(item,model); gpu.objectMesh(view,model,item.mesh,item===selected)
        }
        val count=s.getAllTrackables(Plane::class.java).count { it.trackingState==TrackingState.TRACKING && it.subsumedBy==null }
        val instruction=when(mode) {
            EditMode.PAINT -> "Tap a wall or floor to apply finish"
            EditMode.ERASE_PAINT -> "Tap a painted surface to remove finish"
            EditMode.PLACE -> "Tap the detected floor to place furniture"
            EditMode.SELECT -> "Tap an object or use Next; rotate, resize, delete"
            EditMode.MOVE -> "Tap the floor to move selected object"
        }
        val depth=if(gpu.hasDepth) "Depth on" else if(depthEnabled) "Depth warming up" else "Depth unavailable"
        val current=if(System.currentTimeMillis()<noticeUntil) notice else if(count==0) "Scan walls and floor slowly" else instruction
        report(current+" • "+count+" surfaces • "+objects.size+" objects • "+depth)
        if(capture) { capture=false; takeSnapshot() }
    }
    private fun root(plane:Plane):Plane {
        var p=plane
        repeat(16) { p=p.subsumedBy ?: return p }
        return p
    }
    private fun reconcilePlanes() {
        for((plane,style) in paints.toList()) {
            val p=root(plane)
            if(p!=plane) { paints.remove(plane); paints.putIfAbsent(p,style) }
            else if(plane.trackingState==TrackingState.STOPPED) paints.remove(plane)
        }
        val stopped=objects.filter { it.anchor.trackingState==TrackingState.STOPPED }
        if(stopped.isNotEmpty()) {
            stopped.forEach { it.anchor.detach() }; objects.removeAll(stopped.toSet())
            if(selected in stopped) selected=null; trimMeshes()
        }
    }
    private fun planeHit(frame:Frame,x:Float,y:Float,floorOnly:Boolean):HitResult? =
        frame.hitTest(x,y).firstOrNull { hit ->
            val p=hit.trackable as? Plane
            p!=null && p.trackingState==TrackingState.TRACKING && p.isPoseInPolygon(hit.hitPose) &&
                (p.type==Plane.Type.HORIZONTAL_UPWARD_FACING || (!floorOnly && p.type==Plane.Type.VERTICAL))
        }
    private fun handleTap(frame:Frame,x:Float,y:Float) {
        when(mode) {
            EditMode.PAINT,EditMode.ERASE_PAINT -> {
                val hit=planeHit(frame,x,y,false) ?: run { notify("No tracked surface here; scan more"); return }
                val p=root(hit.trackable as Plane)
                if(mode==EditMode.ERASE_PAINT) { paints.remove(p); return }
                if(paints.size>=TransformLimits.MAX_PAINTS && p !in paints) { notify("Surface limit reached"); return }
                paints[p]=finish
            }
            EditMode.PLACE -> {
                if(objects.size>=TransformLimits.MAX_OBJECTS) { notify("Object limit reached"); return }
                val hit=planeHit(frame,x,y,true) ?: run { notify("Scan and tap an upward-facing surface"); return }
                try {
                    val item=Placed(hit.createAnchor(),chosen); objects.add(item); selected=item
                    mode=EditMode.SELECT; notify("Placed. Select Move to reposition.")
                } catch(e:RuntimeException) { notify("Could not anchor; try again") }
            }
            EditMode.SELECT -> select(x,y)
            EditMode.MOVE -> {
                val item=selected ?: run { notify("Select an object first"); return }
                val hit=planeHit(frame,x,y,true) ?: run { notify("Tap a detected floor"); return }
                try {
                    val newAnchor=hit.createAnchor(); item.anchor.detach(); item.anchor=newAnchor; mode=EditMode.SELECT
                } catch(e:RuntimeException) { notify("Could not move; try again") }
            }
        }
    }
    private fun matrix(item:Placed,out:FloatArray) {
        item.anchor.pose.toMatrix(out,0)
        Matrix.rotateM(out,0,item.angle,0f,1f,0f)
        Matrix.scaleM(out,0,item.scale,item.scale,item.scale)
    }
    private fun select(x:Float,y:Float) {
        var best:Placed?=null; var distance=Float.POSITIVE_INFINITY
        val world=FloatArray(4); val clip=FloatArray(4)
        for(item in objects) {
            if(item.anchor.trackingState!=TrackingState.TRACKING) continue
            matrix(item,model)
            Matrix.multiplyMV(world,0,model,0,floatArrayOf(0f,item.mesh.height/2,0f,1f),0)
            Matrix.multiplyMV(clip,0,vp,0,world,0)
            if(clip[3]<=0f) continue
            val sx=(clip[0]/clip[3]+1f)*width/2; val sy=(1f-clip[1]/clip[3])*height/2
            val d=hypot(x-sx,y-sy)
            val radius=(width*maxOf(item.mesh.width,item.mesh.height,item.mesh.depth)*item.scale/(2f*clip[3])).coerceIn(48f,width*.45f)
            if(d<=radius && d<distance) { distance=d; best=item }
        }
        selected=best; notify(if(best==null) "No object selected; use Next" else "Object selected")
    }
    private fun takeSnapshot() {
        val bytes=ByteBuffer.allocateDirect(width*height*4)
        glReadPixels(0,0,width,height,GL_RGBA,GL_UNSIGNED_BYTE,bytes)
        val pixels=IntArray(width*height)
        for(y in 0 until height) for(x in 0 until width) {
            val i=((height-1-y)*width+x)*4
            pixels[y*width+x]=((bytes.get(i+3).toInt() and 255) shl 24) or
                ((bytes.get(i).toInt() and 255) shl 16) or ((bytes.get(i+1).toInt() and 255) shl 8) or
                (bytes.get(i+2).toInt() and 255)
        }
        snapshot(Bitmap.createBitmap(pixels,width,height,Bitmap.Config.ARGB_8888))
    }
}
