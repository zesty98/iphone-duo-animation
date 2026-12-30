package dev.gom.foldlight

import android.app.Activity
import rikka.shizuku.Shizuku
import android.os.Build
import android.provider.Settings
import android.Manifest
import android.content.pm.PackageManager
import android.app.AlertDialog
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.*
import android.widget.*
import java.io.File
import kotlin.math.roundToInt

class MainActivity : Activity(), SurfaceHolder.Callback {
    private lateinit var control: FoldController
    private lateinit var canvas: SurfaceView
    private lateinit var top: LinearLayout
    private lateinit var panel: LinearLayout
    private lateinit var info: TextView
    private lateinit var slider: SeekBar
    private lateinit var play: Button
    private lateinit var live: Button
    private lateinit var capture: Button
    private lateinit var test: Button
    private var angle = 0f
    private var pendingLive = true
    private var pendingCanvas = false
    private lateinit var scope:TextView
    private var returningFromSettings=false
    private var warned = false
    private val ink = Color.rgb(16,22,36)
    private val accent = Color.rgb(255,188,135)
    private fun dp(n: Int) = (n*resources.displayMetrics.density).roundToInt()
    private fun pill(fill: Int) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(22).toFloat()
    }
    private fun toast(message: String) = Toast.makeText(this,message,Toast.LENGTH_LONG).show()
    private fun action(label: String, fn: () -> Unit) = Button(this).apply {
        text = label
        textSize = 14f
        isAllCaps = false
        setTextColor(Color.WHITE)
        setPadding(dp(6),0,dp(6),0)
        minWidth = 0
        maxLines = 1
        background = pill(0xff2d3445.toInt())
        setOnClickListener { fn() }
    }
    private fun row() = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
    private fun LinearLayout.cell(button: Button, weight: Float = 1f) {
        addView(button, LinearLayout.LayoutParams(0,dp(46),weight).apply {
            setMargins(dp(3),dp(3),dp(3),dp(3))
        })
    }
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        Shizuku.addRequestPermissionResultListener(shizukuResult)
        returningFromSettings=state?.getBoolean("returning",false) ?: false
        pendingLive=state?.getBoolean("pendingLive",true) ?: true
        pendingCanvas=state?.getBoolean("pendingCanvas",false) ?: false
        window.setDecorFitsSystemWindows(false)
        val root = FrameLayout(this).apply { setBackgroundColor(ink) }
        control = FoldController(this, { display }, ::update) { msg ->
            runOnUiThread { if (!warned) { warned=true; toast("렌더링 오류 · $msg") } }
        }
        canvas = SurfaceView(this)
        root.addView(canvas,FrameLayout.LayoutParams(-1,-1))
        canvas.holder.addCallback(this)
        top = row().apply {
            background = pill(0xda111827.toInt())
            setPadding(dp(16),dp(4),dp(16),dp(4))
            addView(TextView(this@MainActivity).apply {
                text = "FoldLight Edge 6.3.6"
                typeface = Typeface.DEFAULT_BOLD
                textSize = 16f
                setTextColor(Color.WHITE)
            },LinearLayout.LayoutParams(0,-2,1f))
        }
        info = TextView(this).apply { textSize=13f; setTextColor(accent) }
        top.addView(info)
        root.addView(top,FrameLayout.LayoutParams(-1,dp(48),Gravity.TOP).apply {
            setMargins(dp(14),dp(8),dp(14),0)
        })
        panel = LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(9),dp(7),dp(9),dp(9))
            background=pill(0xf5121928.toInt())
        }
        scope=TextView(this).apply {
            gravity=Gravity.CENTER
            textSize=13f
            setPadding(dp(6),dp(3),dp(6),dp(2))
        }
        panel.addView(scope,LinearLayout.LayoutParams(-1,-2))
        slider = SeekBar(this).apply {
            max=180
            contentDescription="미리보기 펼침 각도"
            thumbTintList=ColorStateList.valueOf(accent)
            progressTintList=ColorStateList.valueOf(accent)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onStartTrackingTouch(v: SeekBar) = Unit
                override fun onStopTrackingTouch(v: SeekBar) = Unit
                override fun onProgressChanged(v: SeekBar, n: Int, user: Boolean) {
                    if (user) { control.preview(n.toFloat()); layoutMode() }
                }
            })
        }
        panel.addView(slider,LinearLayout.LayoutParams(-1,dp(42)))
        play = action("3D 재생") {
            if (control.playing) control.preview(angle) else control.preview(0f,true)
            layoutMode()
        }
        live = action("실기기") {
            control.live()
            layoutMode()
            toast(if (control.available) "휴대폰을 접거나 펼쳐 보세요. 화면을 탭하면 조작부가 숨겨집니다."
                else "힌지 센서가 없어 화면 비율이 바뀔 때 효과가 적용됩니다.")
        }
        panel.addView(row().apply { cell(live); cell(play) })
        panel.addView(row().apply {
            cell(action("장면 선택") { choosePhoto() })
            cell(action("배경화면 적용") { applyWallpaper() }.apply {
                setTextColor(ink); background=pill(accent)
            },1.42f)
        })
        capture=action("전체 화면 효과 시작") { captureAction() }
        test=action("효과 테스트") {
            if (ScreenFoldService.running) {
                AlertDialog.Builder(this).setTitle("어디에서 확인할까요?")
                    .setItems(arrayOf("다른 앱에서 5초 후 표시 점검","홈으로 이동해 실행","최근 동작 기록")) { _,item ->
                        if (item==2) {
                            showEvents()
                            return@setItems
                        }
                        val action=if (item==0) ScreenFoldService.OTHER else ScreenFoldService.TEST
                        startService(Intent(this,ScreenFoldService::class.java).setAction(action))
                        if (item==0) {
                            moveTaskToBack(true)
                            toast("5초 뒤 FoldLight 테스트 표시가 뜹니다. 확인할 앱을 여세요.")
                        } else startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }.show()
            }
        }
        panel.addView(row().apply { cell(capture,1.35f); cell(test); cell(action("기록") { showEvents() },.58f) })
        updateCapture()
        root.addView(panel,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM).apply {
            setMargins(dp(14),0,dp(14),dp(12))
        })
        root.setOnApplyWindowInsetsListener { v, ins ->
            val bars=ins.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            (top.layoutParams as FrameLayout.LayoutParams).apply {
                topMargin=bars.top+dp(8); leftMargin=bars.left+dp(14); rightMargin=bars.right+dp(14)
                top.layoutParams=this
            }
            (panel.layoutParams as FrameLayout.LayoutParams).apply {
                bottomMargin=bars.bottom+dp(12); leftMargin=bars.left+dp(14); rightMargin=bars.right+dp(14)
                panel.layoutParams=this
            }
            v.post { layoutMode() }
            ins
        }
        canvas.setOnClickListener {
            val state = if (panel.visibility == View.VISIBLE) View.INVISIBLE else View.VISIBLE
            panel.visibility=state
            top.visibility=state
            window.insetsController?.let {
                it.systemBarsBehavior=WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                if (state==View.VISIBLE) it.show(WindowInsets.Type.systemBars())
                else it.hide(WindowInsets.Type.systemBars())
            }
            layoutMode()
        }
        setContentView(root)
        root.addOnLayoutChangeListener { _,_,_,_,_,_,_,_,_ -> root.post { layoutMode() } }
        if (state?.getBoolean("demo") == true)
            control.preview(state?.getFloat("angle") ?: 0f, state?.getBoolean("play") ?: true)
        layoutMode()
    }

    private fun layoutMode() {
        val demo = control.demo
        val guided = demo && panel.visibility == View.VISIBLE
        val pad = canvas.layoutParams as FrameLayout.LayoutParams
        val upper = if (guided) top.bottom + dp(4) else 0
        val lower = if (guided) panel.height + (panel.layoutParams as FrameLayout.LayoutParams).bottomMargin else 0
        if (pad.topMargin != upper || pad.bottomMargin != lower) {
            pad.setMargins(0,upper,0,lower)
            canvas.layoutParams=pad
        }
        play.text = if (control.playing) "일시 정지" else "3D 재생"
        live.setTextColor(if (demo) Color.WHITE else accent)
        play.setTextColor(if (demo) accent else Color.WHITE)
    }

    private fun update(deg: Float, raw: Float?, cover: Boolean) {
        angle=deg
        val n=deg.roundToInt()
        if (!slider.isPressed && slider.progress!=n) slider.progress=n
        val side=if (cover) "커버" else "내부"
        val status = when {
            control.demo -> "3D 미리보기  ·  $n°"
            raw == null -> "$side  ·  " + if (control.available) "센서 대기" else "화면 전환"
            PhoneHinge.usingHal -> "$side · Shizuku "+raw.roundToInt()+"°"
            control.estimated -> "$side · 추정 ${raw.roundToInt()}°"
            else -> "$side  ·  센서 ${raw.roundToInt()}°"
        }
        if (info.text!=status) info.text=status
        info.setTextColor(if (!control.demo && raw!=null && !control.estimated) 0xff8cecc8.toInt() else accent)
    }
    private fun updateCapture() {
        val active=ScreenFoldService.running
        scope.text=ScreenFoldService.scopeText()
        scope.setTextColor(if(active) 0xff8cecc8.toInt() else accent)
        capture.text=when {
            !active -> "전체 화면 효과 시작"
            ScreenFoldService.liveOnly -> "실시간 효과 종료"
            else -> "화면 효과 종료"
        }
        capture.setTextColor(if (active) 0xffffaaa2.toInt() else 0xff8cecc8.toInt())
        test.visibility=if (active) View.VISIBLE else View.GONE
    }

    @Suppress("DEPRECATION")
    private fun captureAction() {
        if (ScreenFoldService.running) {
            startService(Intent(this,ScreenFoldService::class.java).setAction(ScreenFoldService.STOP))
            return
        }
        val blur=Build.VERSION.SDK_INT>=31 && getSystemService(WindowManager::class.java).isCrossWindowBlurEnabled
        val liveLabel=if (blur) "실시간 효과 · 시스템 블러" else "실시간 효과 · 현재 음영만 가능"
        AlertDialog.Builder(this).setTitle("전체 화면 펼침 효과")
            .setItems(arrayOf("다른 앱용 · Canvas 단독","화면 효과 · OpenGL ES",liveLabel,"최근 동작 기록")) { _,item ->
                if (item==3) showEvents() else {
                    pendingCanvas=item==0
                    pendingLive=item==2
                    confirmEffect()
                }
            }.show()
    }
    // Read metadata only. Do not request vendor permissions or try to
    // register restricted sensors. An invisible definition is not evidence
    // that the device lacks the sensor.
    private fun samsungSensorStatus():String {
        val key="com.samsung.permission.SSENSOR"
        val granted=checkSelfPermission(key)==PackageManager.PERMISSION_GRANTED
        val info=runCatching { packageManager.getPermissionInfo(key,0) }.getOrNull()
        val level=when (info?.protection) {
            android.content.pm.PermissionInfo.PROTECTION_SIGNATURE -> "서명 제한"
            android.content.pm.PermissionInfo.PROTECTION_NORMAL -> "일반"
            android.content.pm.PermissionInfo.PROTECTION_DANGEROUS -> "런타임"
            null -> "보호 수준 확인 불가"
            else -> "보호 수준 "+info?.protection
        }
        val privileged=((info?.protectionFlags ?: 0) and
            android.content.pm.PermissionInfo.PROTECTION_FLAG_PRIVILEGED)!=0
        return "삼성 SSENSOR · "+(if (granted) "권한 있음" else "권한 없음")+
            " ("+level+(if (privileged) " / 특권 앱" else "")+")"
    }
    private fun showEvents() {
        val service=if (LocalCapture.current!=null) "연결됨" else "꺼짐"
        val sensor=if (PhoneHinge.available) "사용 중" else "사용 불가"
        AlertDialog.Builder(this).setTitle("기기 상태와 최근 동작")
            .setMessage(ScreenFoldService.scopeText()+"\n"+ScreenFoldService.lastTest()+"\n접근성 서비스 · $service\n힌지 센서 · $sensor\n"+ShizukuAngles.status()+"\n"+PhoneHinge.status()+"\n"+samsungSensorStatus()+"\n\n"+ScreenFoldService.tracking()+"\n\n"+ScreenFoldService.diagnostics())
            .setPositiveButton("닫기",null).show()
    }
    @Suppress("DEPRECATION")
    private fun confirmEffect() {
        val prefs=getSharedPreferences("screen",MODE_PRIVATE)
        val gyro=CheckBox(this).apply {
            text="실측이 없을 때 자이로 추정"
            isChecked=prefs.getBoolean("gyro",true)
            setPadding(dp(10),dp(6),dp(10),dp(6))
        }
        val fixedRight=CheckBox(this).apply {
            text="오른쪽 고정 · 왼쪽만 움직임"
            isChecked=prefs.getBoolean("fixedRight",true)
            isEnabled=gyro.isChecked
        }
        gyro.setOnCheckedChangeListener { _,checked -> fixedRight.isEnabled=checked }
        val showAngle=CheckBox(this).apply {
            text="실측·표시 각도와 효과 강도 보기"
            isChecked=prefs.getBoolean("showAngle",false)
        }
        val shizuku=CheckBox(this).apply {
            text="Shizuku · 삼성 각도 우선"
            isChecked=prefs.getBoolean("shizuku",true)
        }
        val models=listOf(FoldLightCurve.LEAF,FoldLightCurve.FLAT,FoldLightCurve.CENTER,FoldLightCurve.RIGHT)
        val projection=Spinner(this).apply {
            adapter=ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_dropdown_item,
                listOf("위치 고정 · 가장자리 블러","원본 위치 · 블러만","가운데 시점 보정","오른쪽 정면 보정"))
            setSelection(models.indexOf(prefs.getInt(FoldLightCurve.EFFECT_KEY,FoldLightCurve.LEAF)).coerceAtLeast(0))
        }
        val options=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(16),0,dp(16),0)
            if (!pendingLive && !pendingCanvas) addView(projection)
            addView(shizuku)
            addView(TextView(this@MainActivity).apply {
                text="효과 실행 중 Shizuku 권한으로 삼성 센서 로그에서 각도를 읽습니다. 실측이 없으면 공개 센서와 선택한 자이로를 사용합니다."
                textSize=13f
                setPadding(dp(8),0,dp(8),dp(5))
            })
            addView(gyro)
            addView(fixedRight)
            addView(showAngle)
        }
        val needAccess=!pendingLive && LocalCapture.current==null
        val needOverlay=!Settings.canDrawOverlays(this)
        val msg=if (pendingLive) "다른 앱 위에 시스템 블러를 적용합니다. 지원하지 않는 기기에서는 옅은 음영을 표시합니다. 화면을 캡처하지 않습니다."
        else if (pendingCanvas) "다른 앱 화면의 위치를 고정합니다. 가장자리부터 흐려진 뒤 어두워지고, 밝기가 먼저 돌아옵니다. 접거나 펼칠 때와 테스트할 때 접근성 서비스로 현재 화면 한 장을 받아 기기 메모리에서 처리합니다. 민감한 화면에서는 효과를 종료하세요. 화면 캡처나 다른 앱 표시가 제한된 화면에서는 동작하지 않을 수 있습니다."
        else "내부 왼쪽과 커버 오른쪽부터 흐려지고 뒤이어 어두워집니다. 반대로 움직이면 밝기가 먼저 돌아옵니다. 접은 뒤에도 앱을 보려면 디스플레이 설정에서 커버 화면에서 앱 계속 사용을 켜세요. 접근성 서비스로 화면 한 장을 받아 처리합니다. 회전과 화면 전환, 효과 테스트에서도 캡처할 수 있습니다. 개인 정보가 포함될 수 있으며 이미지는 기기 메모리에서만 처리합니다. 멈춘 뒤 0.5초 후 탭하면 이미지가 닫힙니다."
        val guide=when {
            needAccess -> "\n\n접근성 설정 → 설치된 앱에서 FoldLight Edge를 켜고 돌아오세요. 앱에서 효과를 시작해야 캡처합니다."
            needOverlay -> "\n\n다른 앱 위에 표시 설정에서 FoldLight를 허용하세요."
            else -> "\n\n앱이나 알림에서 종료할 수 있습니다."
        }
        AlertDialog.Builder(this).setTitle(if(pendingLive) "실시간 효과" else "화면 효과")
            .setMessage(msg+guide+"\n\n양쪽을 움직이면 오른쪽 고정을 해제하세요.")
            .setView(ScrollView(this).apply { addView(options) })
            .setNegativeButton("취소",null)
            .setPositiveButton(when {
                needAccess -> "접근성 설정"
                needOverlay -> "표시 권한 설정"
                else -> "시작"
            }) { _,_ ->
                prefs.edit().putBoolean("gyro",gyro.isChecked)
                    .putBoolean("fixedRight",fixedRight.isChecked)
                    .putInt(FoldLightCurve.EFFECT_KEY,models[projection.selectedItemPosition])
                    .putBoolean("shizuku",shizuku.isChecked)
                    .putBoolean("showAngle",showAngle.isChecked).apply()
                PhoneHinge.configure(gyro.isChecked,fixedRight.isChecked)
                if (needAccess || needOverlay) {
                    returningFromSettings=true
                    val settings=if (needAccess) Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                        else Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:$packageName"))
                    runCatching { startActivity(settings) }.onFailure {
                        returningFromSettings=false
                        toast("설정에서 FoldLight 권한을 직접 확인하세요.")
                    }
                } else authorizeAngles()
            }.show()
    }
    private val shizukuResult=Shizuku.OnRequestPermissionResultListener { request,result ->
        if (request==580 && !isFinishing && !isDestroyed && !ScreenFoldService.running) {
            if (result==PackageManager.PERMISSION_GRANTED) askNotifications()
            else shizukuMissing("Shizuku 앱의 승인된 앱 목록에서 FoldLight를 허용한 후 다시 시도하세요.")
        }
    }
    private fun authorizeAngles() {
        if (!getSharedPreferences("screen",MODE_PRIVATE).getBoolean("shizuku",false) ||
            ShizukuAngles.granted()) {
            askNotifications()
            return
        }
        if (!ShizukuAngles.ready()) {
            shizukuMissing("Shizuku 13 이상을 실행한 뒤 다시 시도하세요. 재부팅 후에는 Shizuku를 다시 시작해야 합니다.")
            return
        }
        runCatching {
            if (Shizuku.shouldShowRequestPermissionRationale())
                shizukuMissing("Shizuku 앱에서 FoldLight를 허용하세요.")
            else Shizuku.requestPermission(580)
        }.onFailure { shizukuMissing("Shizuku 연결을 확인하세요.") }
    }
    private fun shizukuMissing(reason:String) {
        AlertDialog.Builder(this).setTitle("삼성 각도 연결 대기").setMessage(reason)
            .setNegativeButton("취소",null)
            .setNeutralButton("기본 센서로 시작") { _,_ ->
                getSharedPreferences("screen",MODE_PRIVATE).edit().putBoolean("shizuku",false).apply()
                askNotifications()
            }
            .setPositiveButton("다시 시도") { _,_ -> authorizeAngles() }.show()
    }
    private fun askNotifications() {
        if (Build.VERSION.SDK_INT>=33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED &&
            !getSharedPreferences("screen",MODE_PRIVATE).getBoolean("asked",false)) {
            getSharedPreferences("screen",MODE_PRIVATE).edit().putBoolean("asked",true).apply()
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS),51)
        } else askScreen()
    }
    override fun onRequestPermissionsResult(code:Int, permissions:Array<out String>, grants:IntArray) {
        super.onRequestPermissionsResult(code,permissions,grants)
        if (code==51) askScreen()
    }
    private fun askScreen() {
        if (!pendingLive && LocalCapture.current==null) {
            toast("접근성 서비스 연결을 확인하고 다시 시작하세요.")
            return
        }
        val action=when {
            pendingLive -> ScreenFoldService.LIVE
            pendingCanvas -> ScreenFoldService.CANVAS
            else -> ScreenFoldService.LOCAL
        }
        runCatching { startForegroundService(Intent(this,ScreenFoldService::class.java).setAction(action)) }
            .onFailure { toast("전체 화면 효과를 시작하지 못했습니다.") }
    }

    private fun applyWallpaper() {
        val intent=Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
            .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,ComponentName(this,FoldWallpaper::class.java))
        runCatching { startActivity(intent) }.onFailure {
            runCatching { startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER)) }
                .onFailure { toast("설정에서 라이브 배경화면을 열고 FoldLight를 선택하세요.") }
        }
    }
    @Suppress("DEPRECATION")
    private fun choosePhoto() {
        AlertDialog.Builder(this).setTitle("배경 이미지")
            .setItems(arrayOf("내 사진 선택","시계 9:41 · 시연용","사구 풍경 · 시계 없이")) { _, item ->
                if (item==0) runCatching {
                    startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), 41)
                }.onFailure { toast("사진 선택기를 열 수 없습니다.") }
                else {
                    File(filesDir,"scene.jpg").delete()
                    getSharedPreferences("scene", MODE_PRIVATE).edit().putBoolean("study",item==1).apply()
                    refresh()
                }
            }.show()
    }
    @Deprecated("Platform callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if (requestCode==41 && resultCode==RESULT_OK) data?.data?.let(::importPhoto)
    }
    private fun importPhoto(uri: Uri) {
        Thread {
            runCatching {
                val bmp=ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver,uri)) { dec, detail, _ ->
                    dec.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
                    val size=detail.size
                    val scale=minOf(1f, 2560f/maxOf(size.width,size.height))
                    dec.setTargetSize(maxOf(1,(size.width*scale).roundToInt()),maxOf(1,(size.height*scale).roundToInt()))
                }
                val tmp=File.createTempFile("scene",".tmp",filesDir)
                try {
                    tmp.outputStream().use { check(bmp.compress(Bitmap.CompressFormat.JPEG,95,it)) }
                    check(tmp.renameTo(File(filesDir,"scene.jpg")))
                } finally { bmp.recycle(); tmp.delete() }
                runOnUiThread { refresh() }
            }.onFailure { runOnUiThread { toast("이미지를 불러오지 못했습니다.") } }
        }.start()
    }
    private fun refresh() {
        getSharedPreferences("scene",MODE_PRIVATE).edit().putLong("revision",System.nanoTime()).apply()
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("pendingLive",pendingLive)
        outState.putBoolean("pendingCanvas",pendingCanvas)
        outState.putBoolean("returning",returningFromSettings)
        outState.putBoolean("demo",control.demo)
        outState.putBoolean("play",control.playing)
        outState.putFloat("angle",angle)
        super.onSaveInstanceState(outState)
    }
    override fun onConfigurationChanged(config: Configuration) {
        super.onConfigurationChanged(config)
        canvas.post { layoutMode(); control.size(canvas.holder) }
    }
    override fun surfaceCreated(holder: SurfaceHolder) = control.surface(holder)
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, w: Int, h: Int) = control.size(holder)
    override fun surfaceDestroyed(holder: SurfaceHolder) = control.lost()
    override fun onResume() {
        super.onResume()
        ScreenFoldService.changed=::updateCapture
        updateCapture()
        control.active(true)
        if (returningFromSettings && !ScreenFoldService.running) {
            returningFromSettings=false
            panel.postDelayed({
                if (!isFinishing && !isDestroyed && ScreenFoldService.changed!=null && !ScreenFoldService.running)
                    confirmEffect()
            },350)
        }
    }
    override fun onPause() { ScreenFoldService.changed=null; control.active(false); super.onPause() }
    override fun onDestroy() {
        Shizuku.removeRequestPermissionResultListener(shizukuResult)
        canvas.holder.removeCallback(this)
        control.close()
        super.onDestroy()
    }
}
