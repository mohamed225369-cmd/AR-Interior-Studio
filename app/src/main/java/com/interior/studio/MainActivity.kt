package com.interior.studio

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.*
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.Session
import com.interior.studio.ar.ArRenderer
import com.interior.studio.core.*
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors

class MainActivity:Activity() {
    private lateinit var surface:GLSurfaceView
    private lateinit var renderer:ArRenderer
    private lateinit var status:TextView
    private lateinit var controls:LinearLayout
    private lateinit var retry:Button
    private var session:Session?=null
    private var installRequested=false
    private var permissionRequested=false
    private var running=false
    private val worker=Executors.newSingleThreadExecutor()
    private val dark=Color.rgb(20,32,30)
    private val accent=Color.rgb(143,227,197)
    private fun dp(n:Int)=(n*resources.displayMetrics.density).toInt()
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        renderer=ArRenderer({ windowManager.defaultDisplay.rotation },
            { message -> runOnUiThread { status.text=message } },
            { bitmap -> if(!worker.isShutdown) worker.execute { save(bitmap) } else bitmap.recycle() })
        surface=GLSurfaceView(this).apply {
            setEGLContextClientVersion(2)
            setEGLConfigChooser(8,8,8,8,24,0)
            preserveEGLContextOnPause=true
            setRenderer(renderer)
            renderMode=GLSurfaceView.RENDERMODE_CONTINUOUSLY
            setOnTouchListener { v,event ->
                if(event.action==MotionEvent.ACTION_UP) { v.performClick(); renderer.tap(event.x,event.y) }
                true
            }
        }
        val root=FrameLayout(this)
        root.addView(surface,FrameLayout.LayoutParams(-1,-1))
        val top=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL; setPadding(dp(14),dp(10),dp(14),dp(10))
            background=rounded(Color.argb(224,20,32,30),18)
        }
        top.addView(TextView(this).apply { text="INTERIOR STUDIO  /  LIVE"; textSize=13f; setTextColor(accent); typeface=Typeface.DEFAULT_BOLD })
        status=TextView(this).apply { text="Starting camera…"; textSize=13f; setTextColor(Color.WHITE) }
        top.addView(status)
        retry=button("Retry camera") { startAr() }.apply { visibility=View.GONE }
        top.addView(retry)
        root.addView(top,FrameLayout.LayoutParams(-1,-2,Gravity.TOP).apply { setMargins(dp(12),dp(12),dp(12),0) })
        controls=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL; setPadding(dp(10),dp(8),dp(10),dp(8))
            background=rounded(Color.argb(238,20,32,30),20)
        }
        label("01  /  SURFACE FINISH")
        row {
            swatch("Sage",floatArrayOf(.55f,.70f,.59f))
            swatch("Sand",floatArrayOf(.84f,.71f,.54f))
            swatch("White",floatArrayOf(.91f,.92f,.89f))
            swatch("Blue",floatArrayOf(.35f,.53f,.76f))
            swatch("Rose",floatArrayOf(.78f,.51f,.49f))
            addView(button("Wood") { edit { setFinish(SurfaceFinish(floatArrayOf(.65f,.42f,.24f),Finish.WOOD)) } })
            addView(button("Tile") { edit { setFinish(SurfaceFinish(floatArrayOf(.76f,.77f,.72f),Finish.TILE)) } })
            addView(button("Erase") { edit { setMode(EditMode.ERASE_PAINT) } })
        }
        label("02  /  FURNITURE")
        row {
            for(kind in Furniture.entries) addView(button(kind.name.lowercase().replaceFirstChar { it.uppercase() }) { edit { choose(kind) } })
            addView(button("Import OBJ") {
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    type="*/*"; addCategory(Intent.CATEGORY_OPENABLE)
                },102)
            })
        }
        row {
            addView(button("Select") { edit { setMode(EditMode.SELECT) } })
            addView(button("Next") { edit { next() } })
            addView(button("Move") { edit { setMode(EditMode.MOVE) } })
            addView(button("↶ 15°") { edit { rotate(-15f) } })
            addView(button("↷ 15°") { edit { rotate(15f) } })
            addView(button("− Size") { edit { scale(.9f) } })
            addView(button("+ Size") { edit { scale(1.1f) } })
            addView(button("Delete") { edit { delete() } })
        }
        row {
            addView(button("Save image") { edit { requestSnapshot() } })
            addView(button("Reset") {
                AlertDialog.Builder(this@MainActivity).setTitle("Clear this scene?")
                    .setMessage("All live edits and placed objects will be removed.")
                    .setNegativeButton("Cancel",null).setPositiveButton("Clear") { _,_->edit { clear() } }.show()
            })
            addView(button("Help") {
                AlertDialog.Builder(this@MainActivity).setTitle("How to use")
                    .setMessage("Move slowly around a textured, well-lit room. Pick a finish and tap a detected wall or floor. Choose furniture and tap an upward-facing plane. Select or cycle objects, then move, rotate, resize or delete. Save image exports the camera view. Depth is optional; paint may extend over real objects when depth is unavailable. Edits last for this AR session.")
                    .setPositiveButton("OK",null).show()
            })
        }
        root.addView(controls,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM).apply { setMargins(dp(8),0,dp(8),dp(10)) })
        root.setOnApplyWindowInsetsListener { v,insets ->
            @Suppress("DEPRECATION")
            v.setPadding(insets.systemWindowInsetLeft,insets.systemWindowInsetTop,insets.systemWindowInsetRight,insets.systemWindowInsetBottom)
            insets
        }
        setContentView(root)
    }
    private fun rounded(color:Int,radius:Int)=GradientDrawable().apply { setColor(color); cornerRadius=dp(radius).toFloat() }
    private fun button(title:String,action:()->Unit)=Button(this).apply {
        text=title; textSize=12f; isAllCaps=false; minHeight=dp(42); minimumHeight=dp(42)
        minWidth=0; minimumWidth=0; setPadding(dp(12),0,dp(12),0)
        setTextColor(Color.WHITE); background=rounded(Color.rgb(45,63,58),12)
        layoutParams=LinearLayout.LayoutParams(-2,dp(42)).apply { setMargins(dp(3),dp(3),dp(3),dp(3)) }
        setOnClickListener { action() }
    }
    private fun label(text:String) { controls.addView(TextView(this).apply {
        this.text=text; textSize=10f; typeface=Typeface.DEFAULT_BOLD; setTextColor(accent); setPadding(dp(4),dp(4),0,0)
    }) }
    private fun row(content:LinearLayout.()->Unit) {
        val strip=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; content() }
        controls.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled=false; addView(strip) })
    }
    private fun LinearLayout.swatch(name:String,rgb:FloatArray) {
        addView(button(name) { edit { setFinish(SurfaceFinish(rgb)) } }.apply {
            background=rounded(Color.rgb((rgb[0]*255).toInt(),(rgb[1]*255).toInt(),(rgb[2]*255).toInt()),12)
            setTextColor(dark)
        })
    }
    private fun edit(action:ArRenderer.()->Unit) {
        if(!running) { Toast.makeText(this,"Camera is not ready",Toast.LENGTH_SHORT).show(); return }
        surface.queueEvent { renderer.action() }
    }
    private fun fail(message:String) {
        status.text=message; retry.visibility=View.VISIBLE
    }
    private fun startAr() {
        if(running || isFinishing) return
        if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED) {
            fail("Camera permission is required. Allow it in Android settings if denied.")
            if(!permissionRequested) { permissionRequested=true; requestPermissions(arrayOf(Manifest.permission.CAMERA),101) }
            return
        }
        try {
            if(session==null) {
                when(ArCoreApk.getInstance().requestInstall(this,!installRequested)) {
                    ArCoreApk.InstallStatus.INSTALL_REQUESTED -> { installRequested=true; status.text="Install or update Google Play Services for AR"; return }
                    ArCoreApk.InstallStatus.INSTALLED -> Unit
                }
                val s=Session(this)
                try {
                    val config=Config(s).apply {
                        planeFindingMode=Config.PlaneFindingMode.HORIZONTAL_AND_VERTICAL
                        focusMode=Config.FocusMode.AUTO
                        lightEstimationMode=Config.LightEstimationMode.AMBIENT_INTENSITY
                        if(s.isDepthModeSupported(Config.DepthMode.AUTOMATIC)) depthMode=Config.DepthMode.AUTOMATIC
                    }
                    s.configure(config)
                    renderer.depthEnabled=config.depthMode==Config.DepthMode.AUTOMATIC
                    session=s
                } catch(e:Exception) { s.close(); throw e }
            }
            val s=session ?: return
            s.resume(); renderer.session=s; surface.onResume(); running=true; retry.visibility=View.GONE
            status.text="Scan walls and floor slowly"
        } catch(e:Exception) { fail("AR unavailable: "+e.javaClass.simpleName+". Check device support and Google Play Services for AR.") }
    }
    override fun onResume() { super.onResume(); startAr() }
    override fun onPause() {
        if(running) {
            surface.onPause(); renderer.session=null; session?.pause(); running=false
        }
        super.onPause()
    }
    override fun onDestroy() { session?.close(); session=null; worker.shutdown(); super.onDestroy() }
    override fun onRequestPermissionsResult(requestCode:Int,permissions:Array<out String>,grantResults:IntArray) {
        super.onRequestPermissionsResult(requestCode,permissions,grantResults)
        if(requestCode==101 && grantResults.firstOrNull()==PackageManager.PERMISSION_GRANTED) startAr()
        else if(requestCode==101) fail("Camera denied. Enable camera permission in Android settings, then retry.")
    }
    @Deprecated("Android platform result callback")
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode!=102 || resultCode!=RESULT_OK) return
        val uri=data?.data ?: return
        worker.execute {
            try {
                val raw=contentResolver.openInputStream(uri)?.use { input ->
                    val output=ByteArrayOutputStream(); val buffer=ByteArray(8192); var total=0
                    while(true) {
                        val n=input.read(buffer); if(n<0) break
                        total+=n; require(total<=ObjParser.MAX_BYTES) { "OBJ exceeds 2 MB" }
                        output.write(buffer,0,n)
                    }
                    output.toString(Charsets.UTF_8.name())
                } ?: error("Could not open file")
                val mesh=ObjParser.parse(raw)
                runOnUiThread { if(!isDestroyed) {
                    surface.queueEvent { renderer.chooseMesh(mesh) }
                    Toast.makeText(this,"OBJ loaded. Tap the floor to place.",Toast.LENGTH_LONG).show()
                } }
            } catch(e:Exception) { runOnUiThread { if(!isDestroyed) Toast.makeText(this,"Import failed: "+(e.message?:"Invalid OBJ"),Toast.LENGTH_LONG).show() } }
        }
    }
    private fun save(bitmap:Bitmap) {
        var uri:android.net.Uri?=null
        try {
            val values=ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME,"Interior-"+System.currentTimeMillis()+".png")
                put(MediaStore.Images.Media.MIME_TYPE,"image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH,"Pictures/Interior Studio")
                put(MediaStore.Images.Media.IS_PENDING,1)
            }
            val target=contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values) ?: error("Gallery unavailable")
            uri=target
            contentResolver.openOutputStream(target)?.use { check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it)) } ?: error("Cannot write image")
            contentResolver.update(target,ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING,0) },null,null)
            runOnUiThread { Toast.makeText(this,"Saved to Pictures / Interior Studio",Toast.LENGTH_LONG).show() }
        } catch(e:Exception) {
            uri?.let { contentResolver.delete(it,null,null) }
            runOnUiThread { Toast.makeText(this,"Could not save image",Toast.LENGTH_LONG).show() }
        } finally { bitmap.recycle() }
    }
}
