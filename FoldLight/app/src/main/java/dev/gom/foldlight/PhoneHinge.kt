package dev.gom.foldlight

import android.content.Context
import android.hardware.*
import android.os.SystemClock
import android.os.Handler
import android.os.Looper
import kotlin.math.roundToInt

/** One stream for the activity, wallpaper and user-started overlay. */
internal object PhoneHinge: SensorEventListener {
    private var manager:SensorManager?=null
    private val observers=linkedSetOf<(Pose,Boolean)->Unit>()
    private var singleSide=true
    private var estimator=HingeEstimate()
    private var last:Pose?=null
    private var gyro:Sensor?=null
    private var useGyro=true
    private var attached=false
    private val main=Handler(Looper.getMainLooper())
    private val priority=AnglePriority()
    val available get()=attached || priority.measured!=null
    val usingHal get()=last?.hal==true
    val halDegrees get()=priority.measured?.degrees
    private val finish=Runnable {
        val endpoint=priority.pending ?: return@Runnable
        priority.clear()
        if(observers.isNotEmpty()) publish(Pose(endpoint))
    }
    fun measured(v:HalAngle) {
        if(observers.isEmpty()) return
        main.removeCallbacks(finish)
        priority.direct(v)
        publish(Pose(v.degrees,hal=true),false)
    }
    fun dropMeasured() {
        main.removeCallbacks(finish)
        val previous=priority.measured
        val endpoint=priority.pending
        priority.clear()
        if (previous!=null) {
            val local=endpoint ?: estimator.raw
            if (local!=null && !intermediate(local)) publish(Pose(local))
            else if(last?.hal==true) last=null
        }
    }
    private fun publish(p:Pose,first:Boolean=last==null) {
        last=p
        observers.toList().forEach { it(p,first) }
    }
    fun watch(context:Context,observer:(Pose,Boolean)->Unit) {
        if (!observers.add(observer)) return
        if (observers.size==1) {
            val sm=context.applicationContext.getSystemService(SensorManager::class.java)
            manager=sm
            val hinge=sm.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE)
            attached=hinge!=null && runCatching {
                sm.registerListener(this,hinge,SensorManager.SENSOR_DELAY_GAME)
            }.getOrDefault(false)
            useGyro=context.getSharedPreferences("screen",Context.MODE_PRIVATE).getBoolean("gyro",true)
            singleSide=context.getSharedPreferences("screen",Context.MODE_PRIVATE).getBoolean("fixedRight",true)
            gyro=sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
            estimator=HingeEstimate(singleSide && useGyro && gyro!=null)
            if (attached && useGyro) startGyro()
        }
        last?.let { observer(it,true) }
    }
    private var registered=false
    private var lastCallback=0L
    private var lastAttempt=0L
    private fun startGyro() {
        lastAttempt=SystemClock.elapsedRealtime()
        lastCallback=0L
        registered=gyro?.let { runCatching {
            manager?.registerListener(this,it,SensorManager.SENSOR_DELAY_GAME)==true
        }.getOrDefault(false) }==true
    }
    // A quiet hinge is normal. The gyroscope, by contrast, sends samples
    // even at rest. Retry only a missing stream, never a stationary pose.
    fun checkGyro():String? {
        val sensor=gyro ?: return null
        val now=SystemClock.elapsedRealtime()
        if (!attached || !useGyro || now-lastAttempt<3000L ||
            (lastCallback!=0L && now-lastCallback<1200L)) return null
        manager?.unregisterListener(this,sensor)
        startGyro()
        return if (registered) "GYRO_RETRY" else "GYRO_UNAVAILABLE"
    }
    fun status():String {
        val state=when {
            !useGyro -> "설정 꺼짐"
            gyro==null -> "센서 없음"
            !registered -> "등록 실패"
            lastCallback==0L -> "입력 대기"
            SystemClock.elapsedRealtime()-lastCallback>=1200L -> "입력 지연"
            else -> "수신 중"
        }
        val input=estimator.raw?.let { it.roundToInt().toString()+"°" } ?: "대기"
        val grip=if (!useGyro) "힌지 단독" else if (singleSide) "오른쪽 고정" else "양쪽 이동"
        return "힌지 원본 · $input   /   자이로 · $state ($grip)"
    }
    fun configure(enabled:Boolean,fixedRight:Boolean) {
        if (enabled==useGyro && fixedRight==singleSide) return
        singleSide=fixedRight
        useGyro=enabled
        gyro?.let { manager?.unregisterListener(this,it) }
        registered=false
        estimator=HingeEstimate(singleSide && useGyro && gyro!=null)
        last=null
        // Re-register to get a baseline, not a fabricated movement.
        manager?.let { sm ->
            sm.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE)?.let {
                sm.unregisterListener(this,it)
                attached=runCatching { sm.registerListener(this,it,SensorManager.SENSOR_DELAY_GAME) }.getOrDefault(false)
            }
        }
        if (enabled && attached) startGyro()
    }
    fun unwatch(observer:(Pose,Boolean)->Unit) {
        observers.remove(observer)
        if (observers.isEmpty()) {
            manager?.unregisterListener(this)
            manager=null
            registered=false
            gyro=null
            last=null
            attached=false
            estimator=HingeEstimate()
        }
    }
    override fun onAccuracyChanged(sensor:Sensor?,accuracy:Int)=Unit
    override fun onSensorChanged(event:SensorEvent) {
        if (observers.isEmpty()) return
        val v=event.values
        val p=when(event.sensor.type) {
            Sensor.TYPE_HINGE_ANGLE -> estimator.hinge(v[0],event.timestamp)
            Sensor.TYPE_GYROSCOPE -> if (useGyro && v.size>=3) {
                lastCallback=SystemClock.elapsedRealtime()
                estimator.gyro(event.timestamp,v[0],v[1],v[2])
            } else null
            else -> null
        } ?: return
        if(priority.allowLocal(p,SystemClock.elapsedRealtimeNanos())) {
            main.removeCallbacks(finish)
            publish(p)
        } else if (priority.pending!=null && !main.hasCallbacks(finish)) main.postDelayed(finish,350)
    }
}
