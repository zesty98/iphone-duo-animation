package dev.gom.foldlight

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import rikka.shizuku.Shizuku

internal object ShizukuAngles {
    private val main=Handler(Looper.getMainLooper())
    private var args:Shizuku.UserServiceArgs?=null
    private var connection:Link?=null
    private var retries=0
    private var received=0
    private var last:HalAngle?=null
    private var state="효과 시작 전"
    private var report:((String)->Unit)?=null
    fun ready()=runCatching { Shizuku.pingBinder() && !Shizuku.isPreV11() && Shizuku.getVersion()>=13 }.getOrDefault(false)
    fun granted()=runCatching { ready() && Shizuku.checkSelfPermission()==PackageManager.PERMISSION_GRANTED }.getOrDefault(false)
    fun status():String {
        val info=last
        val sample=if(info==null) "" else {
            val age=(SystemClock.elapsedRealtimeNanos()-info.ns).coerceAtLeast(0L)/1_000_000_000
            "\n최근 실측 · "+info.name+" "+info.degrees.toInt()+"° · "+received+"회 ("+age+"초 전)"
        }
        return "Shizuku · "+state+sample
    }
    private val alive=Shizuku.OnBinderReceivedListener { retries=0; bind() }
    private val dead=Shizuku.OnBinderDeadListener {
        if (args!=null) lost("서비스 중단 · 기본 센서 사용")
    }
    fun start(context:Context,log:(String)->Unit) {
        stop()
        received=0
        last=null
        if (!context.getSharedPreferences("screen",Context.MODE_PRIVATE).getBoolean("shizuku",false)) {
            state="사용 안 함"
            return
        }
        report=log
        state="연결 대기"
        args=Shizuku.UserServiceArgs(ComponentName(context,HalReader::class.java))
            .processNameSuffix("foldlight_angle").daemon(false).debuggable(false).version(31)
        retries=0
        Shizuku.addBinderDeadListener(dead)
        Shizuku.addBinderReceivedListenerSticky(alive)
        if (!ready()) state="Shizuku 시작 대기 · 기본 센서 사용"
    }
    private fun bind() {
        val opts=args ?: return
        if (connection!=null) return
        if (!granted()) {
            state="권한 또는 실행 상태 확인 · 기본 센서 사용"
            return
        }
        state="연결 중"
        val link=Link()
        connection=link
        main.postDelayed(timeout,7000)
        runCatching { Shizuku.bindUserService(opts,link) }.onFailure { lost("연결 실패 · 기본 센서 사용") }
    }
    private val timeout=Runnable { lost("응답 지연 · 기본 센서 사용") }
    private val retry=Runnable { bind() }
    private fun detach() {
        main.removeCallbacks(timeout)
        main.removeCallbacks(retry)
        val link=connection
        connection=null
        if(link!=null) args?.let { opts ->
            runCatching { Shizuku.unbindUserService(opts,link,true) }
                .onFailure { runCatching { link.remote?.destroy() } }
        }
        PhoneHinge.dropMeasured()
    }
    private fun lost(why:String) {
        detach()
        state=why
        report?.invoke("SHIZUKU_FALLBACK")
        if (args!=null && granted() && retries<3) {
            retries++
            main.postDelayed(retry,1500L*retries)
        }
    }
    fun stop() {
        if (args==null) return
        Shizuku.removeBinderReceivedListener(alive)
        Shizuku.removeBinderDeadListener(dead)
        detach()
        args=null
        report=null
        state="효과 종료"
    }
    private class Link:ServiceConnection {
        var remote:IHalFeed?=null
        val samples=HalWindow(SystemClock.elapsedRealtimeNanos())
        val callback=object:IHalListener.Stub(){
            override fun onSample(timestampNs:Long,channel:Int,angle:Float) {
                val v=HalAngle(timestampNs,channel,angle)
                main.post {
                    if (connection!==this@Link || !samples.accept(v,SystemClock.elapsedRealtimeNanos())) return@post
                    if (received==0) report?.invoke("SHIZUKU_ANGLE")
                    state="실측 수신 확인"
                    last=v
                    received++
                    retries=0
                    PhoneHinge.measured(v)
                }
            }
            override fun onState(code:Int) {
                main.post {
                    if (connection!==this@Link) return@post
                    main.removeCallbacks(timeout)
                    if (code==1) {
                        state="연결됨 · 실측 대기"
                        report?.invoke("SHIZUKU_READY")
                    } else lost("로그 읽기 중단 · 기본 센서 사용")
                }
            }
        }
        override fun onServiceConnected(name:ComponentName,binder:IBinder) {
            if (connection!==this || remote!=null) return
            runCatching {
                val feed=IHalFeed.Stub.asInterface(binder)
                remote=feed
                feed.start(callback)
            }.onFailure { lost("리더 시작 실패 · 기본 센서 사용") }
        }
        override fun onServiceDisconnected(name:ComponentName) {
            if (connection===this) lost("리더 종료 · 기본 센서 사용")
        }
    }
}
