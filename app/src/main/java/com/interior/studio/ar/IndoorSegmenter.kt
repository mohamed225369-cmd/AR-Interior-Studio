package com.interior.studio.ar

import android.content.Context
import android.graphics.ImageFormat
import android.media.Image
import android.opengl.Matrix
import android.os.SystemClock
import com.google.ar.core.Coordinates2d
import com.google.ar.core.Frame
import com.google.ar.core.Pose
import com.google.ar.core.exceptions.NotYetAvailableException
import com.google.ar.core.exceptions.ResourceExhaustedException
import com.interior.studio.core.SemanticRules
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** Source-camera mask with its own projection. Never assume the current camera pixels match an old inference. */
internal class IndoorMask(
    val width:Int,val height:Int,val labels:ByteArray,val texture:ByteArray,
    val sourceVp:FloatArray,val rect:FloatArray,
    val translation:FloatArray,val quaternion:FloatArray,
    val capturedMs:Long,val completedMs:Long,val inferenceMs:Long,val generation:Long
) {
    fun usable(now:Long,pose:Pose,epoch:Long):Boolean {
        if(generation!=epoch) return false
        val t=pose.translation; val q=pose.rotationQuaternion
        var d=0f; var dot=0f
        for(i in 0..2) { val delta=t[i]-translation[i]; d+=delta*delta }
        for(i in 0..3) dot+=q[i]*quaternion[i]
        return SemanticRules.usable(now-capturedMs,now-completedMs,d,dot)
    }
    fun allows(x:Float,y:Float,z:Float,required:Int):Boolean {
        val clip=FloatArray(4)
        Matrix.multiplyMV(clip,0,sourceVp,0,floatArrayOf(x,y,z,1f),0)
        if(clip[3]<=0f) return false
        val u=(clip[0]/clip[3]+1f)*.5f
        val v=(1f-clip[1]/clip[3])*.5f
        if(u !in 0f..1f || v !in 0f..1f) return false
        return SemanticRules.majority(labels,width,height,rect[0]+u*rect[2],rect[1]+v*rect[3],required)
    }
}

/** One worker, at most one frame in flight, no network and no retained ARCore Image objects. */
internal class IndoorSegmenter(context:Context) {
    private val app=context.applicationContext
    private val executor=Executors.newSingleThreadExecutor()
    private val busy=AtomicBoolean(false)
    private val generation=AtomicLong(0)
    @Volatile private var closed=false
    @Volatile private var loaded=false
    @Volatile private var error:String?=null
    @Volatile private var latest:IndoorMask?=null
    private var lastCapture=-1000L
    private val lastCompleted=AtomicLong(-1000L)
    private val lastInference=AtomicLong(0L)
    @Volatile private var everCompleted=false
    private var interpreter:Interpreter?=null
    private var inputWidth=0
    private var inputHeight=0
    private var outputWidth=0
    private var outputHeight=0
    private var input:ByteBuffer?=null
    private var output:ByteBuffer?=null

    init {
        executor.execute {
            try {
                val data=app.assets.open("models/indoor_ade20k.tflite").use { it.readBytes() }
                require(data.size in 100000..50000000) { "Invalid model size" }
                val bytes=ByteBuffer.allocateDirect(data.size).order(ByteOrder.nativeOrder())
                bytes.put(data).rewind()
                val model=Interpreter(bytes,Interpreter.Options().setNumThreads(3).setUseXNNPACK(true))
                interpreter=model
                model.allocateTensors()
                val i=model.getInputTensor(0)
                val o=model.getOutputTensor(0)
                val a=i.shape(); val b=o.shape()
                require(model.inputTensorCount==1 && model.outputTensorCount==1 &&
                    i.dataType()==DataType.FLOAT32 && o.dataType()==DataType.FLOAT32 &&
                    a.size==4 && a[0]==1 && a[3]==3 &&
                    b.size==4 && b[0]==1 && b[3]==SemanticRules.CLASSES &&
                    a[1] in 32..513 && a[2] in 32..513 && b[1] in 16..513 && b[2] in 16..513) {
                    "Unsupported ADE20K tensor contract"
                }
                inputHeight=a[1]; inputWidth=a[2]; outputHeight=b[1]; outputWidth=b[2]
                input=ByteBuffer.allocateDirect(i.numBytes()).order(ByteOrder.nativeOrder())
                output=ByteBuffer.allocateDirect(o.numBytes()).order(ByteOrder.nativeOrder())
                loaded=true
            } catch(e:Exception) { error=e.message?.take(90) ?: "Model initialization failed" }
            catch(_:LinkageError) { error="LiteRT native runtime unavailable" }
        }
    }

    fun invalidate() { generation.incrementAndGet(); latest=null; lastCapture=-1000L }
    fun current(pose:Pose):IndoorMask? =
        latest?.takeIf { it.usable(SystemClock.elapsedRealtime(),pose,generation.get()) }
    fun status(mask:IndoorMask?):String = when {
        error!=null -> "Surface mode · AI unavailable"
        !loaded -> "Surface mode · AI starting"
        mask!=null -> "AI assisted · "+(mask.inferenceMs/100*100)+" ms"
        !everCompleted -> "Surface mode · first AI analysis"
        else -> "Surface mode · refreshing AI"
    }
    fun diagnostics():String = error ?: if(everCompleted) "Last inference "+lastInference.get()+" ms" else "No completed inference yet"

    private data class PlaneData(val data:ByteArray,val rowStride:Int,val pixelStride:Int)
    private data class CameraInput(
        val width:Int,val height:Int,val y:PlaneData,val u:PlaneData,val v:PlaneData,
        val uv:FloatArray,val viewportWidth:Int,val viewportHeight:Int,
        val vp:FloatArray,val translation:FloatArray,val quaternion:FloatArray,
        val captured:Long,val epoch:Long
    )
    private fun plane(image:Image.Plane):PlaneData {
        val buffer=image.buffer.duplicate()
        val bytes=ByteArray(buffer.remaining()); buffer.get(bytes)
        return PlaneData(bytes,image.rowStride,image.pixelStride)
    }

    /** Called only on GL thread: transform while Frame is current, copy YUV and close before returning. */
    fun offer(frame:Frame,vp:FloatArray,width:Int,height:Int,pose:Pose) {
        val now=SystemClock.elapsedRealtime()
        if(closed || !loaded || error!=null || now-lastCapture<350L ||
            now-lastCompleted.get()<SemanticRules.inferenceInterval(lastInference.get()) ||
            !busy.compareAndSet(false,true)) return
        lastCapture=now
        val epoch=generation.get()
        val job=try {
            val uv=FloatArray(6)
            frame.transformCoordinates2d(Coordinates2d.VIEW_NORMALIZED,floatArrayOf(0f,0f,1f,0f,0f,1f),
                Coordinates2d.IMAGE_NORMALIZED,uv)
            val image=frame.acquireCameraImage()
            try {
                require(image.format==ImageFormat.YUV_420_888 && image.planes.size==3) { "Unsupported camera image" }
                CameraInput(image.width,image.height,plane(image.planes[0]),plane(image.planes[1]),plane(image.planes[2]),
                    uv,width,height,vp.copyOf(),pose.translation,pose.rotationQuaternion,now,epoch)
            } finally { image.close() }
        } catch(_:NotYetAvailableException) { busy.set(false); return }
        catch(_:ResourceExhaustedException) { busy.set(false); return }
        catch(e:Exception) { busy.set(false); error=e.message?.take(90) ?: "Camera input failed"; return }
        try {
            executor.execute {
                try {
                    if(!closed && generation.get()==job.epoch) {
                        val result=infer(job)
                        lastInference.set(result.inferenceMs)
                        lastCompleted.set(result.completedMs)
                        everCompleted=true
                        if(!closed && generation.get()==job.epoch) latest=result
                    }
                } catch(e:Exception) {
                    if(!closed) error=e.message?.take(90) ?: "Inference failed"
                } finally { busy.set(false) }
            }
        } catch(_:java.util.concurrent.RejectedExecutionException) { busy.set(false) }
    }

    private fun value(p:PlaneData,x:Int,y:Int):Int {
        val index=y*p.rowStride+x*p.pixelStride
        return if(index in p.data.indices) p.data[index].toInt() and 255 else 128
    }
    private fun infer(job:CameraInput):IndoorMask {
        val start=SystemClock.elapsedRealtime()
        val sourceAspect=job.viewportWidth.toFloat()/job.viewportHeight.coerceAtLeast(1)
        val tensorAspect=inputWidth.toFloat()/inputHeight
        val sx=minOf(1f,sourceAspect/tensorAspect)
        val sy=minOf(1f,tensorAspect/sourceAspect)
        val ox=(1f-sx)*.5f; val oy=(1f-sy)*.5f
        val source=input ?: error("Input not ready"); source.clear()
        for(y in 0 until inputHeight) for(x in 0 until inputWidth) {
            val u=((x+.5f)/inputWidth-ox)/sx
            val v=((y+.5f)/inputHeight-oy)/sy
            if(u !in 0f..1f || v !in 0f..1f) {
                source.putFloat(0f); source.putFloat(0f); source.putFloat(0f); continue
            }
            val iu=job.uv[0]+u*(job.uv[2]-job.uv[0])+v*(job.uv[4]-job.uv[0])
            val iv=job.uv[1]+u*(job.uv[3]-job.uv[1])+v*(job.uv[5]-job.uv[1])
            if(iu !in 0f..1f || iv !in 0f..1f) {
                source.putFloat(0f); source.putFloat(0f); source.putFloat(0f); continue
            }
            val px=(iu*job.width).toInt().coerceIn(0,job.width-1)
            val py=(iv*job.height).toInt().coerceIn(0,job.height-1)
            val l=1.164f*(value(job.y,px,py)-16)
            val cb=value(job.u,px/2,py/2)-128
            val cr=value(job.v,px/2,py/2)-128
            source.putFloat((l+1.596f*cr).coerceIn(0f,255f)/127.5f-1f)
            source.putFloat((l-.392f*cb-.813f*cr).coerceIn(0f,255f)/127.5f-1f)
            source.putFloat((l+2.017f*cb).coerceIn(0f,255f)/127.5f-1f)
        }
        source.rewind()
        val dest=output ?: error("Output not ready"); dest.clear()
        interpreter?.run(source,dest) ?: error("Model not ready")
        dest.rewind()
        val logits=dest.asFloatBuffer()
        val labels=ByteArray(outputWidth*outputHeight)
        val texture=ByteArray(labels.size*2)
        for(i in labels.indices) {
            var best=0; var score=Float.NEGATIVE_INFINITY
            for(k in 0 until SemanticRules.CLASSES) {
                val v=logits.get()
                if(v>score) { score=v; best=k }
            }
            labels[i]=best.toByte()
            texture[i*2]=if(best==SemanticRules.WALL) 255.toByte() else 0
            texture[i*2+1]=if(best==SemanticRules.FLOOR) 255.toByte() else 0
        }
        val completed=SystemClock.elapsedRealtime()
        return IndoorMask(outputWidth,outputHeight,labels,texture,job.vp,floatArrayOf(ox,oy,sx,sy),
            job.translation,job.quaternion,job.captured,completed,completed-start,job.epoch)
    }

    fun close() {
        closed=true; generation.incrementAndGet(); latest=null
        // Close on the same worker after any running native invocation.
        try { executor.execute { interpreter?.close(); interpreter=null } }
        catch(_:java.util.concurrent.RejectedExecutionException) { }
        executor.shutdown()
    }
}
