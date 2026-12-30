package dev.gom.foldlight

import kotlin.math.abs
import kotlin.math.sign

internal data class Pose(val degrees:Float,val estimated:Boolean=false,val hal:Boolean=false)

/** Only integrate inside a confirmed coarse partial posture. A single gyro
 * observes one half of the phone, so all interpolated poses remain estimates. */
internal class HingeEstimate(private val singleSide:Boolean=false) {
    // For a fixed right leaf only the left leaf contributes to the relative angle.
    private val gain=if (singleSide) 1f else 2f
    var raw:Float?=null
        private set
    private var fine=false
    private var lastGyro=0L
    private var movingAt=0L
    private var recentY=0f
    private var scale=0f
    private var checkingSign=false
    private var initialTravel=0f
    private var initialSamples=0
    private var direction=0f
    private var angle=90f
    private var sent=90f
    private var lastHinge=0L
    private var candidate=0f
    private var samples=0

    private fun clearCandidate() { candidate=0f; samples=0 }
    fun hinge(value:Float, ns:Long):Pose? {
        if (value !in 0f..180f || ns<lastHinge) return null
        val old=raw
        if (old==90f && value==90f) return null
        lastHinge=ns
        raw=value
        scale=0f
        checkingSign=false
        clearCandidate()
        if (value==0f || value>=FLAT_AT) {
            fine=false
            movingAt=0L
            return Pose(value)
        }
        if (value!=90f) fine=true
        if (fine) return Pose(value)
        direction=when {
            old==null -> 0f
            old<90f -> 1f
            else -> -1f
        }
        // Fast path when a signed rotation was already observable at entry.
        if (direction!=0f && movingAt!=0L && ns-movingAt in -50_000_000L..160_000_000L && abs(recentY)>.09f) {
            scale=sign(recentY)*direction*gain
            checkingSign=true
            initialTravel=0f
            initialSamples=0
            angle=if (direction>0f) 47f else 150f
            sent=angle
            return Pose(angle,true)
        }
        // Stay armed until motion arrives, without snapping back to an anchor.
        // A delayed first gyro packet must not consume 60 degrees of travel
        // before a one-sided close even begins. Only a real hinge event arms it.
        angle=when {
            singleSide && direction<0f -> 150f
            singleSide && direction>0f -> 47f
            else -> 90f
        }
        sent=angle
        return Pose(angle,angle!=value)
    }
    fun gyro(ns:Long,x:Float,y:Float,z:Float):Pose? {
        if (ns<=lastGyro || !x.isFinite() || !y.isFinite() || !z.isFinite()) return null
        val dt=ns-lastGyro
        lastGyro=ns
        // Require a dominant hinge axis to arm, then tolerate some wrist tilt.
        val tracking=raw==90f && !fine && scale!=0f
        val axisRatio=if (tracking) .45f else .85f
        if (abs(y)<.012f || abs(y)>8f || abs(y)<maxOf(abs(x),abs(z))*axisRatio) {
            clearCandidate()
            return null
        }
        movingAt=ns
        recentY=y
        if (fine || raw!=90f || ns<=lastHinge) return null
        if (dt !in 1..125_000_000L) { clearCandidate(); return null }
        var travel=y*minOf(dt,ns-lastHinge)*5.729578e-8f
        if (scale==0f) {
            if (travel*candidate<0f) clearCandidate()
            candidate+=travel
            samples++
            if (samples<2 || abs(candidate)<.45f) return null
            // With no previous endpoint the initial polarity is ambiguous.
            scale=if (direction==0f) gain else sign(candidate)*direction*gain
            travel=candidate
            clearCandidate()
        }
        // A short wrist movement just before the posture change can
        // invert the initial sign. Confirm only at entry. Once confirmed,
        // all later reversals are genuine input, even during a long hold.
        if (checkingSign) {
            initialTravel+=travel
            initialSamples++
            if (ns-lastHinge>160_000_000L || initialTravel*sign(scale)*direction>=1.5f) {
                checkingSign=false
            } else if (initialSamples>=3 && initialTravel*sign(scale)*direction<=-2.5f) {
                scale=-scale
                checkingSign=false
            }
        }
        val delta=(scale*travel).coerceIn(-12f,12f)
        // Slow down only on the way into a limit. Reversals respond immediately.
        // Gyro drift cannot decide that the inner panel has switched off.
        val damping=if (delta>0f) ((164f-angle)/10f).coerceIn(.15f,1f) else 1f
        angle=(angle+delta*damping).coerceIn(1f,164f)
        if (angle==sent || (angle!=1f && abs(angle-sent)<.8f)) return null
        sent=angle
        return Pose(angle,true)
    }
}
