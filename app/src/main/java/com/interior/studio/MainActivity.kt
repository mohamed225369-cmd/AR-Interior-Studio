package com.interior.studio

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import com.interior.studio.update.AppUpdater
import com.interior.studio.update.UpdatePhase
import com.interior.studio.update.UpdatePolicy
import com.interior.studio.update.UpdateState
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
    private lateinit var phase:TextView
    private lateinit var telemetry:TextView
    private lateinit var aim:TextView
    private lateinit var applyButton:Button
    private lateinit var progress:ProgressBar
    private var guidesEnabled=true
    private var selectedFinish="Default sage"
    private lateinit var controls:LinearLayout
    private lateinit var retry:Button
    private lateinit var updater:AppUpdater
    private lateinit var updateButton:Button
    private lateinit var updateMessage:TextView
    private var pendingInstallPermission=false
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
            { readout -> runOnUiThread { if(running && !isDestroyed) showScan(readout) } },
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
        top.addView(TextView(this).apply { text="INTERIOR STUDIO  /  v"+BuildConfig.VERSION_NAME; textSize=13f; setTextColor(accent); typeface=Typeface.DEFAULT_BOLD })
        val stageRow=LinearLayout(this).apply { gravity=Gravity.CENTER_VERTICAL; orientation=LinearLayout.HORIZONTAL }
        progress=ProgressBar(this,null,android.R.attr.progressBarStyleSmall).apply {
            isIndeterminate=true; contentDescription="AR initialization or scanning in progress"
        }
        stageRow.addView(progress,LinearLayout.LayoutParams(dp(20),dp(20)).apply { marginEnd=dp(8) })
        phase=TextView(this).apply { text="Preparing AR…"; textSize=15f; typeface=Typeface.DEFAULT_BOLD; setTextColor(accent) }
        stageRow.addView(phase,LinearLayout.LayoutParams(0,-2,1f))
        top.addView(stageRow)
        status=TextView(this).apply { text="Starting camera…"; textSize=13f; setTextColor(Color.WHITE); maxLines=3 }
        top.addView(status)
        telemetry=TextView(this).apply { text="Walls —  •  Surfaces —  •  Depth —"; textSize=11f; setTextColor(Color.rgb(201,215,210)) }
        top.addView(telemetry)
        retry=button("Retry camera") { startAr() }.apply { visibility=View.GONE }
        top.addView(retry)
        val updateRow=LinearLayout(this).apply {
            orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL
        }
        updateMessage=TextView(this).apply {
            text="Checking app updates…"; textSize=11f; setTextColor(Color.rgb(201,215,210)); maxLines=3
        }
        updateRow.addView(updateMessage,LinearLayout.LayoutParams(0,-2,1f))
        updateButton=button("Updates") { onUpdateClick() }
        updateRow.addView(updateButton)
        top.addView(updateRow)
        updater=AppUpdater(this) { value -> runOnUiThread { if(!isDestroyed) showUpdate(value) } }
        root.addView(top,FrameLayout.LayoutParams(-1,-2,Gravity.TOP).apply { setMargins(dp(12),dp(12),dp(12),0) })
        aim=TextView(this).apply {
            text="⊕"; textSize=36f; gravity=Gravity.CENTER; setTextColor(Color.rgb(255,196,92))
            contentDescription="Center target"; visibility=View.INVISIBLE
            importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
            setShadowLayer(dp(3).toFloat(),0f,0f,Color.BLACK)
        }
        root.addView(aim,FrameLayout.LayoutParams(dp(54),dp(54),Gravity.CENTER))
        controls=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL; setPadding(dp(10),dp(8),dp(10),dp(8))
            background=rounded(Color.argb(238,20,32,30),20)
        }
        val actionRow=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL }
        applyButton=button("Scanning…") { edit { applyAtAim() } }.apply {
            isEnabled=false; alpha=.48f; setTextColor(dark); background=rounded(accent,12)
            layoutParams=LinearLayout.LayoutParams(0,dp(44),1f).apply { setMargins(dp(3),dp(3),dp(3),dp(3)) }
        }
        actionRow.addView(applyButton)
        actionRow.addView(button("Guides on") {
            guidesEnabled=!guidesEnabled
            val enabled=guidesEnabled
            edit { setGuides(enabled) }
            val guideButton=actionRow.getChildAt(1) as Button
            guideButton.text=if(guidesEnabled) "Guides on" else "Guides off"
        })
        controls.addView(actionRow)
        label("01  /  SURFACE FINISH")
        row {
            swatch("Sage",floatArrayOf(.55f,.70f,.59f))
            swatch("Sand",floatArrayOf(.84f,.71f,.54f))
            swatch("White",floatArrayOf(.91f,.92f,.89f))
            swatch("Blue",floatArrayOf(.35f,.53f,.76f))
            swatch("Rose",floatArrayOf(.78f,.51f,.49f))
            addView(button("Wood") { pickFinish("Wood",SurfaceFinish(floatArrayOf(.65f,.42f,.24f),Finish.WOOD)) })
            addView(button("Tile") { pickFinish("Tile",SurfaceFinish(floatArrayOf(.76f,.77f,.72f),Finish.TILE)) })
            addView(button("Erase") { changeMode { setMode(EditMode.ERASE_PAINT) } })
        }
        label("02  /  FURNITURE")
        row {
            for(kind in Furniture.entries) addView(button(kind.name.lowercase().replaceFirstChar { it.uppercase() }) { changeMode { choose(kind) } })
            addView(button("Import OBJ") {
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    type="*/*"; addCategory(Intent.CATEGORY_OPENABLE)
                },102)
            })
        }
        row {
            addView(button("Select") { changeMode { setMode(EditMode.SELECT) } })
            addView(button("Next") { changeMode { next() } })
            addView(button("Move") { changeMode { setMode(EditMode.MOVE) } })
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
                    .setMessage("Move slowly around a textured, well-lit room. Blue outlines = detected vertical surfaces; amber = upward surfaces (including tables). Aim the center marker at a surface. Green means ready: choose a finish, then Apply finish or tap the surface. Orange means the target is not ready for the current tool. Toggle Guides to hide outlines. Depth is optional and may still be warming up. There is no AI model download. Choose furniture and place it on a detected upward surface. Save image exports the edited camera view without guide outlines. Edits last for this AR session.")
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
        addView(button(name) { pickFinish(name,SurfaceFinish(rgb)) }.apply {
            background=rounded(Color.rgb((rgb[0]*255).toInt(),(rgb[1]*255).toInt(),(rgb[2]*255).toInt()),12)
            setTextColor(dark)
        })
    }
    private fun changeMode(action:ArRenderer.()->Unit) {
        if(running) {
            applyButton.isEnabled=false; applyButton.alpha=.48f
            aim.setTextColor(Color.rgb(255,196,92))
        }
        edit { action(); resetStatus() }
    }
    private fun pickFinish(name:String,finish:SurfaceFinish) {
        selectedFinish=name
        changeMode { setFinish(finish) }
    }
    private fun boot(title:String,detail:String,busy:Boolean) {
        phase.text=title; phase.setTextColor(if(busy) accent else Color.rgb(255,180,99))
        status.text=detail; telemetry.text="Walls —  •  Surfaces —  •  Depth —"
        progress.visibility=if(busy) View.VISIBLE else View.GONE
        aim.visibility=View.INVISIBLE
        applyButton.text="Not ready"; applyButton.isEnabled=false; applyButton.alpha=.48f
    }
    private fun showScan(value:ScanStatus) {
        phase.text=when(value.stage) {
            ScanStage.OPENING_CAMERA -> "Starting camera"
            ScanStage.TRACKING -> "Finding position"
            ScanStage.SCANNING -> if(value.walls+value.upward==0) "Scanning room" else "Finding a valid target"
            ScanStage.READY -> if(value.mode==EditMode.SELECT) "Tracking • object editing" else "Ready to edit"
            ScanStage.ERROR -> "AR error"
        }
        phase.setTextColor(if(value.canApply || value.stage==ScanStage.READY) accent else Color.rgb(255,196,92))
        progress.visibility=if(value.scanning) View.VISIBLE else View.GONE
        val targetText=when(value.target) {
            ScanTarget.WALL -> "Wall-like surface"
            ScanTarget.UPWARD -> "Floor / upward surface"
            ScanTarget.NONE -> "No surface at center"
        }
        val depth=when(value.depth) {
            DepthStatus.ACTIVE -> "active"
            DepthStatus.WARMING_UP -> "warming up"
            DepthStatus.NOT_SUPPORTED -> "unsupported"
            DepthStatus.NOT_CHECKED -> "pending"
        }
        telemetry.text="Walls "+value.walls+"  •  Upward "+value.upward+"  •  Depth "+depth+
            "  •  Objects "+value.objects
        status.text=if(value.notice.isNotEmpty()) value.notice+" • "+value.detail else value.detail
        val showAim=value.stage==ScanStage.SCANNING || value.stage==ScanStage.READY || value.stage==ScanStage.TRACKING
        aim.visibility=if(showAim && value.mode!=EditMode.SELECT) View.VISIBLE else View.INVISIBLE
        aim.setTextColor(if(value.canApply) accent else Color.rgb(255,196,92))
        aim.contentDescription=targetText
        applyButton.isEnabled=value.canApply
        applyButton.alpha=if(value.canApply) 1f else .48f
        applyButton.text=when {
            value.stage==ScanStage.ERROR -> "Not ready"
            value.mode==EditMode.SELECT -> "Select object"
            value.canApply && value.mode==EditMode.PAINT -> "Apply "+selectedFinish+" • "+if(value.target==ScanTarget.WALL) "Wall" else "Surface"
            value.canApply -> value.actionLabel
            else -> if(value.target==ScanTarget.WALL) "Wall detected • aim / choose tool" else if(value.target==ScanTarget.UPWARD) "Surface detected • not ready" else "Aim at a surface"
        }
    }
    private fun edit(action:ArRenderer.()->Unit) {
        if(!running) { Toast.makeText(this,"Camera is not ready",Toast.LENGTH_SHORT).show(); return }
        surface.queueEvent { renderer.action() }
    }
    private fun fail(message:String) {
        boot("Action required",message,false); retry.visibility=View.VISIBLE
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
                boot("Checking ARCore","Checking Google Play Services for AR. No AI model download.",true)
                when(ArCoreApk.getInstance().requestInstall(this,!installRequested)) {
                    ArCoreApk.InstallStatus.INSTALL_REQUESTED -> {
                        installRequested=true
                        boot("AR service install / update","Finish installation in Google Play Services for AR. Download progress is shown by Android, not this app.",true)
                        return
                    }
                    ArCoreApk.InstallStatus.INSTALLED -> Unit
                }
                boot("Initializing AR session","Configuring camera, tracking, surface detection and depth.",true)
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
            boot("Starting camera","Waiting for camera frames, then scanning surfaces.",true)
            s.resume(); renderer.session=s
            running=true; retry.visibility=View.GONE
            val enabled=guidesEnabled
            surface.queueEvent { renderer.resetStatus(); renderer.setGuides(enabled) }
            surface.onResume()
        } catch(e:Exception) { fail("AR unavailable: "+e.javaClass.simpleName+". Check device support and Google Play Services for AR.") }
    }
    override fun onResume() {
        super.onResume()
        if(pendingInstallPermission) {
            pendingInstallPermission=false
            if(packageManager.canRequestPackageInstalls()) {
                launchUpdateInstaller()
                return
            }
            Toast.makeText(this,"Installation permission not enabled. Tap Install to try again.",Toast.LENGTH_LONG).show()
        }
        startAr()
        updater.check()
    }
    private fun showUpdate(value:UpdateState) {
        updateMessage.text=value.message
        updateButton.isEnabled=value.phase!=UpdatePhase.CHECKING && value.phase!=UpdatePhase.DOWNLOADING
        updateButton.alpha=if(updateButton.isEnabled) 1f else .55f
        updateButton.text=when(value.phase) {
            UpdatePhase.CHECKING -> "Checking…"
            UpdatePhase.DOWNLOADING -> "Downloading…"
            UpdatePhase.AVAILABLE -> "Update now"
            UpdatePhase.INSTALL -> "Install"
            UpdatePhase.MIGRATE -> "Get release"
            else -> "Check updates"
        }
        val emphasized=value.phase in setOf(UpdatePhase.AVAILABLE,UpdatePhase.INSTALL)
        updateButton.background=rounded(if(emphasized) accent else Color.rgb(45,63,58),12)
        updateButton.setTextColor(if(emphasized) dark else Color.WHITE)
    }
    private fun onUpdateClick() {
        when(updater.state.phase) {
            UpdatePhase.AVAILABLE -> updater.download()
            UpdatePhase.INSTALL -> launchUpdateInstaller()
            UpdatePhase.MIGRATE -> {
                AlertDialog.Builder(this).setTitle("Switch to the signed release")
                    .setMessage("Android requires every update to use the same signing certificate. Open the official GitHub Releases page and download the signed APK. If Android rejects installation over the debug build, uninstall the debug app first. Uninstalling deletes its local app data; exported gallery images are separate.")
                    .setNegativeButton("Cancel",null)
                    .setPositiveButton("Open releases") { _,_ ->
                        try { startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(UpdatePolicy.RELEASES))) }
                        catch(_:Exception) { Toast.makeText(this,"No browser available",Toast.LENGTH_LONG).show() }
                    }.show()
            }
            UpdatePhase.CHECKING, UpdatePhase.DOWNLOADING -> Unit
            else -> updater.check(true)
        }
    }
    private fun launchUpdateInstaller() {
        val file=updater.state.apk
        if(file==null || !file.isFile) {
            updater.recoverMissingDownload()
            Toast.makeText(this,"Downloaded file was cleared. Download the update again.",Toast.LENGTH_LONG).show()
            return
        }
        try {
            if(!packageManager.canRequestPackageInstalls()) {
                pendingInstallPermission=true
                startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+packageName)))
                return
            }
            val uri=FileProvider.getUriForFile(this,packageName+".updates",file)
            @Suppress("DEPRECATION")
            val install=Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
                data=uri
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                clipData=android.content.ClipData.newRawUri("Verified app update",uri)
            }
            startActivity(install)
        } catch(_:Exception) {
            pendingInstallPermission=false
            Toast.makeText(this,"Android could not open the installer. Check install permission.",Toast.LENGTH_LONG).show()
        }
    }
    override fun onPause() {
        if(running) {
            running=false; surface.onPause(); renderer.session=null; session?.pause()
        }
        super.onPause()
    }
    override fun onDestroy() { updater.close(); session?.close(); session=null; worker.shutdown(); super.onDestroy() }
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
                    changeMode { chooseMesh(mesh) }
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
