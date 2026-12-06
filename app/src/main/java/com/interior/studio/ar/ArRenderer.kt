package com.interior.studio.ar

import android.graphics.Bitmap
import android.content.Context
import android.os.SystemClock
import android.opengl.GLES20.*
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import com.google.ar.core.Anchor
import com.google.ar.core.Frame
import com.google.ar.core.Coordinates2d
import com.google.ar.core.Pose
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
import com.interior.studio.core.ScanStatus
import com.interior.studio.core.ScanStage
import com.interior.studio.core.ScanTarget
import com.interior.studio.core.DepthStatus
import com.interior.studio.core.ScanRules
import com.interior.studio.core.TargetAccuracy
import com.interior.studio.core.TargetHold
import com.interior.studio.core.SemanticRules
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicReference
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.hypot

/** All AR handles and scene mutations are confined to the GLSurfaceView thread. */
class ArRenderer(
    context:Context,
    private val rotation:()->Int,
    private val status:(ScanStatus)->Unit,
    private val snapshot:(Bitmap)->Unit
):GLSurfaceView.Renderer {
    @Volatile var session:Session?=null
    @Volatile var depthEnabled=false
    private var bound:Session?=null
    private val gpu=Gpu()
    private val segmenter=IndoorSegmenter(context)
    private var aiEnabled=true
    private var wasTracking=false
    private var trackingLostSince=0L
    private var lastReportedAt=-1000L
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
    private var lastStatus:ScanStatus?=null
    private var aimRequested=false
    private var guides=false
    private var preview=false
    private val hold=TargetHold<Plane>()
    private var readyPlane:Plane?=null
    private val samplePoint=FloatArray(2)
    private val sampleUv=FloatArray(2)
    private val worldPoint=FloatArray(4)
    private val cameraPoint=FloatArray(4)
    private data class PaintEdit(val plane:Plane,val previous:SurfaceFinish?)
    private val history=ArrayDeque<PaintEdit>()
    private var gpuReady=false
    private var gpuError=""
    private var notice=""
    private var noticeUntil=0L
    fun tap(x:Float,y:Float) { pendingTap.set(x to y) }
    fun applyAtAim() { aimRequested=true }
    fun setGuides(enabled:Boolean) { guides=enabled }
    fun setPreview(enabled:Boolean) { preview=enabled }
    fun setAi(enabled:Boolean) {
        if(aiEnabled!=enabled) { aiEnabled=enabled; segmenter.invalidate(); resetStatus() }
    }
    fun resetTracking() { segmenter.invalidate(); wasTracking=false; trackingLostSince=0L; resetStatus() }
    fun close() { segmenter.close() }
    fun resetStatus() { lastStatus=null; pendingTap.set(null); aimRequested=false; readyPlane=null; hold.reset() }
    fun undoPaint() {
        while(history.isNotEmpty()) {
            val change=history.removeLast()
            val plane=root(change.plane)
            if(plane.trackingState==TrackingState.STOPPED) continue
            if(change.previous==null) paints.remove(plane) else paints[plane]=change.previous
            notify("Last finish undone"); return
        }
        notify("No finish to undo")
    }
    private fun remember(plane:Plane) {
        if(history.size>=40) history.removeFirst()
        history.addLast(PaintEdit(plane,paints[plane]))
    }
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
        selected=null; history.clear(); resetStatus(); trimMeshes(); notify("Scene cleared")
    }
    fun requestSnapshot() { capture=true }
    private fun trimMeshes() { gpu.retainMeshes(objects.map { it.mesh }+chosen+catalog.values) }
    private fun notify(message:String) { notice=message; noticeUntil=System.currentTimeMillis()+2500L }
    private fun report(value:ScanStatus) {
        if(value==lastStatus) return
        val now=SystemClock.elapsedRealtime()
        // Prevent a flood of main-thread layout/status updates from camera-frame noise.
        if(lastStatus!=null && value.stage!=ScanStage.ERROR && now-lastReportedAt<180L) return
        lastStatus=value; lastReportedAt=now; status(value)
    }
    private fun currentNotice():String = if(System.currentTimeMillis()<noticeUntil) notice else ""
    private fun trackingHint(reason:String):String = when(reason) {
        "INSUFFICIENT_LIGHT" -> "Not enough light. Turn on a light and scan again."
        "EXCESSIVE_MOTION" -> "Moving too quickly. Slow down and keep the phone steady."
        "INSUFFICIENT_FEATURES" -> "Not enough visual detail. Aim toward corners, texture or furniture."
        "CAMERA_UNAVAILABLE" -> "Camera unavailable. Close other camera apps."
        "BAD_STATE" -> "Tracking interrupted. Reopen the app if it does not recover."
        else -> "Move slowly side to side and point at room corners."
    }
    override fun onSurfaceCreated(gl:GL10?,config:EGLConfig?) {
        gpuReady=false; gpuError=""; bound=null; geometryDirty=true; resetStatus()
        try { gpu.init(); gpuReady=true } catch(e:RuntimeException) {
            gpuError="Graphics initialization failed: "+(e.message?.take(140) ?: e.javaClass.simpleName)
        }
    }
    override fun onSurfaceChanged(gl:GL10?,w:Int,h:Int) {
        width=w.coerceAtLeast(1); height=h.coerceAtLeast(1); glViewport(0,0,width,height); geometryDirty=true
    }
    override fun onDrawFrame(gl:GL10?) {
        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
        val s=session ?: return
        if(!gpuReady) {
            if(gpuError.isNotEmpty()) report(ScanStatus(ScanStage.ERROR,gpuError,mode))
            return
        }
        if(bound!==s) { s.setCameraTextureName(gpu.cameraTexture); bound=s; geometryDirty=true; resetTracking() }
        val r=rotation()
        if(geometryDirty || r!=displayRotation) {
            s.setDisplayGeometry(r,width,height); displayRotation=r; geometryDirty=false
        }
        val frame=try { s.update() } catch(_:CameraNotAvailableException) {
            report(ScanStatus(ScanStage.ERROR,"Camera unavailable. Close and reopen the app.",mode)); return
        }
        if(frame.timestamp==0L) {
            report(ScanStatus(ScanStage.OPENING_CAMERA,"Waiting for the first camera frame.",mode)); return
        }
        gpu.updateCoordinates(frame); gpu.drawBackground()
        val camera=frame.camera
        if(camera.trackingState!=TrackingState.TRACKING) {
            val now=SystemClock.elapsedRealtime()
            if(wasTracking) {
                if(trackingLostSince==0L) trackingLostSince=now
                if(now-trackingLostSince>=700L) resetTracking()
            }
            pendingTap.set(null); aimRequested=false; hold.reset(); readyPlane=null
            report(ScanStatus(ScanStage.TRACKING,trackingHint(camera.trackingFailureReason.name),mode,
                objects=objects.size,depth=if(depthEnabled) DepthStatus.WARMING_UP else DepthStatus.NOT_SUPPORTED,
                aiStatus=if(aiEnabled) segmenter.status(null) else "AI off · geometry only"))
            return
        }
        camera.getViewMatrix(view,0); camera.getProjectionMatrix(projection,0,.05f,50f)
        Matrix.multiplyMM(vp,0,projection,0,view,0)
        wasTracking=true; trackingLostSince=0L
        val semantic=if(aiEnabled) segmenter.current(camera.pose) else null
        // Do not spend CPU on wall segmentation in furniture-only scenes.
        if(aiEnabled && (mode==EditMode.PAINT || paints.isNotEmpty())) segmenter.offer(frame,vp,width,height,camera.pose)
        // Never hide the entire paint layer while inference refreshes or is unavailable.
        // Geometry/depth remain active; a fresh, pose-compatible mask refines the edges.
        gpu.setSemantic(semantic,semantic!=null)
        gpu.noDepth()
        if(depthEnabled) try {
            val image=frame.acquireDepthImage16Bits()
            try { gpu.uploadDepth(image) } finally { image.close() }
        } catch(_:NotYetAvailableException) { /* Normal during initialization. */ }
        reconcilePlanes()
        val center=planeHit(frame,width/2f,height/2f,false)
        val targetPlane=(center?.trackable as? Plane)?.let { root(it) }
        val target=targetKind(targetPlane)
        val aiAccept=semanticAllows(center,target,semantic)
        val stable=hold.observe(targetPlane,SystemClock.elapsedRealtime())
        val previousReady=readyPlane
        readyPlane=if(stable && aiAccept) targetPlane else null
        pendingTap.getAndSet(null)?.let {
            if(mode==EditMode.SELECT) handleTap(frame,it.first,it.second)
            else {
                val tapped=planeHit(frame,it.first,it.second,false)
                val tappedPlane=(tapped?.trackable as? Plane)?.let { p -> root(p) }
                if(stable && tappedPlane!=null && tappedPlane==targetPlane && semanticAllows(tapped,target,semantic) &&
                    ScanRules.canApply(mode,target,tappedPlane in paints,selected!=null,objects.size,paints.size)) {
                    handleTap(frame,it.first,it.second,tapped)
                } else notify("Aim at the surface until the center target turns green")
            }
        }
        if(aimRequested) {
            aimRequested=false
            if(stable && aiAccept && previousReady!=null && previousReady==targetPlane &&
                ScanRules.canApply(mode,target,targetPlane!=null && targetPlane in paints,
                    selected!=null,objects.size,paints.size)) {
                handleTap(frame,width/2f,height/2f,center)
            } else notify("Hold the target steady until it turns green")
        }
        val estimate=frame.lightEstimate
        val light=if(estimate.state==LightEstimate.State.VALID) estimate.pixelIntensity else 1f
        gpu.beginScene(view,projection,light)
        val previewPlane=if(!capture && preview && stable && aiAccept && mode==EditMode.PAINT && (targetPlane!=null && (targetPlane in paints || paints.size<TransformLimits.MAX_PAINTS))) targetPlane else null
        for((plane,style) in paints) if(plane.trackingState==TrackingState.TRACKING && plane!=previewPlane) {
            plane.centerPose.toMatrix(model,0)
            gpu.paint(view,model,plane.polygon,style,SemanticRules.requiredClass(targetKind(plane)))
        }
        if(previewPlane!=null) {
            previewPlane.centerPose.toMatrix(model,0)
            gpu.paint(view,model,previewPlane.polygon,finish,SemanticRules.requiredClass(targetKind(previewPlane)))
        }
        for(item in objects) if(item.anchor.trackingState==TrackingState.TRACKING) {
            matrix(item,model); gpu.objectMesh(view,model,item.mesh,item===selected)
        }
        val planes=s.getAllTrackables(Plane::class.java).filter {
            it.trackingState==TrackingState.TRACKING && it.subsumedBy==null &&
                (it.type==Plane.Type.VERTICAL || it.type==Plane.Type.HORIZONTAL_UPWARD_FACING) &&
                it.polygon.remaining()>=6
        }
        val wallCount=planes.count { it.type==Plane.Type.VERTICAL }
        val upCount=planes.size-wallCount
        val painted=targetPlane!=null && targetPlane in paints
        val eligible=ScanRules.canApply(mode,target,painted,selected!=null,objects.size,paints.size)
        val ready=stable && eligible && aiAccept
        val stage=if(ready || mode==EditMode.SELECT) ScanStage.READY else ScanStage.SCANNING
        val depth=if(gpu.hasDepth) DepthStatus.ACTIVE else if(depthEnabled) DepthStatus.WARMING_UP else DepthStatus.NOT_SUPPORTED
        val stabilizing=eligible && aiAccept && !stable
        val detail=if(aiEnabled && mode==EditMode.PAINT && center!=null && !aiAccept) "AI sees another object here. Aim at a clear wall/floor or turn AI precision off."
        else if(stabilizing) "Hold steady to lock the surface" else
            ScanRules.guidance(mode,target,ready,selected!=null,painted,objects.size,paints.size)
        report(ScanStatus(stage,detail,mode,wallCount,upCount,objects.size,depth,target,painted,ready,currentNotice(),
            stabilizing,history.isNotEmpty(),selected!=null,((center?.distance ?: 0f)*10).toInt()*10,
            if(aiEnabled) segmenter.status(semantic) else "AI off · geometry only"))
        // Save only the edited camera scene, not the diagnostic outlines.
        if(capture) { capture=false; takeSnapshot() }
        if(guides) {
            for(plane in planes) {
                plane.centerPose.toMatrix(model,0)
                val color=if(plane.type==Plane.Type.VERTICAL) WALL_GUIDE else UPWARD_GUIDE
                gpu.guide(view,model,plane.polygon,color,false)
            }
        }
        if(targetPlane!=null && mode!=EditMode.SELECT && (guides || !ready || (!painted && previewPlane==null && mode==EditMode.PAINT) || mode!=EditMode.PAINT)) {
            targetPlane.centerPose.toMatrix(model,0)
            gpu.guide(view,model,targetPlane.polygon,if(ready) READY_GUIDE else WAIT_GUIDE,true)
        }
    }
    companion object {
        private val WALL_GUIDE=floatArrayOf(.31f,.66f,1f)
        private val UPWARD_GUIDE=floatArrayOf(.94f,.70f,.29f)
        private val READY_GUIDE=floatArrayOf(.25f,1f,.61f)
        private val WAIT_GUIDE=floatArrayOf(1f,.48f,.28f)
    }
    private fun semanticAllows(hit:HitResult?,target:ScanTarget,mask:IndoorMask?):Boolean {
        if(!aiEnabled || mode!=EditMode.PAINT) return true
        val pose=hit?.hitPose ?: return false
        return SemanticRules.acceptsTarget(mask!=null,
            mask?.allows(pose.tx(),pose.ty(),pose.tz(),SemanticRules.requiredClass(target))==true)
    }
    private fun targetKind(plane:Plane?):ScanTarget = when(plane?.type) {
        Plane.Type.VERTICAL -> ScanTarget.WALL
        Plane.Type.HORIZONTAL_UPWARD_FACING -> ScanTarget.UPWARD
        else -> ScanTarget.NONE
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
    private fun planeHit(frame:Frame,x:Float,y:Float,floorOnly:Boolean):HitResult? {
        val camera=frame.camera.pose
        // Use the nearest plane; do not skip foreground planes to select behind them.
        val hit=frame.hitTest(x,y).firstOrNull { h ->
            val p=h.trackable as? Plane
            p!=null && p.trackingState==TrackingState.TRACKING && p.isPoseInPolygon(h.hitPose) &&
                p.polygon.remaining()>=6
        } ?: return null
        val p=root(hit.trackable as Plane)
        if(p.trackingState!=TrackingState.TRACKING || !p.isPoseInPolygon(hit.hitPose)) return null
        if(p.type!=Plane.Type.VERTICAL && p.type!=Plane.Type.HORIZONTAL_UPWARD_FACING) return null
        if(floorOnly && p.type!=Plane.Type.HORIZONTAL_UPWARD_FACING) return null
        val poly=p.polygon.duplicate()
        val coords=FloatArray(poly.remaining()); poly.get(coords)
        val normal=p.centerPose.getTransformedAxis(1,1f)
        val front=(camera.tx()-hit.hitPose.tx())*normal[0]+(camera.ty()-hit.hitPose.ty())*normal[1]+
            (camera.tz()-hit.hitPose.tz())*normal[2]>.025f
        if(!TargetAccuracy.eligible(TargetAccuracy.polygonArea(coords),hit.distance,front)) return null
        if(gpu.hasDepth) {
            samplePoint[0]=x; samplePoint[1]=y
            frame.transformCoordinates2d(Coordinates2d.VIEW,samplePoint,Coordinates2d.TEXTURE_NORMALIZED,sampleUv)
            worldPoint[0]=hit.hitPose.tx(); worldPoint[1]=hit.hitPose.ty(); worldPoint[2]=hit.hitPose.tz(); worldPoint[3]=1f
            Matrix.multiplyMV(cameraPoint,0,view,0,worldPoint,0)
            if(!TargetAccuracy.depthMatches(-cameraPoint[2],gpu.depthAt(sampleUv[0],sampleUv[1]))) return null
        }
        return hit
    }
    private fun handleTap(frame:Frame,x:Float,y:Float,validatedHit:HitResult?=null) {
        when(mode) {
            EditMode.PAINT,EditMode.ERASE_PAINT -> {
                val hit=validatedHit ?: planeHit(frame,x,y,false) ?: run { notify("No reliable surface here; scan more"); return }
                val p=root(hit.trackable as Plane)
                if(mode==EditMode.ERASE_PAINT) {
                    if(p in paints) { remember(p); paints.remove(p); notify("Finish removed") }
                    else notify("No finish to erase here")
                    return
                }
                if(paints.size>=TransformLimits.MAX_PAINTS && p !in paints) { notify("Surface limit reached"); return }
                remember(p); paints[p]=finish; notify("Finish applied")
            }
            EditMode.PLACE -> {
                if(objects.size>=TransformLimits.MAX_OBJECTS) { notify("Object limit reached"); return }
                val hit=(validatedHit ?: planeHit(frame,x,y,true))?.takeIf { (it.trackable as? Plane)?.type==Plane.Type.HORIZONTAL_UPWARD_FACING } ?: run { notify("Scan and tap an upward-facing surface"); return }
                try {
                    val item=Placed(hit.trackable.createAnchor(Pose.makeTranslation(hit.hitPose.tx(),hit.hitPose.ty(),hit.hitPose.tz())),chosen); objects.add(item); selected=item
                    mode=EditMode.SELECT; notify("Placed. Select Move to reposition.")
                } catch(e:RuntimeException) { notify("Could not anchor; try again") }
            }
            EditMode.SELECT -> select(x,y)
            EditMode.MOVE -> {
                val item=selected ?: run { notify("Select an object first"); return }
                val hit=(validatedHit ?: planeHit(frame,x,y,true))?.takeIf { (it.trackable as? Plane)?.type==Plane.Type.HORIZONTAL_UPWARD_FACING } ?: run { notify("Tap a detected floor"); return }
                try {
                    val newAnchor=hit.trackable.createAnchor(Pose.makeTranslation(hit.hitPose.tx(),hit.hitPose.ty(),hit.hitPose.tz())); item.anchor.detach(); item.anchor=newAnchor; mode=EditMode.SELECT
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
