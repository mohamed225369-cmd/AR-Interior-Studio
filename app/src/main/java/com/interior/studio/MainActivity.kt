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
import android.content.res.ColorStateList
import android.graphics.drawable.RippleDrawable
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
    private lateinit var aiText:TextView
    private var aiEnabled=true
    private lateinit var aim:TextView
    private lateinit var applyButton:Button
    private lateinit var progress:ProgressBar
    private var guidesEnabled=false
    private var previewEnabled=false
    private var selectedFinish="Sage"
    private var currentFinish=SurfaceFinish(floatArrayOf(.55f,.70f,.59f))
    private lateinit var paintTab:Button
    private lateinit var furnitureTab:Button
    private lateinit var toolPanel:LinearLayout
    private lateinit var toolCaption:TextView
    private lateinit var updateRow:LinearLayout
    private lateinit var undoButton:Button
    private lateinit var previewButton:Button
    private var paintTools=true
    private val swatches=LinkedHashMap<Button,Pair<String,Int>>()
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
    private var startedOnce=false
    private val worker=Executors.newSingleThreadExecutor()
    private val dark=Color.rgb(21,29,28)
    private val accent=Color.rgb(174,230,204)
    private val muted=Color.rgb(170,185,180)
    private val panelColor=Color.argb(237,21,29,28)
    private fun dp(n:Int)=(n*resources.displayMetrics.density).toInt()
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        renderer=ArRenderer(this,{ windowManager.defaultDisplay.rotation },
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
            background=rounded(panelColor,22)
        }
        val header=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL }
        val brand=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            addView(TextView(this@MainActivity).apply { text="Interior Studio"; textSize=17f; setTextColor(Color.WHITE); typeface=Typeface.DEFAULT_BOLD })
            addView(TextView(this@MainActivity).apply { text="LIVE DESIGN  ·  v"+BuildConfig.VERSION_NAME; textSize=10f; setTextColor(muted); letterSpacing=.06f })
        }
        header.addView(brand,LinearLayout.LayoutParams(0,-2,1f))
        header.addView(button("⋯") { showStudioMenu() }.apply { contentDescription="Studio menu"; textSize=23f; minWidth=dp(48) })
        top.addView(header)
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
        aiText=TextView(this).apply { text="AI loading bundled model…"; textSize=11f; setTextColor(accent); maxLines=2 }
        top.addView(aiText)
        retry=button("Retry camera") { startAr() }.apply { visibility=View.GONE }
        top.addView(retry)
        updateRow=LinearLayout(this).apply {
            orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL
        }
        updateMessage=TextView(this).apply {
            text="Checking app updates…"; textSize=11f; setTextColor(Color.rgb(201,215,210)); maxLines=3
        }
        updateRow.addView(updateMessage,LinearLayout.LayoutParams(0,-2,1f))
        updateButton=button("Updates") { onUpdateClick() }
        updateRow.addView(updateButton)
        top.addView(updateRow)
        updateRow.visibility=View.GONE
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
            orientation=LinearLayout.VERTICAL; setPadding(dp(10),dp(8),dp(10),dp(10))
            background=rounded(panelColor,24)
        }
        val tabs=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL }
        paintTab=button("Paint") { switchTools(true) }
        furnitureTab=button("Furniture") { switchTools(false) }
        for(tab in listOf(paintTab,furnitureTab)) {
            tab.layoutParams=LinearLayout.LayoutParams(0,dp(48),1f).apply { setMargins(dp(3),dp(2),dp(3),dp(2)) }
            tabs.addView(tab)
        }
        controls.addView(tabs)
        toolCaption=TextView(this).apply { textSize=12f; setTextColor(muted); setPadding(dp(7),dp(6),dp(7),0); maxLines=1 }
        controls.addView(toolCaption)
        toolPanel=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
        controls.addView(toolPanel)
        val actionRow=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL }
        undoButton=button("Undo") { edit { undoPaint() } }.apply { isEnabled=false; alpha=.45f }
        actionRow.addView(undoButton)
        applyButton=button("Aim at a surface") { edit { applyAtAim() } }.apply {
            isEnabled=false; alpha=.48f; setTextColor(dark); background=touchBackground(accent,16)
            textSize=14f
            layoutParams=LinearLayout.LayoutParams(0,dp(52),1f).apply { setMargins(dp(3),dp(3),dp(3),dp(3)) }
        }
        actionRow.addView(applyButton)
        previewButton=button("Preview off") {
            previewEnabled=!previewEnabled
            val enabled=previewEnabled
            previewButton.text=if(enabled) "Preview on" else "Preview off"
            if(running) edit { setPreview(enabled) }
        }
        actionRow.addView(previewButton)
        controls.addView(actionRow)
        renderToolPanel()
        root.addView(controls,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM).apply { setMargins(dp(8),0,dp(8),dp(10)) })
        root.setOnApplyWindowInsetsListener { v,insets ->
            @Suppress("DEPRECATION")
            v.setPadding(insets.systemWindowInsetLeft,insets.systemWindowInsetTop,insets.systemWindowInsetRight,insets.systemWindowInsetBottom)
            insets
        }
        setContentView(root)
    }
    private fun rounded(color:Int,radius:Int)=GradientDrawable().apply { setColor(color); cornerRadius=dp(radius).toFloat() }
    private fun touchBackground(color:Int,radius:Int,selected:Boolean=false)=RippleDrawable(
        ColorStateList.valueOf(Color.argb(35,255,255,255)),
        rounded(color,radius).apply { if(selected) setStroke(dp(2),Color.WHITE) },null)
    private fun button(title:String,action:()->Unit)=Button(this).apply {
        text=title; textSize=12f; isAllCaps=false; minHeight=dp(48); minimumHeight=dp(48)
        minWidth=0; minimumWidth=0; setPadding(dp(11),0,dp(11),0)
        setTextColor(Color.WHITE); background=touchBackground(Color.rgb(44,57,54),14)
        layoutParams=LinearLayout.LayoutParams(-2,dp(48)).apply { setMargins(dp(3),dp(3),dp(3),dp(3)) }
        setOnClickListener { action() }
    }
    private fun row(content:LinearLayout.()->Unit) {
        val strip=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; content() }
        toolPanel.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled=false; addView(strip) })
    }
    private fun switchTools(paint:Boolean) {
        if(paintTools==paint) return
        paintTools=paint; renderToolPanel()
        val style=currentFinish
        if(running) changeMode { if(paint) setFinish(style) else setMode(EditMode.SELECT) }
    }
    private fun renderToolPanel() {
        toolPanel.removeAllViews(); swatches.clear()
        paintTab.background=touchBackground(if(paintTools) accent else Color.rgb(44,57,54),14)
        furnitureTab.background=touchBackground(if(!paintTools) accent else Color.rgb(44,57,54),14)
        paintTab.setTextColor(if(paintTools) dark else Color.WHITE)
        furnitureTab.setTextColor(if(!paintTools) dark else Color.WHITE)
        paintTab.isSelected=paintTools; furnitureTab.isSelected=!paintTools
        undoButton.visibility=if(paintTools) View.VISIBLE else View.GONE
        previewButton.visibility=if(paintTools) View.VISIBLE else View.GONE
        if(paintTools) {
            row {
                swatch("Sage",floatArrayOf(.55f,.70f,.59f))
                swatch("Sand",floatArrayOf(.84f,.71f,.54f))
                swatch("White",floatArrayOf(.91f,.92f,.89f))
                swatch("Blue",floatArrayOf(.35f,.53f,.76f))
                swatch("Rose",floatArrayOf(.78f,.51f,.49f))
                swatch("Charcoal",floatArrayOf(.25f,.28f,.28f))
                addView(button("Custom +") { customColor() })
            }
            row {
                addView(button("Wood") { pickFinish("Wood",SurfaceFinish(floatArrayOf(.65f,.42f,.24f),Finish.WOOD,currentFinish.opacity)) })
                addView(button("Tile") { pickFinish("Tile",SurfaceFinish(floatArrayOf(.76f,.77f,.72f),Finish.TILE,currentFinish.opacity)) })
                addView(button("Opacity") { opacityDialog() })
                addView(button("Erase") { changeMode { setMode(EditMode.ERASE_PAINT) } })
            }
        } else {
            row {
                for(kind in Furniture.entries) addView(button(kind.name.lowercase().replaceFirstChar { it.uppercase() }) { changeMode { choose(kind) } })
                addView(button("Import OBJ") {
                    startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply { type="*/*"; addCategory(Intent.CATEGORY_OPENABLE) },102)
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
        }
        refreshSwatches()
    }
    private fun LinearLayout.swatch(name:String,rgb:FloatArray) {
        val color=Color.rgb((rgb[0]*255).toInt(),(rgb[1]*255).toInt(),(rgb[2]*255).toInt())
        val chip=button(name) { pickFinish(name,SurfaceFinish(rgb,opacity=currentFinish.opacity)) }
        swatches[chip]=name to color; addView(chip)
    }
    private fun refreshSwatches() {
        for((chip,entry) in swatches) {
            val selected=selectedFinish==entry.first
            chip.background=touchBackground(entry.second,14,selected)
            chip.setTextColor(if(Color.luminance(entry.second)>.36f) dark else Color.WHITE)
            chip.isSelected=selected
            chip.contentDescription=entry.first+if(selected) ", selected" else ""
        }
        toolCaption.text=if(paintTools) "FINISH  ·  "+selectedFinish+"  ·  "+(currentFinish.opacity*100).toInt()+"%" else "CHOOSE OR EDIT FURNITURE"
    }
    private fun customColor() {
        val input=EditText(this).apply {
            setSingleLine(); hint="#8FAF96"
            setText(String.format(java.util.Locale.ROOT,"#%02X%02X%02X",(currentFinish.rgb[0]*255).toInt(),(currentFinish.rgb[1]*255).toInt(),(currentFinish.rgb[2]*255).toInt()))
        }
        val dialog=AlertDialog.Builder(this).setTitle("Custom paint color").setMessage("Enter a six-digit HEX color, for example #D9CDBD.")
            .setView(input).setNegativeButton("Cancel",null).setPositiveButton("Use color",null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val hex=input.text.toString().trim().removePrefix("#")
                if(!hex.matches(Regex("[0-9a-fA-F]{6}"))) { input.error="Use six hexadecimal digits"; return@setOnClickListener }
                val c=Color.parseColor("#"+hex)
                pickFinish("#"+hex.uppercase(java.util.Locale.ROOT),SurfaceFinish(floatArrayOf(Color.red(c)/255f,Color.green(c)/255f,Color.blue(c)/255f),opacity=currentFinish.opacity))
                dialog.dismiss()
            }
        }
        dialog.show()
    }
    private fun opacityDialog() {
        val slider=SeekBar(this).apply { max=85; progress=(currentFinish.opacity*100).toInt()-15 }
        val amount=TextView(this).apply { text=(slider.progress+15).toString()+"%"; textSize=16f; setPadding(dp(20),dp(6),dp(20),0) }
        val layout=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(16),dp(8),dp(16),0); addView(amount); addView(slider) }
        slider.setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar:SeekBar?,value:Int,fromUser:Boolean) { amount.text=(value+15).toString()+"%" }
            override fun onStartTrackingTouch(bar:SeekBar?) {}
            override fun onStopTrackingTouch(bar:SeekBar?) {}
        })
        AlertDialog.Builder(this).setTitle("Finish opacity").setView(layout).setNegativeButton("Cancel",null)
            .setPositiveButton("Apply") { _,_-> pickFinish(selectedFinish,currentFinish.copy(opacity=(slider.progress+15)/100f)) }.show()
    }
    private fun showStudioMenu() {
        val actions=arrayOf("Save photo",if(guidesEnabled) "Hide scan outlines" else "Show scan outlines","Check for updates","Reset scene","How to use",if(aiEnabled) "AI precision: on" else "AI precision: off")
        AlertDialog.Builder(this).setTitle("Studio").setItems(actions) { _,which ->
            when(which) {
                0 -> edit { requestSnapshot() }
                1 -> { guidesEnabled=!guidesEnabled; val enabled=guidesEnabled; if(running) edit { setGuides(enabled) } }
                2 -> { updateRow.visibility=View.VISIBLE; updateMessage.text=updater.state.message; onUpdateClick() }
                3 -> AlertDialog.Builder(this).setTitle("Reset the scene?").setMessage("All live edits will be removed.")
                    .setNegativeButton("Cancel",null).setPositiveButton("Reset") { _,_-> edit { clear() } }.show()
                4 -> AlertDialog.Builder(this).setTitle("Design in three steps")
                    .setMessage("Move slowly around room corners. Aim at a wall until the marker turns green. Select a color, optionally preview, then Apply. Undo reverses paint edits. Switch to Furniture to place objects. AI uses wall/floor pixel labels with ARCore and depth. Hold steady when AI is analyzing. Other objects are excluded when correctly recognized; switch AI precision off for geometry-only editing.")
                    .setPositiveButton("Got it",null).show()
                5 -> {
                    aiEnabled=!aiEnabled
                    val enabled=aiEnabled
                    aiText.text=if(enabled) "AI waiting for analysis" else "AI off · geometry only"
                    if(running) changeMode { setAi(enabled) }
                }
            }
        }.show()
    }
    private fun changeMode(action:ArRenderer.()->Unit) {
        if(running) {
            applyButton.isEnabled=false; applyButton.alpha=.48f
            aim.setTextColor(Color.rgb(255,196,92))
        }
        edit { action(); resetStatus() }
    }
    private fun pickFinish(name:String,finish:SurfaceFinish) {
        selectedFinish=name; currentFinish=finish; refreshSwatches()
        if(running) changeMode { setFinish(finish) }
    }
    private fun boot(title:String,detail:String,busy:Boolean) {
        phase.text=title; phase.setTextColor(if(busy) accent else Color.rgb(255,180,99))
        status.text=detail; telemetry.text="Walls —  •  Surfaces —  •  Depth —"
        aiText.text=if(aiEnabled) "AI loading bundled model…" else "AI off · geometry only"
        progress.visibility=if(busy) View.VISIBLE else View.GONE
        aim.visibility=View.INVISIBLE
        applyButton.text="Not ready"; applyButton.isEnabled=false; applyButton.alpha=.48f
    }
    private fun showScan(value:ScanStatus) {
        aiText.text=value.aiStatus
        phase.text=when(value.stage) {
            ScanStage.OPENING_CAMERA -> "Starting camera"
            ScanStage.TRACKING -> "Finding position"
            ScanStage.SCANNING -> if(value.stabilizing) "Locking surface…" else if(value.walls+value.upward==0) "Scan the room" else "Aim at a surface"
            ScanStage.READY -> if(value.mode==EditMode.SELECT) "Select furniture" else if(value.target==ScanTarget.WALL) "Wall locked" else "Surface locked"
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
        status.text=if(value.notice.isNotEmpty()) value.notice else value.detail
        undoButton.isEnabled=value.canUndo; undoButton.alpha=if(value.canUndo) 1f else .45f
        val showAim=value.stage==ScanStage.SCANNING || value.stage==ScanStage.READY || value.stage==ScanStage.TRACKING
        aim.visibility=if(showAim && value.mode!=EditMode.SELECT) View.VISIBLE else View.INVISIBLE
        aim.setTextColor(if(value.canApply) accent else Color.rgb(255,196,92))
        aim.contentDescription=targetText
        applyButton.isEnabled=value.canApply
        applyButton.alpha=if(value.canApply) 1f else .48f
        applyButton.text=when {
            value.stage==ScanStage.ERROR -> "Not ready"
            value.mode==EditMode.SELECT -> "Select object"
            value.canApply && value.mode==EditMode.PAINT -> "Apply "+selectedFinish
            value.stabilizing -> "Hold steady…"
            value.canApply -> value.actionLabel
            else -> "Aim at a surface"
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
            val livePreview=previewEnabled
            val smartPaint=aiEnabled
            val style=currentFinish
            val paint=paintTools
            val initialize=!startedOnce
            startedOnce=true
            surface.queueEvent { renderer.resetTracking(); renderer.setGuides(enabled); renderer.setPreview(livePreview); renderer.setAi(smartPaint); if(initialize) { if(paint) renderer.setFinish(style) else renderer.setMode(EditMode.SELECT) } }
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
        if(updateRow.visibility==View.VISIBLE && value.phase in setOf(UpdatePhase.CURRENT,UpdatePhase.NO_RELEASE)) Toast.makeText(this,value.message,Toast.LENGTH_SHORT).show()
        updateRow.visibility=if(value.phase in setOf(UpdatePhase.AVAILABLE,UpdatePhase.DOWNLOADING,UpdatePhase.INSTALL,UpdatePhase.MIGRATE,UpdatePhase.ERROR) || (updateRow.visibility==View.VISIBLE && value.phase==UpdatePhase.CHECKING)) View.VISIBLE else View.GONE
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
    override fun onDestroy() { updater.close(); renderer.close(); session?.close(); session=null; worker.shutdown(); super.onDestroy() }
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
                    if(paintTools) switchTools(false)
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
