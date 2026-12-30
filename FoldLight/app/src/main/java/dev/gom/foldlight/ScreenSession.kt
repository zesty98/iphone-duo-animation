package dev.gom.foldlight

/** Pure policy. A display interruption and the end of a projection are separate. */
internal enum class DisplayAccess { READY, PERMISSION, KEYGUARD, NON_INTERACTIVE, PANEL_OFF }
internal fun displayAccess(permission:Boolean, locked:Boolean, interactive:Boolean, displayOn:Boolean) = when {
    !permission -> DisplayAccess.PERMISSION
    locked -> DisplayAccess.KEYGUARD
    !interactive -> DisplayAccess.NON_INTERACTIVE
    !displayOn -> DisplayAccess.PANEL_OFF
    else -> DisplayAccess.READY
}
internal class DisplayPause {
    var paused=false
        private set
    private var since=0L
    private var pending:Float?=null
    var locked=false
        private set
    fun begin(time:Long, held:Float?=null) {
        if (!paused) {
            since=time
            paused=true
            locked=false
            pending=held?.takeIf(::intermediate)
        }
    }
    fun lock() {
        locked=true
        forgetAngle()
    }
    fun remember(angle:Float,time:Long) {
        if (paused && !locked && time>=since && angle in 0f..180f) pending=angle
    }
    fun forgetAngle() { pending=null }
    fun resume(time:Long): Float? {
        // A stopped hinge need not send another sample after the panel turns on.
        val result=if (paused && !locked && time-since in 0L..2000L) pending else null
        paused=false
        pending=null
        return result
    }
}

internal enum class ContinueEffect { NONE, TEST, ANGLE, PULSE }
internal fun afterSwitch(elapsed:Long, testing:Boolean, evidence:Boolean, fresh:Float?):ContinueEffect = when {
    elapsed !in 0L..2000L -> ContinueEffect.NONE
    testing -> ContinueEffect.TEST
    fresh!=null -> if (intermediate(fresh)) ContinueEffect.ANGLE else ContinueEffect.NONE
    evidence -> ContinueEffect.PULSE
    else -> ContinueEffect.NONE
}
