package dev.gom.foldlight

import kotlin.math.abs
import kotlin.math.roundToInt

// Keep the existing endpoint release thresholds, but never warp a live
// intermediate angle before mapping it to blur strength.
internal fun screenHinge(deg:Float)=if (intermediate(deg)) deg else renderAngle(deg)

/** Raw hinge samples. An on-change sensor can stay silent for an entire hold. */
internal class ScreenMotion {
    // The rendered position belongs to the gesture. Only the visible frame
    // callback integrates this motion. Waiting for ImageReader, EGL or the
    // first vsync can change the target but never skips the starting pose.
    val motion=Motion(180f,bounded=true)
    private var previous: Float? = null
    private var blockedUntil = 0L
    private var active = false
    val holdingClosed get()=active && previous==0f

    fun sample(deg: Float, now: Long, baseline: Boolean = false, innerReady:Boolean=false): Boolean {
        if (deg !in 0f..180f) return false
        val old=previous
        // A coarse 0° can arrive before the inside display actually goes dark.
        // It can extend an existing gesture, never create a new overlay.
        val keep=deg==0f && innerReady && active && !baseline
        val middle=intermediate(deg) || keep
        // Ignore old startup values. A delayed endpoint must still release a held frame.
        if (baseline && (!active || middle)) {
            if (!active) {
                previous=deg
                motion.aim(screenHinge(deg),true)
            }
            return false
        }
        if (old!=null && abs(deg-old)<.75f &&
            ((deg==old && !(holdingClosed && !keep)) ||
             (intermediate(deg) && intermediate(old) && deg!=1f))) return false
        previous=deg
        // A dismissal belongs to the gesture that was tapped. Once a real
        // endpoint has arrived, do not suppress the next fold for 900 ms.
        if (!middle && !baseline) blockedUntil=0L
        val accepted=now>=blockedUntil
        if (accepted && middle) {
            // A stale middle baseline after a display change is not a
            // previously presented animation frame. Enter from a clear pose.
            if (!active && (old==null || intermediate(old))) {
                val opening=if (old==null || old==deg) deg<90f else deg>old
                motion.aim(if (opening) 0f else 180f,true)
            }
            motion.track(screenHinge(deg))
        } else motion.aim(screenHinge(deg),true)
        active=accepted && middle
        return accepted
    }
    fun wantsFrame(now: Long): Boolean = active && now>=blockedUntil
    // Retain physical degrees, never the warped shader input or a captured bitmap.
    fun heldAngle(now: Long): Float? = previous?.takeIf { wantsFrame(now) }
    fun reset() {
        previous=null
        active=false
        blockedUntil=0L
    }
    fun dismiss(now: Long) {
        blockedUntil=now+900L
        active=false
    }
}

internal data class ShotSize(val width: Int, val height: Int)
internal fun shotSize(w: Int,h: Int): ShotSize {
    require(w>0 && h>0)
    val scale=minOf(1.0,1440.0/maxOf(w,h))
    return ShotSize((w*scale).roundToInt().coerceAtLeast(1),(h*scale).roundToInt().coerceAtLeast(1))
}

internal object FoldLightCurve {
    // The hinge is stationary in display space. Rotation only changes its axis.
    fun hingeCenter(span:Int)=span*.5f
    fun horizontal(rotation:Int)=rotation==1 || rotation==3
    fun strength(deg: Float): Float {
        val wave=kotlin.math.sin(Math.PI*deg.coerceIn(0f,180f)/180).toFloat()
        return wave*wave
    }
    private fun smooth(x:Float):Float {
        val v=x.coerceIn(0f,1f)
        return v*v*(3f-2f*v)
    }
    fun entry(seconds:Float)=smooth(seconds/.24f)
    const val LEAF=3
    const val EFFECT_KEY="panelEffect59"
    const val COVER_REST=3f
    // Reference recording, 27–31 s and 39–41 s. Angles are tuned, not
    // measured. Each progress comes directly from the same physical angle.
    // At the edge-on pose both faces have the same value and zero slope.
    fun leafStrength(hinge:Float,cover:Boolean):Float {
        if (!hinge.isFinite()) return 0f
        return if (cover && hinge<90f) smooth((hinge-COVER_REST)/33f)
               else smooth((FLAT_AT-hinge)/56f)
    }
    fun closure(hinge:Float,cover:Boolean):Float {
        if (!hinge.isFinite()) return 0f
        return if (cover && hinge<90f) smooth((hinge-18f)/45f)
               else smooth((140f-hinge)/50f)
    }
    const val CENTER=0
    const val FLAT=1
    const val RIGHT=2
    // Signed viewing correction, not a second physical fold of the image.
    // At acute angles reduce correction to avoid a singular view at 0°.
    fun imageTilt(hinge:Float,view:Int=CENTER):Float {
        if (hinge !in 0f..180f || hinge==0f || hinge==180f || view==FLAT) return 0f
        val bend=(180f-hinge)*(if (view==RIGHT) 1f else .5f)
        val remaining=((90f-bend)/30f).coerceIn(0f,1f)
        val beta=if (view==RIGHT && bend>60f) 75f-15f*remaining*remaining else bend
        return -beta*smooth(hinge/60f)
    }
    // Minimum frost is deliberately small. Smoothstep has zero slope at
    // both ends and the midpoint. A retained zero gets only a trace of blur.
    const val MIN_FROST=.025f
    const val MAX_FROST=.36f
    fun panelStrength(hinge:Float,holdClosed:Boolean=false):Float {
        if (hinge !in 0f..180f || (hinge==0f && !holdClosed)) return 0f
        val x=minOf(hinge,180f-hinge)/90f
        val blend=x*x*(3f-2f*x)
        val floor=if (hinge<90f) MIN_FROST else 0f
        return if (hinge==90f) MAX_FROST else floor+(MAX_FROST-floor)*blend
    }
    fun percent(strength:Float)=(100f*strength.coerceIn(0f,1f)).roundToInt()
    fun fade(ms: Long): Float {
        val t=(ms/200f).coerceIn(0f,1f)
        return 1f-t*t*(3f-2f*t)
    }
    // Render angles are already calibrated. Only the two endpoints fade out.
    fun liveOpacity(target: Float, age: Long) =
        if (target==0f || target==180f) fade(age-100L) else 1f
    fun pulse(ms: Long)=strength(ms.coerceIn(0L,510L)*180f/510f)
}

/** A single-shot capture keeps its original buffer across same-panel size callbacks.
 * The identity of the physical window comes from the display, never the encoder. */
internal data class Panel(val cover:Boolean, val landscape:Boolean, val rotation:Int)
internal fun panelOf(w:Int,h:Int,rotation:Int)=Panel(isCover(w,h),w>h,rotation)
internal enum class PanelChange { KEEP, CONFIRM, ROTATE, SWITCH }
internal class CaptureLayout(initial: Panel) {
    private var current=initial
    private var candidate: Panel?=null
    private var since=0L
    fun observe(next:Panel,now:Long):PanelChange {
        if (next==current) {
            candidate=null
            return PanelChange.KEEP
        }
        if (next!=candidate) {
            candidate=next
            since=now
        }
        if (now-since<80L) return PanelChange.CONFIRM
        val action=if (current.cover!=next.cover) PanelChange.SWITCH else PanelChange.ROTATE
        current=next
        candidate=null
        return action
    }
}
internal fun canCloseCapture(testing:Boolean,held:Boolean,quietFor:Long) =
    testing || !held || quietFor>=450L

internal class FrameThrottle {
    private var next=0L
    fun delay(now:Long)=maxOf(0L,next-now)
    fun start(now:Long) { next=now+360L }
    fun rejected(now:Long) { next=maxOf(next,now+500L) }
}
internal fun sameAspect(w:Int,h:Int,otherW:Int,otherH:Int):Boolean =
    minOf(w,h,otherW,otherH)>0 && abs(w.toDouble()*otherH/(h.toDouble()*otherW)-1)<.035
