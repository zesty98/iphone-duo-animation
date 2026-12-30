package dev.gom.foldlight

import android.content.Context
import android.graphics.*
import android.hardware.input.InputManager
import android.os.Build
import android.os.SystemClock
import android.view.*
import android.view.WindowManager.LayoutParams as LP
import kotlin.math.roundToInt

/** Live transition during the screenshot interval and the last fraction of
 * closing. Contains only a light gradient, never any pixels from another panel. */
internal class EdgeVeil(context:Context, private val wm:WindowManager): View(context) {
    private val paint=Paint()
    private val params=LP(LP.MATCH_PARENT,LP.MATCH_PARENT,LP.TYPE_APPLICATION_OVERLAY,
        LP.FLAG_NOT_FOCUSABLE or LP.FLAG_NOT_TOUCHABLE or LP.FLAG_LAYOUT_IN_SCREEN or
        LP.FLAG_HARDWARE_ACCELERATED or LP.FLAG_BLUR_BEHIND,PixelFormat.TRANSLUCENT).apply {
        title="FoldLightEdge"
        setFitInsetsTypes(0)
        layoutInDisplayCutoutMode=LP.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        alpha=if (Build.VERSION.SDK_INT>=31) minOf(.72f,
            context.getSystemService(InputManager::class.java).maximumObscuringOpacityForTouch) else .72f
    }
    private var shown=false
    private var outer=false
    private var start=0L
    private var shade=0f
    private var radius=0f
    private val samples=FloatArray(97)
    private val colors=IntArray(samples.size)
    private var blur=0f
    private var lightFade=1f
    private var fade=1f
    var settling=false
        private set
    private var follow:((Float)->LightSample)?=null
    private var previous=0L
    private var maxRadius=0f
    private val tick=object:Runnable {
        override fun run() {
            if (!shown) return
            val now=SystemClock.uptimeMillis()
            if (!settling) {
                if (now-start>550L) { clear(); return }
                val f=follow?.invoke(((now-previous)/1000f).coerceIn(0f,.021f)) ?: return
                previous=now
                shade=f.shade
                blur=f.blur
                radius=maxRadius*f.blur
            }
            val v=if (settling) LeafLink.remaining(now-start) else 1f
            if (v<=0f) { clear(); return }
            try {
                fade=v
                lightFade=if (settling) LeafLink.lightRemaining(now-start) else 1f
                if (Build.VERSION.SDK_INT>=31 && params.blurBehindRadius!=(radius*v).roundToInt()) {
                    params.blurBehindRadius=(radius*v).roundToInt()
                    wm.updateViewLayout(this@EdgeVeil,params)
                }
                invalidate()
                postOnAnimation(this)
            } catch (_:Exception) { clear() }
        }
    }
    fun waitForCapture(gate:ScreenMotion,link:LeafLink,cover:Boolean):Boolean {
        val source=link.last
        val motion=gate.motion
        val clock=FrameStartup(2f)
        if (!show(source ?: LightSample(motion.value,0f,0f,cover),cover,false)) return false
        previous=SystemClock.uptimeMillis()
        follow={ dt ->
            clock.tick(motion,dt,true)
            val frame=Frame(width,height,motion.value,if (cover) 0 else 1,0,
                entry=clock.entry,viewModel=FoldLightCurve.LEAF,origin=source)
            link.frame(frame)
            checkNotNull(link.last)
        }
        postOnAnimation(tick)
        return true
    }
    fun show(sample:LightSample,cover:Boolean,release:Boolean):Boolean {
        clear()
        outer=cover
        blur=sample.blur
        lightFade=1f
        fade=1f
        settling=release
        shade=sample.shade.coerceIn(0f,1f)

        start=SystemClock.uptimeMillis()
        try {
            maxRadius=if (Build.VERSION.SDK_INT>=31 && wm.isCrossWindowBlurEnabled)
                resources.displayMetrics.density*(if(release) 7f else 13f) else 0f
            radius=maxRadius*sample.blur
            if (Build.VERSION.SDK_INT>=31) params.blurBehindRadius=radius.roundToInt()
            wm.addView(this,params)
            shown=true
            if (release) postOnAnimation(tick)
        } catch (_:Exception) { clear() }
        return shown
    }
    override fun onDraw(canvas:Canvas) {
        // A phone with system blur disabled must not get a dark flash.
        if ((radius*fade).roundToInt()<=0 || blur<=0f || width<=0 || height<=0) return
        val r=display?.rotation ?: 0
        val w=width.toFloat()
        val h=height.toFloat()
        val dx=when(r) { 0->w; 2->-w; else->0f }
        val dy=when(r) { 1->-h; 3->h; else->0f }
        val x=w/2f-dx*(if (outer) .5f else 0f)
        val y=h/2f-dy*(if (outer) .5f else 0f)
        val sign=if (outer) 1f else -.5f
        EdgeMask.fill(samples,blur*fade)
        val opacity=params.alpha.coerceAtLeast(.5f)
        for (i in colors.indices) colors[i]=
            (255f*EdgeMask.dim(samples[i],shade)*lightFade/opacity).roundToInt().coerceIn(0,255) shl 24
        paint.shader=LinearGradient(x,y,x+sign*dx,y+sign*dy,colors,null,Shader.TileMode.CLAMP)
        canvas.drawPaint(paint)
    }
    fun clear():Boolean {
        follow=null
        removeCallbacks(tick)
        settling=false
        if (!shown) return false
        shown=false
        runCatching { wm.removeViewImmediate(this) }
        return true
    }
}
