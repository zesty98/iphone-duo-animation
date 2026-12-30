package dev.gom.foldlight

import kotlin.math.abs
import kotlin.math.exp

/** Small steps follow the sensor. Large steps ease between coarse Samsung reports. */
internal class Motion(initial: Float,private val bounded:Boolean=false) {
    var value = initial
        private set
    var target = initial
        private set
    private var following = false
    private var speed = 0f
    private var start = initial
    private var elapsed = 0f
    private var duration = 0f
    fun aim(degrees: Float, immediate: Boolean = false) {
        if (!degrees.isFinite()) return
        val next = degrees.coerceIn(0f, 180f)
        following = false
        speed = 0f
        if (immediate) {
            value = next
            target = next
            duration = 0f
            return
        }
        if (next == target) return
        start = value
        elapsed = 0f
        duration = if (abs(target - next) >= 32f && abs(start-next)>20f)
            (.19f + abs(start - next) * .0024f).coerceAtMost(.58f) else 0f
        target = next
    }
    /** Retarget from the displayed position, including on reversals. Never extrapolate. */
    fun track(measured: Float) {
        if (!measured.isFinite()) return
        val next = measured.coerceIn(0f,180f)
        if (following && next == target) return
        if (!following || speed*(next-value)<=0f) speed=0f
        following=true
        duration=0f
        target=next
    }

    // Rate-limit sensor steps in displayed degrees, not by event count.
    // Bound elapsed time too: a late frame must never replay an entire gap.
    private fun followDisplay(seconds:Float):Boolean {
        var remaining=seconds.coerceIn(0f,1f/48f)
        while (remaining>0f) {
            val h=minOf(1f/240f,remaining)
            remaining-=h
            val delta=target-value
            if (abs(delta)<.045f) {
                value=target
                speed=0f
                return false
            }
            val limit=minOf(260f,abs(delta)*24f)
            val velocity=minOf(limit,abs(speed)+2400f*h)
            speed=if (delta>0) velocity else -velocity
            value+=speed*h
        }
        return value!=target
    }

    fun step(seconds: Float): Boolean {
        if (following && bounded) return followDisplay(seconds)
        val dt = seconds.coerceIn(0f, .05f)
        if (following) {
            // Exact critically damped response. Keep velocity between sensor
            // reports. Reset it on reversal and never extrapolate past a stop.
            val delta=value-target
            val omega=31f
            val b=speed+omega*delta
            val decay=exp(-omega*dt)
            val diff=(delta+b*dt)*decay
            speed=(speed-omega*b*dt)*decay
            if (diff*delta<=0f || abs(diff)<.06f) {
                value=target
                speed=0f
            } else value=target+diff
            return value!=target
        }
        if (duration > 0f) {
            elapsed += dt
            val u = (elapsed/duration).coerceAtMost(1f)
            // Gentle arrival without the long tail of a low-pass filter.
            value = start + (target-start)*u*(.36f+u*(2.28f-1.64f*u))
        } else value += (target-value)*(1f-exp(-dt/.014f))
        if (abs(target - value)<.08f) { value=target; duration=0f }
        return value!=target
    }
}

internal fun isCover(width: Int, height: Int): Boolean =
    minOf(width, height).toFloat() / maxOf(width, height).coerceAtLeast(1) < .65f

/** Render-time (seconds) to approximate visual angle, not device sensor samples. */
internal class Opening(rows: List<String>) {
    private val poses = rows.filter { it.isNotBlank() }.map { line ->
        val (s,a)=line.split(',')
        s.toFloat() to a.toFloat()
    }
    fun sample(seconds: Float): Float {
        for (i in 1 until poses.size) {
            val (t1,a1)=poses[i]
            if (seconds<=t1) {
                val (t0,a0)=poses[i-1]
                return a0+(a1-a0)*((seconds-t0)/(t1-t0)).coerceIn(0f,1f)
            }
        }
        return poses.last().second
    }
}

/** Never overwrite a live intermediate angle with a made-up endpoint on resize. */
internal fun handoff(motion: Motion, cover: Boolean, recent: Float?) {
    val start = if (cover) 78f else 91f
    val finish = if (cover) 0f else 180f
    val angle=recent?.takeIf { it in 1f..179f }
    if (angle==null) {
        motion.aim(start,true)
        motion.aim(finish)
    } else {
        motion.aim(angle,true)
    }
}

// Some Fold7 gestures stop reporting at 172 degrees. Keep the raw reading in
// the status UI. Hysteresis is only for physical inputs, never manual preview.
internal const val FLAT_AT=170f
internal const val REARM_BELOW=165f
internal fun intermediate(deg:Float)=deg>0f && deg<FLAT_AT
internal class OpenLatch {
    var open=false
        private set
    fun resolve(raw:Float):Float {
        if (raw !in 0f..180f) return raw
        if (raw>=FLAT_AT) open=true
        else if (raw<REARM_BELOW) open=false
        return if (open) 180f else raw
    }
    fun reset() { open=false }
}

internal fun renderAngle(raw: Float): Float {
    if (raw>=FLAT_AT) return 180f
    if (raw<=0f) return 0f
    if (raw<=160f) return raw
    val t=(raw-160f)/(FLAT_AT-160f)
    return raw+(180f-FLAT_AT)*t*t*(3f-2f*t)
}
