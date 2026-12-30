package dev.gom.foldlight

/** The native path is always usable first. One failed surface is enough
 * to bypass SurfaceView for the remainder of this service session. */
internal class EdgeRoute {
    var canvasOnly=false
        private set
    fun failed() { canvasOnly=true }
    fun useCanvas(presented:Boolean)=canvasOnly || !presented
}

internal object EdgeMask {
    private fun smooth(x:Float):Float {
        val a=x.coerceIn(0f,1f)
        return a*a*(3-2*a)
    }
    // Match defocus() and leafLight() in fold.frag. Distance is zero at
    // the hinge and one at the free rim, independent of the source UV.
    fun amount(distance:Float,blur:Float):Float {
        val front=.96f-.915f*blur
        val area=smooth((distance-front+.19f)/.38f)*smooth((distance-.012f)/.103f)
        return blur*area*(.64f+.36f*distance)
    }
    // Shade drives the exposure. The local gate keeps untouched pixels clear.
    fun dim(localBlur:Float,shade:Float)=.92f*shade*smooth(localBlur/.85f)
    fun fill(samples:FloatArray,blur:Float) {
        for (i in samples.indices)
            samples[i]=amount(i.toFloat()/samples.lastIndex,blur)
    }
    fun mix(sigma:Float,lo:Float,hi:Float)=smooth((sigma-lo)/(hi-lo))
}
