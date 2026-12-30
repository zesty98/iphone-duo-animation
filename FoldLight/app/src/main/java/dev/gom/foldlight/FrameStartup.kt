package dev.gom.foldlight

/** A swap receipt is diagnostic only. An unavailable consumer never prevents
 * the frame clock from advancing and is retried independently of sensor rate. */
internal class FrameStartup(private val entryRate:Float=1f) {
    companion object { const val TIMEOUT_MS=320L }
    private var token:Any?=null
    private var elapsed=0f
    var presented=false
        private set
    val entry get()=FoldLightCurve.entry(elapsed)
    fun bind():Any {
        presented=false
        return Any().also { token=it }
    }
    fun current(id:Any)=token===id
    fun detach() {
        token=null
        presented=false
    }
    fun swap(id:Any):Boolean {
        if (!current(id) || presented) return false
        presented=true
        return true
    }
    fun tick(motion:Motion,dt:Float,canvas:Boolean=false):Boolean {
        if (token==null && !canvas) return false
        val moving=motion.step(dt)
        elapsed=(elapsed+dt.coerceIn(0f,1f/48f)*entryRate).coerceAtMost(.24f)
        return moving || entry<1f || (!canvas && !presented)
    }
}

/** Retry once per gesture, not once per angle update. */
internal class WindowRetry {
    private var used=false
    fun reset() { used=false }
    fun take():Boolean {
        if (used) return false
        used=true
        return true
    }
}
