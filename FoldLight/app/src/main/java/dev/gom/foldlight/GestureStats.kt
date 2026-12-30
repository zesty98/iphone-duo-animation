package dev.gom.foldlight

import kotlin.math.roundToInt

/** A bounded summary survives release so the dialog is useful after unfolding. */
internal class GestureStats {
    private var active=false
    private var samples=0
    private var estimates=0
    private var direct=0
    private var lo=180
    private var hi=0
    fun reset() {
        active=false
        samples=0
        estimates=0
        direct=0
        lo=180
        hi=0
    }
    fun record(p:Pose):String? {
        if (!intermediate(p.degrees)) {
            active=false
            return null
        }
        if (!active) reset()
        active=true
        val a=p.degrees.roundToInt()
        lo=minOf(lo,a)
        hi=maxOf(hi,a)
        samples++
        if (p.estimated) estimates++
        if (p.hal) direct++
        return when {
            p.hal && direct==1 -> "SHIZUKU_SAMPLE"
            samples==1 -> if (p.estimated) "GYRO_ESTIMATE" else "HINGE_SENSOR"
            p.estimated && estimates==1 -> "GYRO_RESUME"
            else -> null
        }
    }
    fun summary():String {
        if (samples==0) return "중간 각도 기록이 없습니다."
        val range=if (lo==hi) "$lo°" else "$lo° ~ $hi°"
        val label=if (active) "현재" else "직전"
        return "$label 동작 · 중간 각도 $range\n힌지 직접 표시 "+(samples-estimates-direct)+"회 · 자이로 추정 "+estimates+"회 · Shizuku "+direct+"회"
    }
}

/** Each gesture owns its meter, including when an old EGL swap completes late. */
internal class FrameRange {
    private var lo=180
    private var hi=0
    private var count=0
    private var below=0
    private var peakBlur=0f
    private var nativeCount=0
    private var nativePeak=0f
    @Synchronized fun canvas(angle:Float,strength:Float) {
        if (!intermediate(angle)) return
        nativeCount++
        nativePeak=maxOf(nativePeak,strength)
    }
    @Synchronized fun submit(a:Float,strength:Float=FoldLightCurve.panelStrength(a)) {
        if (a !in 0f..180f || a==0f || a==180f) return
        lo=minOf(lo,a.roundToInt())
        hi=maxOf(hi,a.roundToInt())
        count++
        if (a<90f) below++
        peakBlur=maxOf(peakBlur,strength)
    }
    @Synchronized fun summary()=(if (count==0) "GL 중간 프레임 없음" else
        "GL 힌지 $lo° ~ $hi° · 90° 미만 $below/$count\n최대 블러 ${FoldLightCurve.percent(peakBlur)}%")+
        (if (nativeCount>0) "\nCanvas $nativeCount"+"프레임 · 최대 블러 ${FoldLightCurve.percent(nativePeak)}%" else "")
}

internal class GestureHistory {
    private class Entry(val heading:String) {
        val tracker=GestureStats()
        val meter=FrameRange()
        fun summary()=heading+" · "+tracker.summary().substringAfter("동작 · ")+"\n"+meter.summary()
    }
    private var endpoint:Float?=null
    private var current:Entry?=null
    private var closing:Entry?=null
    private var opening:Entry?=null
    private var unknown:Entry?=null
    val meter:FrameRange? get()=current?.meter
    fun reset() { current=null; opening=null; closing=null; unknown=null; endpoint=null }
    fun record(p:Pose,first:Boolean=false):String? {
        if (!intermediate(p.degrees)) {
            endpoint=p.degrees
            current=null
            return null
        }
        if (first) return null
        if (current==null) {
            val origin=endpoint
            current=when {
                origin==null -> Entry("중간 시작").also { unknown=it }
                origin>=FLAT_AT -> Entry("접기 시작").also { closing=it }
                else -> Entry("펼치기 시작").also { opening=it }
            }
        }
        return current?.tracker?.record(p)
    }
    fun summary():String {
        val rows=listOfNotNull(closing,opening,unknown)
        if (rows.isEmpty()) return "중간 각도 기록이 없습니다."
        return rows.joinToString("\n\n") { it.summary() }
    }
}
