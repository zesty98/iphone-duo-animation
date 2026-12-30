package dev.gom.foldlight

import android.content.Context
import android.graphics.*
import android.view.View
import kotlin.math.roundToInt

/** One immutable set shared by Canvas and GLES for the current gesture. */
internal class EdgeImage(val original:Bitmap) {
    val levels=ArrayList<Bitmap>(SoftBlur.widths.size)
    private fun half(b:Bitmap):Bitmap {
        val w=(b.width+1)/2
        val h=(b.height+1)/2
        return Bitmap.createScaledBitmap(b,w,h,true)
    }
    init {
        val fine=half(original)
        levels.add(fine)
        val quarter=half(fine)
        val scratch=IntArray(quarter.width*quarter.height)
        val pixels=IntArray(scratch.size)
        var w=quarter.width
        var h=quarter.height
        for (i in 1 until SoftBlur.widths.size) {
            if (i<=2) {
                val source=if (i==1) quarter else half(levels.last())
                w=source.width
                h=source.height
                source.getPixels(pixels,0,w,0,0,w,h)
                if (source!==original && source!==levels.last()) source.recycle()
            }
            SoftBlur.filter(pixels,scratch,w,h,i)
            levels.add(Bitmap.createBitmap(pixels,w,h,Bitmap.Config.ARGB_8888))
        }
    }
}

/** Sibling above the SurfaceView, also usable as the only window content.
 * No second screenshot, cross-window blur permission or EGL swap required. */
internal class EdgeCanvas(context:Context, private val image:EdgeImage,
    private val firstDraw:()->Unit):View(context) {
    private val paint=Paint(Paint.FILTER_BITMAP_FLAG)
    private val dest=Rect()
    private val masks=IntArray(97)
    private val local=FloatArray(masks.size)
    private val tiles=image.levels.map { BitmapShader(it,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP).apply {
        if (android.os.Build.VERSION.SDK_INT>=33) setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
    } }
    private var frame:Frame?=null
    var drew=false
        private set
    fun submit(next:Frame) {
        frame=next
        visibility=VISIBLE
        invalidate()
    }
    override fun onSizeChanged(w:Int,h:Int,ow:Int,oh:Int) {
        dest.set(0,0,w,h)
        tiles.forEachIndexed { i,t ->
            val b=image.levels[i]
            t.setLocalMatrix(Matrix().apply { setScale(w.toFloat()/b.width,h.toFloat()/b.height) })
        }
    }
    override fun onDraw(canvas:Canvas) {
        val f=frame ?: return
        if (width<=0 || height<=0 || (f.mode==0)!=isCover(width,height)) return
        paint.shader=null
        canvas.drawBitmap(image.original,null,dest,paint)
        val cover=f.mode==0
        val dx=when(f.rotation) {0->width.toFloat(); 2->-width.toFloat(); else->0f}
        val dy=when(f.rotation) {1->-height.toFloat(); 3->height.toFloat(); else->0f}
        val from=if(cover) -.5f else 0f
        val x=width*.5f+from*dx
        val y=height*.5f+from*dy
        val to=if (cover) .5f else -.5f
        val endX=width*.5f+to*dx
        val endY=height*.5f+to*dy
        val srcSpan=if (dx==0f) image.original.height else image.original.width
        val sigma=srcSpan*(if(cover) .046f else .023f)
        fun ramp()=LinearGradient(x,y,endX,endY,masks,null,Shader.TileMode.CLAMP)
        EdgeMask.fill(local,f.strength)
        var low=0f
        for (i in tiles.indices) {
            val high=SoftBlur.widths[i]
            if (f.strength*sigma<=low) break
            for (j in masks.indices) {
                val a=EdgeMask.mix(sigma*local[j],low,high)
                masks[j]=(a*255f).roundToInt() shl 24
            }
            paint.shader=ComposeShader(tiles[i],ramp(),PorterDuff.Mode.DST_IN)
            canvas.drawRect(dest,paint)
            low=high
        }
        for(j in masks.indices) {
            masks[j]=(EdgeMask.dim(local[j],f.shade)*255f).roundToInt() shl 24
        }
        paint.shader=ramp()
        canvas.drawRect(dest,paint)
        paint.shader=null
        f.meter?.canvas(f.angle,f.strength)
        if (!drew) { drew=true; firstDraw() }
    }
}
