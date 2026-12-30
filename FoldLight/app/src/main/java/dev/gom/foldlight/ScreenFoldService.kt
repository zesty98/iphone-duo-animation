package dev.gom.foldlight

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.accessibilityservice.AccessibilityService
import android.os.*
import android.provider.Settings
import android.util.Log
import android.view.WindowManager
import android.widget.Toast

class ScreenFoldService : Service() {
    companion object {
        const val CANVAS="dev.gom.foldlight.CANVAS"
        private val displayCheck=DisplayCheck()
        fun lastTest()=displayCheck.summary()
        fun scopeText()=when {
            !running -> "앱 미리보기만 켜짐 · 전체 화면 효과 꺼짐"
            liveOnly -> "전체 화면 효과 켜짐 · 실시간"
            active?.edgeRoute?.canvasOnly==true -> "전체 화면 효과 켜짐 · Canvas"
            else -> "전체 화면 효과 켜짐 · OpenGL ES"
        }
        const val LOCAL="dev.gom.foldlight.LOCAL"
        const val LIVE="dev.gom.foldlight.LIVE"
        const val OTHER="dev.gom.foldlight.OTHER"
        var liveOnly=false
            private set
        const val STOP="dev.gom.foldlight.STOP"
        const val TEST="dev.gom.foldlight.TEST"
        private const val CHANNEL="screen_fold"
        var running=false
            private set
        var changed: (() -> Unit)?=null
        private var active: ScreenFoldService?=null
        fun localDetached() {
            if (running && !liveOnly) active?.finishCapture()
        }
        private val stats=GestureHistory()
        fun tracking()=stats.summary()
        private val events=ArrayDeque<String>()
        fun diagnostics()=events.joinToString("\n").ifEmpty { "아직 효과 실행 기록이 없습니다." }
    }
    private val handler=Handler(Looper.getMainLooper())
    private val gate=ScreenMotion()
    private val link=LeafLink()
    private val edgeRoute=EdgeRoute()
    private var standalone=false
    private var edgeImage:EdgeImage?=null
    private var veil:EdgeVeil?=null
    private val edgeMode get()= !liveOnly && coverRest==FoldLightCurve.COVER_REST
    private val linked get()= edgeMode && !testing
    private fun forgetLink() {
        veil?.clear()
        link.reset()
    }
    private fun settleCover() {
        if (!linked || !available() || gate.wantsFrame(now()) || endpoint.open) return
        val sample=link.takeCoverTail(SystemClock.elapsedRealtime(),!innerDisplay()) ?: return
        handler.removeCallbacks(panelFallback)
        if (veil?.show(sample,true,true)==true) report("COVER_SETTLE")
    }
    private val endpoint=OpenLatch()
    private val pause=DisplayPause()
    private var remainingChecks=0
    private var pauseTime=0L
    private var interruptedTest=false
    private var panelDuringPause=false
    private var lastIntermediate=-10000L
    private var lastPanelElapsed=-10000L
    private val checkReady=object:Runnable {
        override fun run() {
            if (!running || stopping || !pause.paused) return
            val why=access()
            if (why==DisplayAccess.READY) resumeDisplay()
            else {
                if (why==DisplayAccess.KEYGUARD) { pause.lock(); forgetLink() }
                if (--remainingChecks>0) handler.postDelayed(this,120)
            }
        }
    }
    private val wc by lazy { createDisplayContext(getSystemService(DisplayManager::class.java)
        .getDisplay(android.view.Display.DEFAULT_DISPLAY)!!).createWindowContext(
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,null) }
    private val wm by lazy { wc.getSystemService(WindowManager::class.java) }
    private val displays by lazy { getSystemService(DisplayManager::class.java) }
    private var live: LiveLayer?=null
    private var renderer: Draw?=null
    private var fallbackUntil=0L
    private var attemptedRecovery=false
    private var usingLiveFrame=false
    private var lastReal=-2000L
    private var lastPanelChange=-2000L
    private var lastEvent=""
    private fun report(event: String) {
        displayCheck.record(event)
        if (event=="CANVAS_PIN") changed?.invoke()
        if (lastEvent!=event) {
            Log.i("FoldLightScreen","FL634/"+event)
            if (events.size>=18) events.removeFirst()
            events.addLast(event)
        }
        lastEvent=event
    }
    private val panelFallback=Runnable {
        if (veil?.settling!=true && !PhoneHinge.available && available() && !endpoint.open && !testing && !gate.wantsFrame(now()) && now()-lastReal>260 && overlay==null && pendingShot==null) {
            report("PANEL")
            live?.transition()
        }
    }
    private val displayListener=object: DisplayManager.DisplayListener {
        override fun onDisplayChanged(id: Int) {
            if (id!=android.view.Display.DEFAULT_DISPLAY || !running || stopping) return
            val reason=access()
            if (reason!=DisplayAccess.READY) pauseDisplay(reason.name)
            else if (pause.paused) queueReadyCheck()
            checkPanel()
        }
        override fun onDisplayAdded(id: Int)=Unit
        override fun onDisplayRemoved(id: Int)=Unit
    }
    private var captureLayout: CaptureLayout?=null
    private fun rotation()=displays.getDisplay(android.view.Display.DEFAULT_DISPLAY)?.rotation ?: 0
    private val confirmPanel=Runnable { checkPanel() }
    private var pendingShot:Any?=null
    private var shotPanel:Panel?=null
    private var throttled=false
    private var overlay: FoldOverlay?=null
    private val windowRetry=WindowRetry()
    private var stopping=false
    private var receiverRegistered=false
    private var lastAngle=0f
    private var testStart=0L
    private var testing=false
    private fun now()=SystemClock.uptimeMillis()
    private val coverRest by lazy {
        val effect=getSharedPreferences("screen",MODE_PRIVATE)
            .getInt(FoldLightCurve.EFFECT_KEY,FoldLightCurve.LEAF)
        if (standalone || (!liveOnly && effect==FoldLightCurve.LEAF)) FoldLightCurve.COVER_REST else 45f
    }
    private fun innerDisplay():Boolean {
        val b=wm.maximumWindowMetrics.bounds
        return b.width()>0 && b.height()>0 && !isCover(b.width(),b.height())
    }

    // A 0° report can precede the panel handover. Watch only an existing
    // inner gesture, and release it even if no second sensor event arrives.
    private val closedCheck=object:Runnable {
        override fun run() {
            if (!running || stopping || pause.paused || !gate.holdingClosed) return
            val reason=access()
            when {
                reason!=DisplayAccess.READY -> pauseDisplay(reason.name)
                !innerDisplay() -> onAngle(0f,false,forceRelease=true)
                else -> handler.postDelayed(this,200L)
            }
        }
    }
    private val endSweep=Runnable {
        if (gate.wantsFrame(now())) return@Runnable
        if (live?.transitioning!=true) live?.remove()
        clearFrame()
    }
    // A physical pose has a different lifetime from its window and GL surface.
    // Sensor silence cannot start an animation or release the held position.
    private var missingFrames=0
    private var holdReported=false
    private val holdCheck=object: Runnable {
        override fun run() {
            if (stopping || !running || testing || pause.paused || !gate.wantsFrame(now())) return
            val reason=access()
            if (reason!=DisplayAccess.READY) {
                pauseDisplay(reason.name)
                return
            }
            PhoneHinge.checkGyro()?.let { report(it) }
            if (pendingShot!=null || handler.hasCallbacks(retry)) {
                handler.postDelayed(this,300L)
                return
            }
            val code=if (liveOnly || usingLiveFrame) {
                if (live?.keepFrame(lastAngle)==true) "HOLD_LIVE" else null
            } else if (overlay?.keepFrame()==true) "HOLD_CAPTURE" else null
            if (code!=null) {
                missingFrames=0
                if (!holdReported) report(code)
                holdReported=true
            } else {
                holdReported=false
                if (++missingFrames>=2 && !liveOnly && !usingLiveFrame) {
                    missingFrames=0
                    if (overlay!=null) recoverWindow("WINDOW_LOST") else backup("RESTORE_LIVE")
                }
            }
            if (!stopping && gate.wantsFrame(now())) handler.postDelayed(this,if (code==null) 350L else 1200L)
        }
    }
    private val retry=Runnable { if (gate.wantsFrame(now())) requestShot() }
    private val captureTimeout=Runnable {
        if (pendingShot!=null) backup("SHOT_TIMEOUT")

    }
    private fun access(): DisplayAccess = displayAccess(
        Settings.canDrawOverlays(this),
        getSystemService(KeyguardManager::class.java).isKeyguardLocked,
        getSystemService(PowerManager::class.java).isInteractive,
        displays.getDisplay(android.view.Display.DEFAULT_DISPLAY)?.state==android.view.Display.STATE_ON
    )
    private fun queueReadyCheck() {
        remainingChecks=16
        if (!handler.hasCallbacks(checkReady)) handler.postDelayed(checkReady,75)
    }
    private fun pauseDisplay(reason:String) {
        if (!running || stopping) return
        if (reason=="PERMISSION") {
            report("PERMISSION")
            finishCapture()
            return
        }
        report(reason)
        if (!pause.paused) {
            pauseTime=SystemClock.elapsedRealtime()
            veil?.clear()
            if (linked && gate.holdingClosed) link.closed(pauseTime)
            handler.removeCallbacks(closedCheck)
            pause.begin(pauseTime,if (testing) null else gate.heldAngle(now()))
            handler.removeCallbacks(holdCheck)
            interruptedTest=testing
            panelDuringPause=pauseTime-lastPanelElapsed in 0L..850L
            handler.removeCallbacks(demo)
            handler.removeCallbacks(panelFallback)
            handler.removeCallbacks(endSweep)
            if (testing) report("TEST_INTERRUPTED")
            testing=false
            testBegan=false
            live?.remove()
            live?.testLabel=false
            clearFrame()
            gate.reset()
            usingLiveFrame=false
            attemptedRecovery=false
            fallbackUntil=0L
        }
        if (reason=="KEYGUARD") { pause.lock(); forgetLink() }
        queueReadyCheck()
    }
    private fun resumeDisplay() {
        if (!pause.paused || !running || stopping || access()!=DisplayAccess.READY) return
        handler.removeCallbacks(checkReady)
        PhoneHinge.checkGyro()?.let { report(it) }
        val time=SystemClock.elapsedRealtime()
        val fresh=pause.resume(time)
        if (pause.locked || time-pauseTime !in 0L..1200L || endpoint.open) forgetLink()
        if (linked && !pause.locked && time-pauseTime in 0L..1200L && fresh==0f && !endpoint.open)
            link.closed(time)
        val evidence=panelDuringPause || pauseTime-lastIntermediate in 0L..1200L
        report(if (liveOnly) "RESUME_LIVE" else "RESUME_LOCAL")
        // Only a recent fold can trigger a continuation. Never replay a screen
        // buffer from the previous display. Resume a test without recapturing.
        when (if (pause.locked || (endpoint.open && !interruptedTest)) ContinueEffect.NONE else afterSwitch(time-pauseTime,interruptedTest,evidence && !PhoneHinge.available,fresh)) {
            ContinueEffect.TEST -> {
                beginTest(110,true)
            }
            ContinueEffect.ANGLE -> {
                report("RESTORE_ANGLE")
                // Use a fresh shot from the active panel if the grant survived.
                onAngle(checkNotNull(fresh),false)
                // Restart the integrator from the previous glass position.
                if (linked && gate.wantsFrame(now())) link.last?.let {
                    val next=gate.motion.target
                    gate.motion.aim(it.angle,true)
                    gate.motion.track(next)
                }
            }
            ContinueEffect.PULSE -> {
                report("SWITCH_PULSE")
                live?.transition()
            }
            ContinueEffect.NONE -> settleCover()
        }
        interruptedTest=false
        panelDuringPause=false
    }
    private val screenOff=object: BroadcastReceiver() {
        override fun onReceive(context: Context,intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> pauseDisplay("SCREEN_OFF")
                Intent.ACTION_SCREEN_ON,Intent.ACTION_USER_PRESENT -> if (pause.paused) queueReadyCheck()
            }
        }
    }
    private val hinge:(Pose,Boolean)->Unit = { pose,first ->
        if (!testing && running && !stopping) {
            stats.record(pose,first)?.let { report(it) }
            // Some HALs bottom out at 1° or 2° on the closed cover.
            // Never freeze a small-angle cover screenshot while the user
            // is actually interacting with the outer display.
            if (pose.hal && pose.degrees<=coverRest && !innerDisplay())
                onAngle(0f,first,forceRelease=true)
            else onAngle(pose.degrees,first)
        }
    }
    override fun onBind(intent: Intent?): IBinder?=null

    private fun liveType()=if (Build.VERSION.SDK_INT>=34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
    private fun notifyCapture(): Notification {
        val manager=getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL,"전체 화면 펼침 효과",NotificationManager.IMPORTANCE_LOW))
        val flags=PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val stop=PendingIntent.getService(this,1,Intent(this,javaClass).setAction(STOP),flags)
        val open=PendingIntent.getActivity(this,2,Intent(this,MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),flags)
        return Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle(if (liveOnly) "FoldLight Edge · 실시간 효과 사용 중" else "FoldLight Edge · 화면 효과 사용 중")
            .setContentText(if (liveOnly) "화면 캡처 없이 펼침 효과를 적용합니다." else "접거나 펼칠 때 화면 한 장을 사용합니다.")
            .setContentIntent(open).setOngoing(true)
            .addAction(Notification.Action.Builder(null,"효과 종료",stop).build()).build()
    }
    @Suppress("DEPRECATION")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action==STOP || intent==null) {
            report(if (intent==null) "MISSING_INTENT" else "USER_STOP")
            finishCapture()
        }
        else if (intent.action==TEST || intent.action==OTHER) {
            if (running) beginTest(if (intent.action==OTHER) 5000L else 1750L)
            else finishCapture()
        } else if (!running && !stopping) {
            try {
                liveOnly=intent.action==LIVE
                standalone=intent.action==CANVAS
                if (standalone) edgeRoute.failed()
                check(liveOnly || ((standalone || intent.action==LOCAL) && LocalCapture.current!=null)) { "접근성 설정에서 FoldLight를 켜세요." }
                check(Settings.canDrawOverlays(this)) { "다른 앱 위에 표시 권한이 필요합니다." }
                val type=liveType()
                startForeground(40,notifyCapture(),type)
                val b=wm.maximumWindowMetrics.bounds
                captureLayout=CaptureLayout(panelOf(b.width(),b.height(),rotation()))
                live=LiveLayer(wc,wm,gate,::report) { fail("실시간 효과 오류 · $it") }
                if (!liveOnly) {
                    veil=EdgeVeil(wc,wm)
                    if (!standalone) renderer=Draw(applicationContext,false,{ error ->
                        Log.w("FoldLightScreen","GL error: $error")
                    })
                }
                report(if (liveOnly) "START_LIVE" else if (standalone) "START_CANVAS" else "START_LOCAL")
                displays.registerDisplayListener(displayListener,handler)
                val filter=IntentFilter(Intent.ACTION_SCREEN_OFF).apply {
                    addAction(Intent.ACTION_SCREEN_ON)
                    addAction(Intent.ACTION_USER_PRESENT)
                }
                if (Build.VERSION.SDK_INT>=33) registerReceiver(screenOff,filter,RECEIVER_NOT_EXPORTED)
                else registerReceiver(screenOff,filter)
                receiverRegistered=true
                running=true
                active=this
                stats.reset()
                PhoneHinge.watch(this,hinge)
                ShizukuAngles.start(this,::report)
                changed?.invoke()
                val message=if (liveOnly && (Build.VERSION.SDK_INT<31 || !wm.isCrossWindowBlurEnabled))
                    "창 블러를 사용할 수 없어 음영만 표시합니다." else "전체 화면 효과 시작 · 다른 앱에서 천천히 펼쳐 보세요."
                Toast.makeText(this,message,Toast.LENGTH_LONG).show()
            } catch (e: Exception) { fail("화면 캡처 시작 실패",e) }
        }
        return START_NOT_STICKY
    }
    private fun beginTest(delay: Long, resumed: Boolean=false) {
        forgetLink()
        if (pause.paused && !resumed) {
            interruptedTest=false
            resumeDisplay()
        }
        handler.removeCallbacks(demo)
        handler.removeCallbacks(holdCheck)
        handler.removeCallbacks(endSweep)
        handler.removeCallbacks(panelFallback)
        clearFrame()
        live?.remove()
        handler.removeCallbacks(closedCheck)
        gate.reset()
        testing=true
        testBegan=false
        usingLiveFrame=false
        live?.testLabel=true
        fallbackUntil=0L
        testStart=now()+delay
        report(if (resumed) "TEST_RESUMED" else "TEST_ARMED")
        handler.postAtTime(demo,testStart)
    }
    private val demo=object: Runnable {
        override fun run() {
            if (!testing || stopping) return
            val elapsed=now()-testStart
            if (!available()) {
                pauseDisplay(access().name)
                return
            }
            val t=(elapsed/3100f).coerceIn(0f,1f)
            // Run the full test even if the looper was suspended during the countdown.
            if (!testBegan) {
                testBegan=true
                testStart=now()
                report("TEST_RUN")
                gate.sample(180f,now(),true)
                handler.postDelayed(this,16)
                return
            }
            onAngle(180f*(1f-t),false)
            if (t<1f) handler.postDelayed(this,16)
            else {
                testing=false
                testBegan=false
                live?.testLabel=false
                gate.reset()
                report("TEST_DONE")
            }
        }
    }
    private var testBegan=false
    private fun onAngle(raw:Float,baseline:Boolean,forceRelease:Boolean=false) {
        if (!running || stopping || raw !in 0f..180f) return
        val input=if (testing) raw else endpoint.resolve(raw)
        val degrees=screenHinge(input)
        if (baseline && !gate.wantsFrame(now())) {
            gate.sample(input,now(),true)
            return
        }
        val reason=access()
        // The first new input after a long sleep belongs to the new gesture;
        // do not discard it along with the old paused snapshot.
        if (pause.paused && reason==DisplayAccess.READY && !testing &&
            (pause.locked || SystemClock.elapsedRealtime()-pauseTime>2000L)) resumeDisplay()
        if (reason!=DisplayAccess.READY || pause.paused) {
            val fromTest=testing
            if (reason!=DisplayAccess.READY) pauseDisplay(reason.name)
            if (!fromTest) {
                pause.remember(input,SystemClock.elapsedRealtime())
                if (degrees>0f && degrees<180f) panelDuringPause=true
            }
            if (reason==DisplayAccess.READY) resumeDisplay()
            return
        }
        val starting=!gate.wantsFrame(now())
        val innerReady=input==0f && !testing && !starting && !forceRelease && innerDisplay()
        if (!gate.sample(input,now(),baseline,innerReady)) return
        handler.removeCallbacks(closedCheck)
        if (gate.holdingClosed) {
            report("HOLD_INNER_ZERO")
            handler.postDelayed(closedCheck,90L)
        }
        if (starting) {
            throttled=false
            windowRetry.reset()
        }
        handler.removeCallbacks(endSweep)
        handler.removeCallbacks(holdCheck)
        missingFrames=0
        holdReported=false
        lastAngle=degrees
        if (degrees==180f || (degrees==0f && !gate.holdingClosed)) {
            usingLiveFrame=false
            // A settled endpoint cancels queued recaptures and delayed panel pulses.
            handler.removeCallbacks(panelFallback)
            handler.removeCallbacks(retry)
            // A transparent capture window would still consume taps. Detach it
            // synchronously; only GPU/image cleanup runs on the worker.
            lastIntermediate=-10000L
            attemptedRecovery=false
            fallbackUntil=0L
            live?.remove()
            clearFrame()
            if (linked && degrees==0f) {
                link.closed(SystemClock.elapsedRealtime())
                settleCover()
            } else forgetLink()
            report(if (degrees==180f) "OPEN" else "CLOSED")
            handler.postDelayed(endSweep,190L)
            return
        }
        if (linked) {
            link.active(innerDisplay())
            if (veil?.settling==true) {
                veil?.clear()
                handler.postDelayed(retry,42L)
            }
        }
        if (!testing) handler.postDelayed(holdCheck,450L)
        lastReal=now()
        lastIntermediate=SystemClock.elapsedRealtime()
        if (!liveOnly && usingLiveFrame && !testing && !attemptedRecovery &&
            now()>=fallbackUntil && LocalCapture.current!=null) {
            // Retry on real movement only. Do not recapture a held frame or
            // loop on protected content. Let the live window leave first.
            attemptedRecovery=true
            usingLiveFrame=false
            live?.remove()
            report("RETRY_CAPTURE")
            handler.postDelayed(retry,48L)
            return
        }
        if (liveOnly || usingLiveFrame || now()<fallbackUntil) {
            usingLiveFrame=true
            live?.move(degrees)
            return
        }
        // Do not capture our own fading live layer on a fast reversal.
        live?.remove()
        val active=overlay
        if (active!=null) active.refresh()
        else if (pendingShot==null && !handler.hasCallbacks(retry)) requestShot()
    }
    private fun available(): Boolean = running && !stopping && !pause.paused &&
        access()==DisplayAccess.READY

    private fun requestShot() {
        if (pendingShot!=null || overlay!=null || liveOnly || usingLiveFrame ||
            !gate.wantsFrame(now()) || !available() || now()<fallbackUntil) return
        val source=LocalCapture.current ?: run { finishCapture(); return }
        if (veil?.clear()==true) {
            handler.postDelayed(retry,42L)
            return
        }
        val wait=source.throttle.delay(now())
        if (wait>0) {
            if (!handler.hasCallbacks(retry)) {
                // The live veil leaves the compositor before taking a screenshot.
                val bridging=linked && wait>64L && veil?.waitForCapture(gate,link,!innerDisplay())==true
                if (bridging) report("EDGE_WAIT")
                handler.postDelayed(retry,if (bridging) wait-42L else wait)
            }
            return
        }
        val bounds=wm.maximumWindowMetrics.bounds
        val orientation=rotation()
        val job=Any()
        shotPanel=panelOf(bounds.width(),bounds.height(),orientation)
        pendingShot=job
        report("LOCAL_REQUEST")
        handler.postDelayed(captureTimeout,850L)
        try {
            source.capture(true) shot@{ bitmap,err,image ->
                if (pendingShot!==job) {
                    bitmap?.recycle()
                    return@shot
                }
                pendingShot=null
                handler.removeCallbacks(captureTimeout)
                if (!available() || !gate.wantsFrame(now()) || LocalCapture.current!==source) {
                    bitmap?.recycle()
                    return@shot
                }
                if (err==AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT && !throttled) {
                    throttled=true
                    source.throttle.rejected(now())
                    report("LOCAL_WAIT")
                    requestShot()
                    return@shot
                }
                if (bitmap==null) {
                    backup(if (err==-1) "EMPTY" else "LOCAL_ERROR_"+err)
                    return@shot
                }
                val b=wm.maximumWindowMetrics.bounds
                if (bounds!=b || orientation!=rotation() ||
                    !sameAspect(bitmap.width,bitmap.height,b.width(),b.height())) {
                    bitmap.recycle()
                    if (!throttled) {
                        throttled=true
                        handler.postDelayed(retry,90L)
                    } else backup("PANEL_MISMATCH")
                    return@shot
                }
                try {
                    val draw=renderer
                    report("LOCAL_READY")
                    edgeImage=if(edgeMode) image else null
                    if (image==null || !edgeRoute.canvasOnly) checkNotNull(draw).setShot(bitmap,image)
                    attachShot(draw)
                } catch (e:Exception) {
                    if (overlay==null) renderer?.discardShot()
                    backup("OVERLAY_FAILED")
                }
            }
        } catch (e:Exception) { backup("CAPTURE_ERROR") }
    }
    private fun attachShot(draw:Draw?) {
        lateinit var layer:FoldOverlay
        layer=FoldOverlay(wc,wm,draw,gate,::dismiss,testing,{ if (testing) null else stats.meter },
            if (linked) link else null,shotPanel?.cover ?: !innerDisplay(),
            edgeImage,edgeRoute,::report) { reason ->
            if (overlay===layer) recoverWindow(reason)
        }
        overlay=layer
        layer.attach()
    }
    private fun recoverWindow(reason:String) {
        val old=overlay ?: return
        if (stopping || !running || pause.paused || !gate.wantsFrame(now())) return
        val state=access()
        if (state!=DisplayAccess.READY) { pauseDisplay(state.name); return }
        val draw=renderer
        if (!windowRetry.take()) {
            report(reason)
            backup(if (edgeRoute.canvasOnly) "CANVAS_FALLBACK" else "GL_FALLBACK")
            return
        }
        report(reason)
        overlay=null
        old.close(retainShot=true)
        draw?.resetWindow()
        missingFrames=0
        holdReported=false
        report(if (edgeRoute.canvasOnly) "CANVAS_RETRY" else "GL_RETRY")
        try {
            attachShot(draw)
        } catch (_:Exception) {
            if (overlay==null) draw?.discardShot()
            backup("OVERLAY_FAILED")
        }
    }
    override fun onConfigurationChanged(config: Configuration) {
        super.onConfigurationChanged(config)
        if (running && !stopping) checkPanel()
    }
    private fun backup(reason: String) {
        report(reason)
        clearFrame()
        if (reason=="EMPTY" || reason=="GL_FALLBACK") attemptedRecovery=true
        fallbackUntil=now()+1200
        if (available() && gate.wantsFrame(now())) {
            usingLiveFrame=true
            live?.move(lastAngle)
        }
    }
    private fun checkPanel() {
        if (!running || stopping) return
        val b=wm.maximumWindowMetrics.bounds
        if (b.width()<=0 || b.height()<=0) return
        if ((gate.holdingClosed || (!testing && PhoneHinge.usingHal && lastAngle<=coverRest &&
            gate.wantsFrame(now()))) && isCover(b.width(),b.height())) {
            onAngle(0f,false,forceRelease=true)
        }
        val next=panelOf(b.width(),b.height(),rotation())
        val event=captureLayout?.observe(next,now()) ?: return
        when (event) {
            PanelChange.KEEP -> return
            PanelChange.CONFIRM -> {
                if (!handler.hasCallbacks(confirmPanel)) handler.postDelayed(confirmPanel,85)
                return
            }
            PanelChange.SWITCH -> {
                lastPanelElapsed=SystemClock.elapsedRealtime()
                if (linked) {
                    report(if (innerDisplay()) "TO_INNER" else "TO_COVER")
                    if (innerDisplay()) veil?.clear() else settleCover()
                }
                if (pause.paused) panelDuringPause=true
                if (veil?.settling!=true && !pause.paused && now()-lastPanelChange>450L && !handler.hasCallbacks(endSweep)) {
                    lastPanelChange=now()
                    handler.removeCallbacks(panelFallback)
                    handler.postDelayed(panelFallback,95)
                }
            }
            PanelChange.ROTATE -> Unit
        }
        if (liveOnly || usingLiveFrame) return
        // A sensor or wake callback may have captured the new display
        // before the layout debounce expired. Keep that exact shot.
        if (linked && shotPanel==next && (overlay!=null || pendingShot!=null)) return
        if (gate.wantsFrame(now())) report(if (event==PanelChange.SWITCH) "HANDOFF" else "ROTATE")
        clearFrame()
        if (gate.wantsFrame(now())) {
            if (linked && available()) {
                link.active(innerDisplay())
                requestShot()
            } else handler.postDelayed(retry,45)
        }
    }
    private fun dismiss() {
        if (!canCloseCapture(testing,gate.wantsFrame(now()),now()-lastReal)) {
            report("GRIP")
            return
        }
        live?.remove()
        live?.testLabel=false
        usingLiveFrame=false
        forgetLink()
        report("TAP_DISMISS")
        handler.removeCallbacks(holdCheck)
        handler.removeCallbacks(closedCheck)
        gate.dismiss(now())
        testing=false
        handler.removeCallbacks(demo)
        clearFrame()
    }
    private fun clearFrame() {
        edgeImage=null
        shotPanel=null
        if (veil?.settling!=true) veil?.clear()
        pendingShot=null
        handler.removeCallbacks(retry)
        handler.removeCallbacks(captureTimeout)
        val layer=overlay
        overlay=null
        layer?.close()
    }
    private fun fail(message: String, error: Exception?=null) {
        report("FAILED")
        Log.e("FoldLightScreen",message,error)
        Toast.makeText(this,"$message · ${error?.javaClass?.simpleName.orEmpty()}",Toast.LENGTH_LONG).show()
        finishCapture()
    }
    private fun finishCapture() {
        if (stopping) return
        stopping=true
        running=false
        active=null
        testing=false
        handler.removeCallbacksAndMessages(null)
        ShizukuAngles.stop()
        PhoneHinge.unwatch(hinge)
        displays.unregisterDisplayListener(displayListener)
        live?.remove()
        live=null
        forgetLink()
        veil=null
        report("STOP")
        if (receiverRegistered) unregisterReceiver(screenOff)
        clearFrame()
        renderer?.close()
        renderer=null
        changed?.invoke()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }
    override fun onDestroy() {
        if (!stopping) report("DESTROYED")
        finishCapture()
        super.onDestroy()
    }
}
