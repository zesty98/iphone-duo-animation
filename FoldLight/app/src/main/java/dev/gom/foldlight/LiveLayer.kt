package dev.gom.foldlight

import android.content.Context
import android.graphics.*
import android.hardware.input.InputManager
import android.os.Build
import android.os.SystemClock
import android.view.*
import android.view.WindowManager.LayoutParams as LP
import kotlin.math.*

/** Never reads the contents of another app. Only attached during an effect. */
internal class LiveLayer(
    context: Context,
    private val wm: WindowManager,
    private val gate: ScreenMotion,
    private val report: (String)->Unit,
    private val failed: (String)->Unit
) : Choreographer.FrameCallback {
    private val motion get()=gate.motion
    private class Light(context: Context): View(context) {
        var strength=0f
        override fun onDraw(canvas:Canvas) {
            canvas.drawColor(Color.argb((strength*75).toInt(),16,25,38))
        }
    }
    private val view=Light(context)
    private val root=OverlayRoot(context,view,report)
    var testLabel=false
    private val params=LP(LP.MATCH_PARENT,LP.MATCH_PARENT,LP.TYPE_APPLICATION_OVERLAY,
        LP.FLAG_NOT_FOCUSABLE or LP.FLAG_NOT_TOUCHABLE or LP.FLAG_LAYOUT_IN_SCREEN or
            LP.FLAG_HARDWARE_ACCELERATED or LP.FLAG_BLUR_BEHIND,PixelFormat.TRANSLUCENT).apply {
        setFitInsetsTypes(0)
        layoutInDisplayCutoutMode=LP.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        title="FoldLightLive"
        alpha=if (Build.VERSION.SDK_INT>=31) minOf(.74f,context.getSystemService(InputManager::class.java)
            .maximumObscuringOpacityForTouch) else .74f
    }
    private val clock=Choreographer.getInstance()
    private var attached=false
    private var posted=false
    private var last=0L
    private var lastMove=0L
    private var pulseStart=-1L
    private var peak=0f
    private var fadeIn=0f
    private var lastRadius=-1
    private val full=(context.resources.displayMetrics.density*17f).coerceIn(24f,56f)
    private fun post() {
        if (!posted) {
            posted=true
            clock.postFrameCallback(this)
        }
    }
    val transitioning: Boolean get()=pulseStart>=0
    fun move(deg: Float) {
        if (!gate.holdingClosed && (transitioning || !attached) && (deg==0f || deg==180f)) return
        lastMove=SystemClock.uptimeMillis()
        pulseStart=-1
        post()
    }
    fun keepFrame(degrees: Float): Boolean {
        if (attached && !root.isAttachedToWindow) remove()
        val wasVisible=attached && !transitioning && view.isShown
        move(degrees)
        return wasVisible
    }
    fun transition() {
        if (attached && SystemClock.uptimeMillis()-lastMove<250) return
        wake()
        pulseStart=SystemClock.uptimeMillis()
        post()
    }
    override fun doFrame(nanos: Long) {
        posted=false
        val now=SystemClock.uptimeMillis()
        val dt=if (last==0L) .008f else ((nanos-last)*1e-9f).coerceIn(0f,.034f)
        last=nanos
        val moving=motion.step(dt)
        val pulse=pulseStart>=0
        val opacity=if (gate.holdingClosed) 1f else FoldLightCurve.liveOpacity(motion.target,now-lastMove)
        fadeIn=(fadeIn+dt.coerceAtMost(1f/48f)).coerceAtMost(.24f)
        peak=if (pulse) FoldLightCurve.pulse(now-pulseStart)
            else FoldLightCurve.panelStrength(motion.value,gate.wantsFrame(now))*FoldLightCurve.entry(fadeIn)*opacity
        if ((pulse && now-pulseStart>=510) || (!pulse && opacity<=0f)) {
            remove()
            return
        }
        try {
            val blur=Build.VERSION.SDK_INT>=31 && wm.isCrossWindowBlurEnabled
            val radius=if (blur) (full*peak).roundToInt() else 0
            if (Build.VERSION.SDK_INT>=31 && radius!=lastRadius) params.blurBehindRadius=radius
            if (!attached) {
                root.showBadge(testLabel)
                wm.addView(root,params)
                attached=true
                report(if (blur) "LIVE_BLUR" else "LIVE_SHADE")
            } else if (radius!=lastRadius) wm.updateViewLayout(root,params)
            lastRadius=radius
            if (!pulse) root.showAngle(motion.value,peak)
            // In capture fallback, avoid dimming a sharp, unfiltered window.
            view.strength=if (blur || !ScreenFoldService.liveOnly) 0f else peak
            view.invalidate()
            // Keep the compositor's last frame. move() wakes us on new input.
            if (pulse || moving || fadeIn<.24f || (motion.target==0f && !gate.holdingClosed) || motion.target==180f) post()
            else last=0L
        } catch (e: Exception) {
            remove()
            failed(e.javaClass.simpleName)
        }
    }
    private fun wake() {
        if (posted) {
            clock.removeFrameCallback(this)
            posted=false
        }
    }
    fun remove() {
        wake()
        if (attached) runCatching { wm.removeViewImmediate(root) }
        attached=false
        fadeIn=0f
        pulseStart=-1L
        last=0L
        lastRadius=-1
    }
}
