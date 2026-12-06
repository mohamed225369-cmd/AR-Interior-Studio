package com.interior.studio

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ContentValues
import android.content.res.Configuration
import android.view.ContextThemeWrapper
import android.text.TextUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.interior.studio.ui.*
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
    private var selectedFinish="Sage Green"
    private var currentFinish=SurfaceFinish(floatArrayOf(140/255f,166/255f,144/255f))
    private var savedPaintName=selectedFinish
    private var savedPaint=currentFinish
    private var savedMaterialName="Oak wood"
    private var savedMaterial=SurfaceFinish(floatArrayOf(.65f,.42f,.24f),Finish.WOOD)
    private var activeTool=AtelierTool.PAINT
    private val paintTools:Boolean get()=activeTool!=AtelierTool.FURNITURE
    private val tabs=LinkedHashMap<AtelierTool,Button>()
    private val swatches=LinkedHashMap<ImageButton,Pair<String,Int>>()
    private val materialSamples=LinkedHashMap<ImageButton,Finish>()
    private lateinit var toolPanel:LinearLayout
    private lateinit var toolScroll:CappedToolScroll
    private lateinit var sheetGrip:ImageButton
    private lateinit var finishName:TextView
    private lateinit var finishMeta:TextView
    private lateinit var finishSample:View
    private lateinit var opacityValue:TextView
    private lateinit var opacitySlider:SeekBar
    private lateinit var updateRow:LinearLayout
    private lateinit var undoButton:Button
    private lateinit var previewButton:Button
    private lateinit var root:FrameLayout
    private lateinit var chrome:FrameLayout
    private var appearance=Appearance.SYSTEM
    private var palette=AtelierPalette.Light
    private var diagnostics=false
    private var collapsed=false
    private var lastScan:ScanStatus?=null
    private data class BootState(val title:String,val detail:String,val busy:Boolean)
    private var bootState=BootState("Preparing AR…","Starting camera…",true)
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
    private val accent:Int get()=palette.accent
    private val muted:Int get()=palette.muted
    private fun dp(n:Int)=(n*resources.displayMetrics.density).toInt()
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs=getSharedPreferences("atelier",MODE_PRIVATE)
        appearance=Appearance.fromSaved(prefs.getString("appearance",null))
        palette=AtelierPalette.resolve(appearance.dark(isSystemDark()))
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
        root=FrameLayout(this)
        root.addView(surface,FrameLayout.LayoutParams(-1,-1))
        chrome=FrameLayout(this)
        root.addView(chrome,FrameLayout.LayoutParams(-1,-1))
        updater=AppUpdater(this) { value -> runOnUiThread { if(!isDestroyed && ::updateRow.isInitialized) showUpdate(value) } }
        buildChrome()
        ViewCompat.setOnApplyWindowInsetsListener(root) { v,insets ->
            val safe=insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(safe.left,safe.top,safe.right,safe.bottom)
            insets
        }
        setContentView(root)
        ViewCompat.requestApplyInsets(root)
    }

    private fun isSystemDark()=(resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES
    private fun themedContext()=ContextThemeWrapper(this,if(palette.isDark) R.style.AtelierDarkDialog else R.style.AtelierLightDialog)
    private fun dialog()=AlertDialog.Builder(themedContext())
    override fun onConfigurationChanged(newConfig:Configuration) {
        super.onConfigurationChanged(newConfig)
        if(appearance==Appearance.SYSTEM) changeAppearance(Appearance.SYSTEM)
    }
    @Suppress("DEPRECATION")
    private fun syncSystemBars() {
        root.setBackgroundColor(palette.surface)
        window.statusBarColor=palette.surface
        window.navigationBarColor=palette.surface
        WindowInsetsControllerCompat(window,window.decorView).apply {
            isAppearanceLightStatusBars=!palette.isDark
            isAppearanceLightNavigationBars=!palette.isDark
        }
    }
    private fun changeAppearance(value:Appearance) {
        appearance=value
        getSharedPreferences("atelier",MODE_PRIVATE).edit().putString("appearance",value.name).apply()
        val next=AtelierPalette.resolve(value.dark(isSystemDark()))
        if(next!=palette) { palette=next; buildChrome() }
    }
    private fun chooseAppearance() {
        val names=arrayOf("Follow system","Light","Dark")
        dialog().setTitle("Appearance").setSingleChoiceItems(names,appearance.ordinal) { d,index ->
            changeAppearance(Appearance.entries[index]); d.dismiss()
        }.setNegativeButton("Cancel",null).show()
    }
    private fun rounded(color:Int,radius:Int,stroke:Int?=null)=GradientDrawable().apply {
        setColor(color); cornerRadius=dp(radius).toFloat()
        if(stroke!=null) setStroke(dp(1),stroke)
    }
    private fun topCorners(color:Int)=GradientDrawable().apply {
        setColor(color)
        val r=dp(24).toFloat()
        cornerRadii=floatArrayOf(r,r,r,r,0f,0f,0f,0f)
    }
    private fun touchBackground(color:Int,radius:Int,selected:Boolean=false):RippleDrawable {
        val states=android.graphics.drawable.StateListDrawable()
        states.addState(intArrayOf(android.R.attr.state_focused),rounded(color,radius,palette.focus))
        states.addState(intArrayOf(),rounded(color,radius,if(selected) palette.focus else null))
        val ripple=if(palette.isDark) 0x24ffffff else 0x20000000
        return RippleDrawable(ColorStateList.valueOf(ripple),states,null)
    }
    private fun textView(value:String,size:Float,color:Int,bold:Boolean=false)=TextView(this).apply {
        text=value; textSize=size; setTextColor(color)
        if(bold) typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
        includeFontPadding=false
    }
    private fun glyph(button:Button,kind:Glyph,color:Int,size:Int=19) {
        button.setCompoundDrawablesRelativeWithIntrinsicBounds(AtelierGlyph(kind,color,dp(size)),null,null,null)
        button.compoundDrawablePadding=dp(6)
    }
    private fun button(title:String,action:()->Unit)=Button(this).apply {
        text=title; textSize=14f; isAllCaps=false; minHeight=dp(48); minimumHeight=dp(48)
        minWidth=0; minimumWidth=0; setPadding(dp(12),0,dp(12),0)
        gravity=Gravity.CENTER; maxLines=1; ellipsize=TextUtils.TruncateAt.END
        typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
        setTextColor(palette.text); background=touchBackground(palette.raised,10)
        layoutParams=LinearLayout.LayoutParams(-2,dp(48)).apply { setMargins(dp(3),dp(3),dp(3),dp(3)) }
        setOnClickListener { action() }
    }
    private fun primary(button:Button,kind:Glyph?=null) {
        button.background=touchBackground(accent,10)
        button.setTextColor(palette.onAccent)
        if(kind!=null) glyph(button,kind,palette.onAccent)
    }
    private fun iconButton(kind:Glyph,label:String,action:()->Unit)=ImageButton(this).apply {
        setImageDrawable(AtelierGlyph(kind,palette.text,dp(22)))
        scaleType=ImageView.ScaleType.CENTER
        background=touchBackground(palette.raised,10)
        contentDescription=label
        layoutParams=LinearLayout.LayoutParams(dp(48),dp(48)).apply { marginStart=dp(6) }
        setOnClickListener { action() }
    }
    private fun buildChrome() {
        val retryVisible=::retry.isInitialized && retry.visibility==View.VISIBLE
        val updateWasVisible=::updateRow.isInitialized && updateRow.visibility==View.VISIBLE
        chrome.removeAllViews()
        syncSystemBars()
        val top=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL; setPadding(dp(16),dp(8),dp(16),dp(10))
            setBackgroundColor(palette.surface)
            isClickable=true
        }
        val header=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL }
        val brand=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            addView(textView("AR Interior Studio",21f,palette.text).apply {
                typeface=Typeface.create("serif",Typeface.NORMAL); maxLines=1; ellipsize=TextUtils.TruncateAt.END
            })
            addView(textView("Atelier  ·  v"+BuildConfig.VERSION_NAME,12f,muted).apply { setPadding(0,dp(4),0,0) })
        }
        header.addView(brand,LinearLayout.LayoutParams(0,-2,1f))
        header.addView(iconButton(Glyph.CAMERA,"Save photo") { edit { requestSnapshot() } })
        header.addView(iconButton(Glyph.MORE,"Studio settings") { showStudioMenu() })
        top.addView(header)
        val hairline=View(this).apply { setBackgroundColor(palette.line) }
        top.addView(hairline,LinearLayout.LayoutParams(-1,dp(1)).apply { topMargin=dp(8); bottomMargin=dp(8) })
        val stageRow=LinearLayout(this).apply { gravity=Gravity.CENTER_VERTICAL }
        progress=ProgressBar(this,null,android.R.attr.progressBarStyleSmall).apply {
            isIndeterminate=true; indeterminateTintList=ColorStateList.valueOf(accent)
            contentDescription="Camera or surface analysis in progress"
        }
        stageRow.addView(progress,LinearLayout.LayoutParams(dp(16),dp(16)).apply { marginEnd=dp(8) })
        phase=textView("Preparing AR…",14f,accent,true).apply { maxLines=1; ellipsize=TextUtils.TruncateAt.END }
        stageRow.addView(phase,LinearLayout.LayoutParams(0,-2,1f))
        top.addView(stageRow)
        status=textView("Starting camera…",12f,muted).apply { maxLines=2; ellipsize=TextUtils.TruncateAt.END; setPadding(0,dp(5),0,0) }
        top.addView(status)
        aiText=textView("AI loading bundled model…",12f,muted).apply { maxLines=2; setPadding(0,dp(4),0,0) }
        top.addView(aiText)
        telemetry=textView("Walls — · Surfaces — · Depth —",12f,muted).apply { visibility=if(diagnostics) View.VISIBLE else View.GONE }
        top.addView(telemetry)
        retry=button("Retry camera") { startAr() }.apply { visibility=if(retryVisible) View.VISIBLE else View.GONE }
        top.addView(retry)
        updateRow=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL }
        updateMessage=textView("Checking app updates…",12f,muted).apply { maxLines=3 }
        updateRow.addView(updateMessage,LinearLayout.LayoutParams(0,-2,1f))
        updateButton=button("Updates") { onUpdateClick() }
        updateRow.addView(updateButton)
        top.addView(updateRow)
        updateRow.visibility=if(updateWasVisible) View.VISIBLE else View.GONE
        chrome.addView(top,FrameLayout.LayoutParams(-1,-2,Gravity.TOP))
        aim=TextView(this).apply {
            text="⊕"; textSize=32f; gravity=Gravity.CENTER
            setTextColor(0xffffe0a7.toInt())
            contentDescription="Center target"; visibility=View.INVISIBLE
            importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
            setShadowLayer(dp(3).toFloat(),0f,0f,Color.BLACK)
        }
        chrome.addView(aim,FrameLayout.LayoutParams(dp(52),dp(52),Gravity.CENTER))
        controls=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(12),dp(2),dp(12),dp(8))
            background=topCorners(palette.surface)
            isClickable=true
            elevation=dp(3).toFloat()
        }
        sheetGrip=ImageButton(this).apply {
            setImageDrawable(AtelierGlyph(Glyph.GRIP,muted,dp(30)))
            scaleType=ImageView.ScaleType.CENTER
            setBackgroundColor(Color.TRANSPARENT)
            contentDescription=if(collapsed) "Expand tools" else "Collapse tools"
            setOnClickListener { collapsed=!collapsed; updateCollapse(this) }
        }
        controls.addView(sheetGrip,LinearLayout.LayoutParams(dp(72),dp(48)).apply { gravity=Gravity.CENTER })
        val tabStrip=LinearLayout(this).apply {
            orientation=LinearLayout.HORIZONTAL; setPadding(dp(2),dp(2),dp(2),dp(2)); background=rounded(palette.raised,13)
        }
        tabs.clear()
        for((tool,title) in listOf(AtelierTool.PAINT to "Paint",AtelierTool.MATERIAL to "Material",AtelierTool.FURNITURE to "Furniture")) {
            val b=button(title) { switchTools(tool) }.apply {
                textSize=12f; setPadding(dp(5),0,dp(5),0)
                layoutParams=LinearLayout.LayoutParams(0,dp(48),1f).apply { setMargins(dp(2),0,dp(2),0) }
            }
            tabs[tool]=b; tabStrip.addView(b)
        }
        controls.addView(tabStrip)
        toolPanel=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(0,dp(8),0,dp(4)) }
        toolScroll=CappedToolScroll(this).apply {
            isFillViewport=false; isVerticalScrollBarEnabled=true
            addView(toolPanel,FrameLayout.LayoutParams(-1,-2))
        }
        controls.addView(toolScroll)
        val actionRow=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL; setPadding(0,dp(4),0,0) }
        undoButton=button("Undo") { edit { undoPaint() } }.apply {
            glyph(this,Glyph.UNDO,palette.text); isEnabled=false; alpha=.45f
            layoutParams=LinearLayout.LayoutParams(-2,dp(52)).apply { setMargins(0,0,dp(8),0) }
        }
        actionRow.addView(undoButton)
        applyButton=button("Aim at a surface") { edit { applyAtAim() } }.apply {
            isEnabled=false; alpha=.48f; primary(this,Glyph.CHECK)
            layoutParams=LinearLayout.LayoutParams(0,dp(52),1f)
        }
        actionRow.addView(applyButton)
        controls.addView(actionRow)
        renderToolPanel()
        updateCollapse(sheetGrip)
        chrome.addView(controls,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM))
        if(running && lastScan!=null) showScan(lastScan!!) else {
            val b=bootState; boot(b.title,b.detail,b.busy)
        }
        if(retryVisible) retry.visibility=View.VISIBLE
        showUpdate(updater.state)
    }
    private fun updateCollapse(grip:ImageButton) {
        toolScroll.visibility=if(collapsed) View.GONE else View.VISIBLE
        grip.contentDescription=if(collapsed) "Expand tools" else "Collapse tools"
    }
    private fun row(content:LinearLayout.()->Unit) {
        val strip=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL; content() }
        toolPanel.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled=false; clipToPadding=false
            addView(strip,FrameLayout.LayoutParams(-2,-2))
        })
    }
    private fun section(title:String,actionTitle:String?=null,action:(()->Unit)?=null) {
        val line=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL; setPadding(0,dp(6),0,dp(2)) }
        line.addView(textView(title,14f,palette.text,true),LinearLayout.LayoutParams(0,-2,1f))
        if(actionTitle!=null && action!=null) line.addView(button(actionTitle,action).apply { textSize=12f; background=touchBackground(palette.surface,8); setTextColor(accent) })
        toolPanel.addView(line)
    }
    private fun switchTools(tool:AtelierTool) {
        if(activeTool==tool) return
        activeTool=tool
        if(tool==AtelierTool.PAINT) { selectedFinish=savedPaintName; currentFinish=savedPaint }
        if(tool==AtelierTool.MATERIAL) { selectedFinish=savedMaterialName; currentFinish=savedMaterial }
        collapsed=false
        renderToolPanel()
        updateCollapse(sheetGrip)
        val style=currentFinish
        if(running) changeMode { if(tool!=AtelierTool.FURNITURE) setFinish(style) else setMode(EditMode.SELECT) }
    }
    private fun renderToolPanel() {
        toolPanel.removeAllViews(); swatches.clear(); materialSamples.clear()
        for((tool,b) in tabs) {
            val selected=tool==activeTool
            val fg=if(selected) palette.onAccent else palette.text
            b.background=touchBackground(if(selected) accent else palette.raised,10)
            b.setTextColor(fg); b.isSelected=selected
            glyph(b,when(tool) {
                AtelierTool.PAINT -> Glyph.PAINT
                AtelierTool.MATERIAL -> Glyph.MATERIAL
                AtelierTool.FURNITURE -> Glyph.FURNITURE
            },fg,17)
            b.contentDescription=b.text.toString()+if(selected) ", selected" else ""
        }
        undoButton.visibility=if(paintTools) View.VISIBLE else View.GONE
        if(paintTools) {
            val detail=LinearLayout(this).apply { gravity=Gravity.CENTER_VERTICAL }
            finishSample=View(this)
            detail.addView(finishSample,LinearLayout.LayoutParams(dp(48),dp(48)).apply { marginEnd=dp(12) })
            val words=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
            finishName=textView(selectedFinish,17f,palette.text,true).apply { maxLines=1; ellipsize=TextUtils.TruncateAt.END }
            finishMeta=textView("",12f,muted).apply { setPadding(0,dp(5),0,0) }
            words.addView(finishName); words.addView(finishMeta)
            detail.addView(words,LinearLayout.LayoutParams(0,-2,1f))
            previewButton=button(if(previewEnabled) "Preview on" else "Preview") {
                previewEnabled=!previewEnabled
                previewButton.text=if(previewEnabled) "Preview on" else "Preview"
                previewButton.isSelected=previewEnabled
                val enabled=previewEnabled
                if(running) edit { setPreview(enabled) }
            }.apply {
                textSize=12f; glyph(this,Glyph.PREVIEW,palette.text,18); isSelected=previewEnabled
            }
            detail.addView(previewButton)
            toolPanel.addView(detail)
            val opacityRow=LinearLayout(this).apply { gravity=Gravity.CENTER_VERTICAL }
            opacityRow.addView(textView("Opacity",14f,palette.text))
            opacitySlider=SeekBar(this).apply {
                max=85; progress=(currentFinish.opacity*100).toInt()-15
                progressTintList=ColorStateList.valueOf(accent)
                thumbTintList=ColorStateList.valueOf(accent)
                progressBackgroundTintList=ColorStateList.valueOf(palette.line)
                contentDescription="Finish opacity"
            }
            opacityRow.addView(opacitySlider,LinearLayout.LayoutParams(0,dp(48),1f))
            opacityValue=textView("",13f,palette.text,true).apply { gravity=Gravity.END }
            opacityRow.addView(opacityValue,LinearLayout.LayoutParams(dp(44),-2))
            toolPanel.addView(opacityRow)
            opacitySlider.setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar:SeekBar?,value:Int,fromUser:Boolean) {
                    opacityValue.text=(value+15).toString()+"%"
                    if(fromUser) {
                        currentFinish=currentFinish.copy(opacity=(value+15)/100f)
                        rememberFinish()
                        val style=currentFinish
                        if(running) edit { setFinish(style) }
                    }
                }
                override fun onStartTrackingTouch(bar:SeekBar?) {}
                override fun onStopTrackingTouch(bar:SeekBar?) {
                    if(running) { val style=currentFinish; changeMode { setFinish(style) } }
                }
            })
            if(activeTool==AtelierTool.PAINT) {
                section("Curated colors","Custom +") { customColor() }
                row {
                    swatch("Limestone",0xffe5dfd2.toInt())
                    swatch("Sand",0xffcbb79b.toInt())
                    swatch("Sage Green",0xff8ca690.toInt())
                    swatch("Slate Blue",0xff7892a3.toInt())
                    swatch("Terracotta",0xffb77a68.toInt())
                    swatch("Warm Gray",0xff7e7b73.toInt())
                    swatch("Charcoal",0xff424745.toInt())
                }
                section("Wall materials")
                materialsRow()
            } else {
                section("Wall materials")
                materialsRow()
                toolPanel.addView(textView("Procedural finishes · preview in the live room.",12f,muted).apply { setPadding(0,dp(8),0,dp(8)) })
            }
            val erase=button("Erase finish") { changeMode { setMode(EditMode.ERASE_PAINT) } }.apply {
                setTextColor(palette.text); background=touchBackground(palette.surface,8)
            }
            toolPanel.addView(erase)
            refreshSwatches()
        } else {
            section("Furniture","Import OBJ") {
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply { type="*/*"; addCategory(Intent.CATEGORY_OPENABLE) },102)
            }
            row {
                for(kind in Furniture.entries) addView(button(kind.name.lowercase().replaceFirstChar { it.uppercase() }) { changeMode { choose(kind) } })
            }
            section("Position & size")
            row {
                addView(button("Select") { changeMode { setMode(EditMode.SELECT) } })
                addView(button("Next") { changeMode { next() } })
                addView(button("Move") { changeMode { setMode(EditMode.MOVE) } })
                addView(button("Rotate −15°") { edit { rotate(-15f) } })
                addView(button("Rotate +15°") { edit { rotate(15f) } })
                addView(button("Smaller") { edit { scale(.9f) } })
                addView(button("Larger") { edit { scale(1.1f) } })
                addView(button("Delete") { edit { delete() } })
            }
        }
    }
    private fun materialsRow() {
        row {
            materialTile("Oak wood",Finish.WOOD,floatArrayOf(.65f,.42f,.24f))
            materialTile("Stone tile",Finish.TILE,floatArrayOf(.76f,.77f,.72f))
        }
    }
    private fun LinearLayout.materialTile(name:String,kind:Finish,rgb:FloatArray) {
        val tile=LinearLayout(this@MainActivity).apply { orientation=LinearLayout.VERTICAL; setPadding(0,0,dp(8),0) }
        val image=ImageButton(this@MainActivity).apply {
            scaleType=ImageView.ScaleType.FIT_XY; setPadding(0,0,0,0)
            background=touchBackground(palette.raised,9)
            contentDescription=name
            setOnClickListener {
                if(activeTool!=AtelierTool.MATERIAL) switchTools(AtelierTool.MATERIAL)
                pickFinish(name,SurfaceFinish(rgb,kind,currentFinish.opacity))
            }
        }
        materialSamples[image]=kind
        tile.addView(image,LinearLayout.LayoutParams(dp(108),dp(62)))
        tile.addView(textView(name,12f,palette.text).apply { setPadding(0,dp(5),0,dp(4)) })
        addView(tile)
    }
    private fun LinearLayout.swatch(name:String,color:Int) {
        val chip=ImageButton(this@MainActivity).apply {
            scaleType=ImageView.ScaleType.CENTER; setPadding(0,0,0,0)
            layoutParams=LinearLayout.LayoutParams(dp(52),dp(52)).apply { marginEnd=dp(8) }
            setOnClickListener {
                pickFinish(name,SurfaceFinish(floatArrayOf(Color.red(color)/255f,Color.green(color)/255f,Color.blue(color)/255f),opacity=currentFinish.opacity))
            }
        }
        swatches[chip]=name to color; addView(chip)
    }
    private fun hexOf(finish:SurfaceFinish):String=String.format(java.util.Locale.ROOT,"#%02X%02X%02X",
        (finish.rgb[0]*255+.5f).toInt(),(finish.rgb[1]*255+.5f).toInt(),(finish.rgb[2]*255+.5f).toInt())
    private fun colorOf(finish:SurfaceFinish)=Color.rgb(
        (finish.rgb[0]*255+.5f).toInt(),(finish.rgb[1]*255+.5f).toInt(),(finish.rgb[2]*255+.5f).toInt())
    private fun refreshSwatches() {
        if(!paintTools) return
        for((chip,entry) in swatches) {
            val selected=currentFinish.finish==Finish.COLOR && colorOf(currentFinish)==entry.second
            val color=entry.second
            val check=if(AtelierPalette.contrast(Color.BLACK,color)>AtelierPalette.contrast(Color.WHITE,color)) Color.BLACK else Color.WHITE
            chip.background=touchBackground(color,9,selected)
            chip.setImageDrawable(if(selected) AtelierGlyph(Glyph.CHECK,check,dp(25)) else null)
            chip.isSelected=selected
            chip.contentDescription=entry.first+if(selected) ", selected" else ""
        }
        for((image,kind) in materialSamples) {
            val selected=currentFinish.finish==kind
            image.setImageDrawable(FinishSample(kind,palette.focus,selected))
            image.isSelected=selected
            image.contentDescription=(if(kind==Finish.WOOD) "Oak wood" else "Stone tile")+if(selected) ", selected" else ""
        }
        finishName.text=selectedFinish
        finishMeta.text=if(currentFinish.finish==Finish.COLOR) hexOf(currentFinish) else "Procedural material"
        finishSample.background=if(currentFinish.finish==Finish.COLOR) rounded(colorOf(currentFinish),9,palette.line)
            else FinishSample(currentFinish.finish,palette.line,false)
        opacityValue.text=(currentFinish.opacity*100+.5f).toInt().toString()+"%"
        opacitySlider.progress=(currentFinish.opacity*100+.5f).toInt()-15
    }
    private fun rememberFinish() {
        if(activeTool==AtelierTool.PAINT) { savedPaintName=selectedFinish; savedPaint=currentFinish }
        else if(activeTool==AtelierTool.MATERIAL) { savedMaterialName=selectedFinish; savedMaterial=currentFinish }
    }
    private fun customColor() {
        val input=EditText(themedContext()).apply { setSingleLine(); textSize=16f; hint="#8CA690"; setText(hexOf(currentFinish)) }
        val body=LinearLayout(this).apply { setPadding(dp(24),dp(8),dp(24),0); addView(input,LinearLayout.LayoutParams(-1,-2)) }
        val dialog=dialog().setTitle("Custom paint color").setMessage("Enter a six-digit HEX color.")
            .setView(body).setNegativeButton("Cancel",null).setPositiveButton("Use color",null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val hex=input.text.toString().trim().removePrefix("#")
                if(!hex.matches(Regex("[0-9a-fA-F]{6}"))) { input.error="Use six hexadecimal digits"; return@setOnClickListener }
                val c=Color.parseColor("#"+hex)
                pickFinish("Custom color",SurfaceFinish(floatArrayOf(Color.red(c)/255f,Color.green(c)/255f,Color.blue(c)/255f),opacity=currentFinish.opacity))
                dialog.dismiss()
            }
        }
        dialog.show()
    }
    private fun showStudioMenu() {
        val actions=arrayOf("Appearance",if(diagnostics) "Hide scan details" else "Show scan details",
            if(guidesEnabled) "Hide scan outlines" else "Show scan outlines",
            "Check for updates","Reset scene","How to use",if(aiEnabled) "AI precision: on" else "AI precision: off")
        dialog().setTitle("Studio").setItems(actions) { _,which ->
            when(which) {
                0 -> chooseAppearance()
                1 -> { diagnostics=!diagnostics; telemetry.visibility=if(diagnostics) View.VISIBLE else View.GONE }
                2 -> { guidesEnabled=!guidesEnabled; val enabled=guidesEnabled; if(running) edit { setGuides(enabled) } }
                3 -> { updateRow.visibility=View.VISIBLE; updateMessage.text=updater.state.message; onUpdateClick() }
                4 -> dialog().setTitle("Reset the scene?").setMessage("All live edits will be removed.")
                    .setNegativeButton("Cancel",null).setPositiveButton("Reset") { _,_-> edit { clear() } }.show()
                5 -> dialog().setTitle("Design your room")
                    .setMessage("Move slowly around room corners. Aim until the center marker turns green. Choose a color or material and Apply. Preview is temporary. Undo reverses paint edits. Use Furniture to place objects. AI refines the edges when a recent mask is available. Surface mode uses ARCore and depth (when available) without waiting for AI; its edges may be less precise. Switch AI precision off to use surface mode only.")
                    .setPositiveButton("Got it",null).show()
                6 -> {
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
            aim.setTextColor(0xffffe0a7.toInt())
        }
        edit { action(); resetStatus() }
    }
    private fun pickFinish(name:String,finish:SurfaceFinish) {
        selectedFinish=name; currentFinish=finish; rememberFinish(); refreshSwatches()
        if(running) changeMode { setFinish(finish) }
    }
    private fun boot(title:String,detail:String,busy:Boolean) {
        bootState=BootState(title,detail,busy); lastScan=null
        phase.text=title; phase.setTextColor(if(busy) accent else palette.warning)
        status.text=detail; telemetry.text="Walls —  •  Surfaces —  •  Depth —"
        aiText.text=if(aiEnabled) "Surface mode · AI starting" else "AI off · geometry only"
        progress.visibility=if(busy) View.VISIBLE else View.GONE
        aim.visibility=View.INVISIBLE
        applyButton.text="Not ready"; applyButton.isEnabled=false; applyButton.alpha=.48f
    }
    private fun showScan(value:ScanStatus) {
        lastScan=value
        aiText.text=value.aiStatus
        phase.text=when(value.stage) {
            ScanStage.OPENING_CAMERA -> "Starting camera"
            ScanStage.TRACKING -> "Finding position"
            ScanStage.SCANNING -> if(value.stabilizing) "Locking surface…" else if(value.walls+value.upward==0) "Scan the room" else "Aim at a surface"
            ScanStage.READY -> if(value.mode==EditMode.SELECT) "Select furniture" else if(value.target==ScanTarget.WALL) "Wall locked" else "Surface locked"
            ScanStage.ERROR -> "AR error"
        }
        phase.setTextColor(if(value.canApply || value.stage==ScanStage.READY) accent else palette.warning)
        // Scanning is a live editing state, not a loading operation.
        progress.visibility=if(value.stage==ScanStage.OPENING_CAMERA) View.VISIBLE else View.GONE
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
        aim.setTextColor(if(value.canApply) 0xffd0e6ae.toInt() else 0xffffe0a7.toInt())
        aim.contentDescription=targetText
        applyButton.isEnabled=value.canApply
        applyButton.alpha=if(value.canApply) 1f else .48f
        applyButton.text=when {
            value.stage==ScanStage.ERROR -> "Not ready"
            value.mode==EditMode.SELECT -> "Select object"
            value.canApply && value.mode==EditMode.PAINT -> if(activeTool==AtelierTool.MATERIAL) "Apply material" else "Apply color"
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
        updateButton.background=touchBackground(if(emphasized) accent else palette.raised,10)
        updateButton.setTextColor(if(emphasized) palette.onAccent else palette.text)
    }
    private fun onUpdateClick() {
        when(updater.state.phase) {
            UpdatePhase.AVAILABLE -> updater.download()
            UpdatePhase.INSTALL -> launchUpdateInstaller()
            UpdatePhase.MIGRATE -> {
                dialog().setTitle("Switch to the signed release")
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
                    if(paintTools) switchTools(AtelierTool.FURNITURE)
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
