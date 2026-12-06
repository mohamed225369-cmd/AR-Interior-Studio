package com.interior.studio.ar

import android.media.Image
import android.opengl.GLES11Ext.GL_TEXTURE_EXTERNAL_OES
import android.opengl.GLES20.*
import android.opengl.Matrix
import com.google.ar.core.Coordinates2d
import com.google.ar.core.Frame
import com.interior.studio.core.Mesh
import com.interior.studio.core.SurfaceFinish
import com.interior.studio.core.TargetAccuracy
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.IdentityHashMap

internal fun floats(values:FloatArray):FloatBuffer =
    ByteBuffer.allocateDirect(values.size*4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(values); position(0) }

internal class Gpu {
    var cameraTexture=0; private set
    private var depthTexture=0
    private var semanticTexture=0
    private var semanticMode=0
    private var uploadedMask:IndoorMask?=null
    private var activeMask:IndoorMask?=null
    private var maskBytes:ByteBuffer?=null
    private var background=0
    private var scene=0
    private var depthBytes:ByteBuffer?=null
    private var depthWidth=0
    private var depthHeight=0
    private val quad=floats(floatArrayOf(-1f,-1f,1f,-1f,-1f,1f,1f,1f))
    private val uv=floats(FloatArray(8))
    private val ndc=floatArrayOf(-1f,-1f,1f,-1f,-1f,1f)
    private val corners=FloatArray(6)
    private val depthSamples=FloatArray(9)
    private val vp=FloatArray(16)
    private val mvp=FloatArray(16)
    private val mv=FloatArray(16)
    private val meshes=IdentityHashMap<Mesh,FloatBuffer>()
    private var planeBuffer:FloatBuffer?=null
    private fun polygonVertices(polygon:FloatBuffer):FloatBuffer {
        val poly=polygon.duplicate(); val n=poly.remaining()/2
        if((planeBuffer?.capacity() ?: 0)<n*3) {
            planeBuffer=ByteBuffer.allocateDirect(n*3*4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        }
        val out=planeBuffer!!
        out.clear()
        repeat(n) { out.put(poly.get()); out.put(0f); out.put(poly.get()) }
        out.flip()
        return out
    }
    var hasDepth=false; private set
    fun init() {
        meshes.clear(); depthBytes=null; depthWidth=0; depthHeight=0
        cameraTexture=texture(GL_TEXTURE_EXTERNAL_OES,GL_LINEAR)
        depthTexture=texture(GL_TEXTURE_2D,GL_NEAREST)
        semanticTexture=texture(GL_TEXTURE_2D,GL_LINEAR)
        uploadedMask=null; activeMask=null; maskBytes=null; semanticMode=0
        // Initialize all sampler bindings even before the first inference.
        glBindTexture(GL_TEXTURE_2D,semanticTexture)
        val blank=ByteBuffer.allocateDirect(2); blank.put(0.toByte()); blank.put(0.toByte()); blank.rewind()
        glTexImage2D(GL_TEXTURE_2D,0,GL_LUMINANCE_ALPHA,1,1,0,GL_LUMINANCE_ALPHA,GL_UNSIGNED_BYTE,blank)
        background=program(BACK_VERTEX,BACK_FRAGMENT)
        scene=program(SCENE_VERTEX,SCENE_FRAGMENT)
        glClearColor(.04f,.06f,.06f,1f)
        glEnable(GL_DEPTH_TEST)
    }
    private fun texture(target:Int, filter:Int):Int {
        val id=IntArray(1); glGenTextures(1,id,0); glBindTexture(target,id[0])
        glTexParameteri(target,GL_TEXTURE_MIN_FILTER,filter); glTexParameteri(target,GL_TEXTURE_MAG_FILTER,filter)
        glTexParameteri(target,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE); glTexParameteri(target,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE)
        return id[0]
    }
    private fun shader(type:Int, source:String):Int {
        val id=glCreateShader(type); glShaderSource(id,source); glCompileShader(id)
        val status=IntArray(1); glGetShaderiv(id,GL_COMPILE_STATUS,status,0)
        check(status[0]!=0) { glGetShaderInfoLog(id) }
        return id
    }
    private fun program(vertex:String,fragment:String):Int {
        val v=shader(GL_VERTEX_SHADER,vertex); val f=shader(GL_FRAGMENT_SHADER,fragment)
        val id=glCreateProgram(); glAttachShader(id,v); glAttachShader(id,f); glLinkProgram(id)
        val status=IntArray(1); glGetProgramiv(id,GL_LINK_STATUS,status,0)
        glDeleteShader(v); glDeleteShader(f)
        check(status[0]!=0) { glGetProgramInfoLog(id) }; return id
    }
    fun updateCoordinates(frame:Frame) {
        quad.position(0); uv.position(0)
        frame.transformCoordinates2d(Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES,quad,Coordinates2d.TEXTURE_NORMALIZED,uv)
        uv.position(0)
        frame.transformCoordinates2d(Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES,ndc,Coordinates2d.TEXTURE_NORMALIZED,corners)
    }
    fun noDepth() { hasDepth=false }
    fun uploadDepth(image:Image) {
        val w=image.width; val h=image.height; val plane=image.planes[0]; val src=plane.buffer
        val base=src.position()
        if(depthBytes?.capacity()!=w*h*2) depthBytes=ByteBuffer.allocateDirect(w*h*2)
        val out=depthBytes!!; out.clear()
        for(y in 0 until h) for(x in 0 until w) {
            val index=base+y*plane.rowStride+x*plane.pixelStride
            out.put(src.get(index)); out.put(src.get(index+1))
        }
        out.flip()
        glActiveTexture(GL_TEXTURE1); glBindTexture(GL_TEXTURE_2D,depthTexture)
        glPixelStorei(GL_UNPACK_ALIGNMENT,1)
        if(w!=depthWidth || h!=depthHeight) {
            glTexImage2D(GL_TEXTURE_2D,0,GL_LUMINANCE_ALPHA,w,h,0,GL_LUMINANCE_ALPHA,GL_UNSIGNED_BYTE,out)
            depthWidth=w; depthHeight=h
        } else glTexSubImage2D(GL_TEXTURE_2D,0,0,0,w,h,GL_LUMINANCE_ALPHA,GL_UNSIGNED_BYTE,out)
        hasDepth=true
    }
    fun depthAt(u:Float,v:Float):Float {
        val bytes=depthBytes ?: return 0f
        if(!hasDepth || !u.isFinite() || !v.isFinite() || u !in 0f..1f || v !in 0f..1f) return 0f
        val x=(u*depthWidth).toInt().coerceIn(0,depthWidth-1)
        val y=(v*depthHeight).toInt().coerceIn(0,depthHeight-1)
        var n=0
        for(dy in -1..1) for(dx in -1..1) {
            val xx=(x+dx).coerceIn(0,depthWidth-1)
            val yy=(y+dy).coerceIn(0,depthHeight-1)
            val index=(yy*depthWidth+xx)*2
            depthSamples[n++]=((bytes.get(index).toInt() and 255)+
                ((bytes.get(index+1).toInt() and 255) shl 8))*.001f
        }
        return TargetAccuracy.medianDepth(depthSamples)
    }
    fun setSemantic(mask:IndoorMask?,enabled:Boolean) {
        activeMask=if(enabled) mask else null
        semanticMode=if(!enabled) 0 else if(mask==null) 1 else 2
        if(mask==null || !enabled || mask===uploadedMask) return
        if(maskBytes?.capacity()!=mask.texture.size) maskBytes=ByteBuffer.allocateDirect(mask.texture.size)
        val buffer=maskBytes!!; buffer.clear(); buffer.put(mask.texture); buffer.flip()
        glActiveTexture(GL_TEXTURE2); glBindTexture(GL_TEXTURE_2D,semanticTexture)
        glPixelStorei(GL_UNPACK_ALIGNMENT,1)
        glTexImage2D(GL_TEXTURE_2D,0,GL_LUMINANCE_ALPHA,mask.width,mask.height,0,GL_LUMINANCE_ALPHA,GL_UNSIGNED_BYTE,buffer)
        uploadedMask=mask
    }
    fun drawBackground() {
        glDisable(GL_DEPTH_TEST); glDepthMask(false); glDisable(GL_BLEND)
        glUseProgram(background); glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_EXTERNAL_OES,cameraTexture)
        glUniform1i(glGetUniformLocation(background,"uCamera"),0)
        val p=glGetAttribLocation(background,"aPosition"); val t=glGetAttribLocation(background,"aUv")
        quad.position(0); uv.position(0)
        glEnableVertexAttribArray(p); glVertexAttribPointer(p,2,GL_FLOAT,false,0,quad)
        glEnableVertexAttribArray(t); glVertexAttribPointer(t,2,GL_FLOAT,false,0,uv)
        glDrawArrays(GL_TRIANGLE_STRIP,0,4)
        glDisableVertexAttribArray(p); glDisableVertexAttribArray(t)
        glDepthMask(true); glEnable(GL_DEPTH_TEST)
    }
    fun beginScene(view:FloatArray,projection:FloatArray,light:Float) {
        Matrix.multiplyMM(vp,0,projection,0,view,0)
        glUseProgram(scene)
        glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_EXTERNAL_OES,cameraTexture)
        glActiveTexture(GL_TEXTURE1); glBindTexture(GL_TEXTURE_2D,depthTexture)
        glActiveTexture(GL_TEXTURE2); glBindTexture(GL_TEXTURE_2D,semanticTexture)
        u1i("uCamera",0); u1i("uDepth",1); u1i("uHasDepth",if(hasDepth) 1 else 0)
        u1i("uSemantic",2); u1i("uSemanticMode",semanticMode)
        activeMask?.let { mask ->
            glUniformMatrix4fv(u("uMaskVp"),1,false,mask.sourceVp,0)
            glUniform4fv(u("uMaskRect"),1,mask.rect,0)
        }
        glUniform2f(u("uDepthStep"),1f/depthWidth.coerceAtLeast(1),1f/depthHeight.coerceAtLeast(1))
        glUniform2f(u("uUvOrigin"),corners[0],corners[1])
        glUniform2f(u("uUvX"),corners[2]-corners[0],corners[3]-corners[1])
        glUniform2f(u("uUvY"),corners[4]-corners[0],corners[5]-corners[1])
        glUniform1f(u("uLight"),light.coerceIn(.65f,1.35f))
    }
    private fun u(name:String)=glGetUniformLocation(scene,name)
    private fun u1i(name:String,value:Int)=glUniform1i(u(name),value)
    private fun matrices(view:FloatArray,model:FloatArray) {
        Matrix.multiplyMM(mvp,0,vp,0,model,0); Matrix.multiplyMM(mv,0,view,0,model,0)
        glUniformMatrix4fv(u("uMvp"),1,false,mvp,0)
        glUniformMatrix4fv(u("uMv"),1,false,mv,0)
        glUniformMatrix4fv(u("uModel"),1,false,model,0)
    }
    fun paint(view:FloatArray,model:FloatArray,polygon:FloatBuffer,finish:SurfaceFinish,semanticClass:Int) {
        if(semanticMode==1) return
        if(polygon.remaining()<6) return
        val vertices=polygonVertices(polygon); val n=vertices.remaining()/3
        matrices(view,model)
        u1i("uPaint",1); u1i("uFinish",finish.finish.shaderId); u1i("uSemanticClass",semanticClass)
        glUniform3fv(u("uTint"),1,finish.rgb,0); glUniform1f(u("uSelected"),0f)
        glUniform1f(u("uOpacity"),finish.opacity)
        glEnable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA); glDepthMask(false)
        val p=glGetAttribLocation(scene,"aPosition"); val normal=glGetAttribLocation(scene,"aNormal"); val color=glGetAttribLocation(scene,"aColor")
        glEnableVertexAttribArray(p); glVertexAttribPointer(p,3,GL_FLOAT,false,0,vertices)
        glDisableVertexAttribArray(normal); glVertexAttrib3f(normal,0f,1f,0f)
        glDisableVertexAttribArray(color); glVertexAttrib3f(color,1f,1f,1f)
        glDrawArrays(GL_TRIANGLE_FAN,0,n)
        glDisableVertexAttribArray(p); glDepthMask(true); glDisable(GL_BLEND)
    }
    fun guide(view:FloatArray,model:FloatArray,polygon:FloatBuffer,color:FloatArray,target:Boolean) {
        if(polygon.remaining()<6) return
        val vertices=polygonVertices(polygon); val n=vertices.remaining()/3
        matrices(view,model)
        u1i("uPaint",2); u1i("uFinish",0)
        glUniform3fv(u("uTint"),1,color,0)
        glEnable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA); glDepthMask(false)
        val p=glGetAttribLocation(scene,"aPosition")
        val normal=glGetAttribLocation(scene,"aNormal"); val c=glGetAttribLocation(scene,"aColor")
        glEnableVertexAttribArray(p); glVertexAttribPointer(p,3,GL_FLOAT,false,0,vertices)
        glDisableVertexAttribArray(normal); glVertexAttrib3f(normal,0f,1f,0f)
        glDisableVertexAttribArray(c); glVertexAttrib3f(c,1f,1f,1f)
        if(target) {
            glUniform1f(u("uGuideAlpha"),.14f)
            glDrawArrays(GL_TRIANGLE_FAN,0,n)
        }
        glUniform1f(u("uGuideAlpha"),if(target) .95f else .58f)
        glLineWidth(if(target) 3f else 1f)
        glDrawArrays(GL_LINE_LOOP,0,n)
        glLineWidth(1f)
        glDisableVertexAttribArray(p); glDepthMask(true); glDisable(GL_BLEND)
    }
    fun objectMesh(view:FloatArray,model:FloatArray,mesh:Mesh,selected:Boolean) {
        matrices(view,model); u1i("uPaint",0); u1i("uFinish",0)
        glUniform1f(u("uSelected"),if(selected) 1f else 0f)
        val buf=meshes.getOrPut(mesh) { floats(mesh.vertices) }
        val p=glGetAttribLocation(scene,"aPosition"); val n=glGetAttribLocation(scene,"aNormal"); val c=glGetAttribLocation(scene,"aColor")
        for((location,offset) in listOf(p to 0,n to 3,c to 6)) {
            buf.position(offset); glEnableVertexAttribArray(location); glVertexAttribPointer(location,3,GL_FLOAT,false,36,buf)
        }
        glDrawArrays(GL_TRIANGLES,0,mesh.count)
        for(location in listOf(p,n,c)) glDisableVertexAttribArray(location)
    }
    fun retainMeshes(active:Collection<Mesh>) {
        val keys=meshes.keys.iterator()
        while(keys.hasNext()) {
            val key=keys.next()
            if(active.none { it===key }) keys.remove()
        }
    }
    companion object {
        private const val BACK_VERTEX="""
            attribute vec2 aPosition;
            attribute vec2 aUv;
            varying mediump vec2 vUv;
            void main(){gl_Position=vec4(aPosition,0.0,1.0);vUv=aUv;}
        """
        private const val BACK_FRAGMENT="""
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            uniform samplerExternalOES uCamera;
            varying mediump vec2 vUv;
            void main(){gl_FragColor=texture2D(uCamera,vUv);}
        """
        private const val SCENE_VERTEX="""
            attribute vec3 aPosition;
            attribute vec3 aNormal;
            attribute vec3 aColor;
            uniform mat4 uMvp;
            uniform mat4 uMv;
            uniform mat4 uModel;
            uniform mat4 uMaskVp;
            varying vec4 vMaskClip;
            varying vec4 vClip;
            varying float vDepth;
            varying vec3 vNormal;
            varying vec3 vColor;
            varying vec2 vLocal;
            void main(){
                vec4 p=vec4(aPosition,1.0);
                vClip=uMvp*p; gl_Position=vClip;
                vMaskClip=uMaskVp*uModel*p;
                vDepth=-(uMv*p).z;
                vNormal=normalize((uModel*vec4(aNormal,0.0)).xyz);
                vColor=aColor; vLocal=aPosition.xz;
            }
        """
        private const val SCENE_FRAGMENT="""
            #extension GL_OES_EGL_image_external : require
            precision highp float;
            uniform samplerExternalOES uCamera;
            uniform sampler2D uDepth;
            uniform sampler2D uSemantic;
            uniform int uSemanticMode,uSemanticClass;
            uniform vec4 uMaskRect;
            uniform int uHasDepth;
            uniform int uPaint;
            uniform int uFinish;
            uniform vec3 uTint;
            uniform vec2 uUvOrigin,uUvX,uUvY,uDepthStep;
            uniform float uSelected,uLight,uGuideAlpha,uOpacity;
            varying vec4 vClip;
            varying vec4 vMaskClip;
            varying float vDepth;
            varying vec3 vNormal;
            varying vec3 vColor;
            varying vec2 vLocal;
            float realDepth(vec2 uv) {
                vec4 d=texture2D(uDepth,clamp(uv,vec2(0.0),vec2(1.0)));
                return (d.r*255.0+d.a*65280.0)*0.001;
            }
            float paintVisibility(float real,float expected) {
                if(real<0.001) return 1.0;
                float tolerance=max(0.085,expected*0.04);
                return 1.0-smoothstep(tolerance,tolerance*1.8,abs(real-expected));
            }
            void main(){
                vec2 ndc=vClip.xy/vClip.w;
                vec2 screen=ndc*0.5+0.5;
                vec2 uv=uUvOrigin+screen.x*uUvX+screen.y*uUvY;
                float visibility=1.0;
                if(uHasDepth==1 && all(greaterThanEqual(uv,vec2(0.0))) && all(lessThanEqual(uv,vec2(1.0)))){
                    float real=realDepth(uv);
                    if(uPaint==1) {
                        float central=paintVisibility(real,vDepth);
                        float neighbors=(
                            paintVisibility(realDepth(uv+vec2(uDepthStep.x,0.0)),vDepth)+
                            paintVisibility(realDepth(uv-vec2(uDepthStep.x,0.0)),vDepth)+
                            paintVisibility(realDepth(uv+vec2(0.0,uDepthStep.y)),vDepth)+
                            paintVisibility(realDepth(uv-vec2(0.0,uDepthStep.y)),vDepth))*0.25;
                        visibility=min(central,mix(central,neighbors,0.55));
                        if(visibility<0.02) discard;
                    } else {
                        float tolerance=max(0.075,vDepth*0.035);
                        if(real>0.001 && vDepth>real+tolerance) discard;
                    }
                }
                if(uPaint==2){
                    gl_FragColor=vec4(uTint,uGuideAlpha);
                }else if(uPaint==1){
                    if(uSemanticMode==1) discard;
                    if(uSemanticMode==2) {
                        if(vMaskClip.w<=0.0) discard;
                        vec2 prior=vMaskClip.xy/vMaskClip.w;
                        vec2 src=vec2(prior.x*0.5+0.5,0.5-prior.y*0.5);
                        if(any(lessThan(src,vec2(0.0))) || any(greaterThan(src,vec2(1.0)))) discard;
                        vec4 seg=texture2D(uSemantic,uMaskRect.xy+src*uMaskRect.zw);
                        float allowed=uSemanticClass==1?seg.r:(uSemanticClass==4?seg.a:0.0);
                        visibility*=smoothstep(0.60,0.95,allowed);
                        if(visibility<0.02) discard;
                    }
                    vec3 original=texture2D(uCamera,uv).rgb;
                    float luminance=dot(original,vec3(0.2126,0.7152,0.0722));
                    vec3 tint=uTint;
                    if(uFinish==1){
                        float board=step(0.97,fract(vLocal.x/0.18));
                        float grain=sin(vLocal.x*130.0+sin(vLocal.y*3.0)*2.0);
                        tint*=0.94+0.07*grain-0.24*board;
                    }else if(uFinish==2){
                        vec2 g=fract(vLocal/0.40);
                        float grout=max(step(0.985,g.x),step(0.985,g.y));
                        tint=mix(tint,vec3(0.36),grout);
                    }
                    vec3 shaded=clamp(tint*clamp(luminance/0.58,0.14,1.36),0.0,1.0);
                    float highlight=smoothstep(0.72,1.0,luminance)*0.28;
                    shaded=mix(shaded,vec3(luminance),highlight);
                    gl_FragColor=vec4(shaded,uOpacity*visibility);
                }else{
                    float diffuse=0.48+0.52*max(dot(normalize(vNormal),normalize(vec3(-0.35,0.85,0.4))),0.0);
                    vec3 base=mix(vColor,vec3(0.32,0.95,0.76),uSelected*0.16);
                    gl_FragColor=vec4(clamp(base*diffuse*uLight,0.0,1.0),1.0);
                }
            }
        """
    }
}
