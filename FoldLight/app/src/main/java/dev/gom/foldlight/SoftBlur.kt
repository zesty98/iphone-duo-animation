package dev.gom.foldlight

/**
 * Generate capture levels once on the screenshot executor. Only downsample
 * by two, four and eight. Beyond that, widen the kernel on the same grid.
 * Repeated horizontal and vertical box passes approximate a Gaussian.
 */
internal object SoftBlur {
    // Approximate cumulative standard deviations measured in source pixels.
    val widths=floatArrayOf(1f,4.8f,11f,18f,33f,55f)
    private val boxes=arrayOf(intArrayOf(),intArrayOf(1,1),intArrayOf(1,1),
        intArrayOf(1,1,2),intArrayOf(3,3,3),intArrayOf(5,5,5))
    private val divide=Array(6) { r -> IntArray((2*r+1)*255+1) { (it+r)/(2*r+1) } }
    fun filter(pixels:IntArray,temp:IntArray,w:Int,h:Int,level:Int) {
        require(w>0 && h>0 && pixels.size>=w*h && temp.size>=w*h && pixels!==temp)
        for (r in boxes[level]) {
            pass(pixels,temp,w,h,1,w,r)
            pass(temp,pixels,h,w,w,1,r)
        }
    }
    // O(width * height) per pass. Opaque screen RGB, clamped borders.
    private fun pass(src:IntArray,out:IntArray,length:Int,lines:Int,stride:Int,
                     advance:Int,r:Int) {
        val mean=divide[r]
        var base=0
        repeat(lines) {
            var red=0
            var green=0
            var blue=0
            for (j in -r..r) {
                val p=src[base+j.coerceIn(0,length-1)*stride]
                red+=(p ushr 16) and 255
                green+=(p ushr 8) and 255
                blue+=p and 255
            }
            var index=base
            for (x in 0 until length) {
                out[index]=0xff000000.toInt() or (mean[red] shl 16) or (mean[green] shl 8) or mean[blue]
                val a=src[base+maxOf(0,x-r)*stride]
                val b=src[base+minOf(length-1,x+r+1)*stride]
                red+=((b ushr 16) and 255)-((a ushr 16) and 255)
                green+=((b ushr 8) and 255)-((a ushr 8) and 255)
                blue+=(b and 255)-(a and 255)
                index+=stride
            }
            base+=advance
        }
    }
}
