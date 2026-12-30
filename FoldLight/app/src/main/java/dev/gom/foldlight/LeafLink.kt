package dev.gom.foldlight

/** Main thread only. No image, app identity or window survives in this object. */
internal data class LightSample(val angle:Float, val shade:Float, val blur:Float, val cover:Boolean)
internal class LeafLink {
    var last:LightSample?=null
        private set
    private var inside=false
    private var atRest=false
    private var until=-1L
    fun reset() {
        last=null
        inside=false
        atRest=false
        until=-1L
    }
    fun active(inner:Boolean) {
        if (atRest) reset()
        if (inner) inside=true
        atRest=false
        until=-1L
    }
    fun frame(f:Frame) {
        last=LightSample(f.angle,f.shade,f.strength,f.mode==0)
    }
    fun closed(time:Long) {
        if (atRest) return
        atRest=true
        until=time+1200
    }
    fun takeCoverTail(time:Long,cover:Boolean):LightSample? {
        if (!atRest) return null
        if (time>until) { reset(); return null }
        if (!cover) return null
        val f=last
        val tail=when {
            !inside -> null
            f==null -> LightSample(0f,.46f,.22f,true)
            f.cover && f.shade<.025f && f.blur<.025f -> null
            else -> f
        }
        reset()
        return tail
    }
    companion object {
        const val RELEASE_MS=260L
        fun lightRemaining(ms:Long):Float = remaining(ms*RELEASE_MS/160L)
        fun remaining(ms:Long):Float {
            val u=(ms.toFloat()/RELEASE_MS).coerceIn(0f,1f)
            return 1f-u*u*(3f-2f*u)
        }
    }
}
