package dev.gom.foldlight

import android.content.Context
import android.graphics.Point
import android.os.SystemClock
import android.view.Choreographer
import android.view.Display
import android.view.SurfaceHolder


internal class FoldController(
    context: Context,
    private val display: () -> Display?,
    private val changed: (Float, Float?, Boolean) -> Unit = { _, _, _ -> },
    private val wallpaper: Boolean = false,
    error: (String) -> Unit = {}
) : Choreographer.FrameCallback {
    // Separate wallpaper engines can be created for the inside and the cover.
    // Only reuse a recent transition, never another application's foreground state.
    private companion object {
        var lastWallpaperCover: Boolean? = null
        var lastWallpaperTime = 0L
    }
    private val draw = Draw(context.applicationContext, wallpaper, error)
    private val clock = Choreographer.getInstance()
    val available get()=PhoneHinge.available
    var estimated=false
        private set
    private val motion = Motion(0f,bounded=true)
    private var raw: Float? = null
    private val endpoint=OpenLatch()
    private fun physical(raw:Float) = renderAngle(endpoint.resolve(raw))
    private fun publicTarget(): Float = raw ?: if (cover==true) 0f else 180f
    private val hinge:(Pose,Boolean)->Unit = { p,baseline ->
        if (visible) {
            rawAt=SystemClock.elapsedRealtime()
            raw=p.degrees
            estimated=p.estimated
            if (!demo) {
                val target=physical(p.degrees)
                if (baseline) motion.aim(target,true)
                else motion.track(target)
                request()
            }
        }
    }
    private val app=context.applicationContext
    private val screen=app.getSharedPreferences("screen",Context.MODE_PRIVATE)
    private val opening by lazy { Opening(context.assets.open("opening.csv").bufferedReader().use { it.readLines() }) }
    private var rawAt = 0L
    private fun recent() = raw?.takeIf { SystemClock.elapsedRealtime()-rawAt < 420 }
    private var visible = false
    private var attached = false
    private var cover: Boolean? = null
    private var width = 0
    private var height = 0
    private var rotation = 0
    private var posted = false
    private var last = 0L
    private var autoStart = 0L
    var demo = false
        private set
    var playing = false
        private set
    private val prefs = context.getSharedPreferences("scene", Context.MODE_PRIVATE)
    private val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        draw.reload()
    }
    init { prefs.registerOnSharedPreferenceChangeListener(listener) }

    fun surface(holder: SurfaceHolder) {
        attached = true
        draw.attach(holder.surface)
        size(holder)
    }

    @Suppress("DEPRECATION")
    fun size(holder: SurfaceHolder) {
        width = holder.surfaceFrame.width()
        height = holder.surfaceFrame.height()
        if (width <= 0 || height <= 0) return
        val screen = display()
        rotation = screen?.rotation ?: 0
        val pixels = Point(width, height)
        screen?.getRealSize(pixels)
        val now = isCover(pixels.x, pixels.y)
        val previous = cover
        cover = now
        if (previous != now && !demo) {
            val endpoint = if (now) 0f else 180f
            if (previous == null) motion.aim(renderAngle(recent() ?: endpoint), true)
            else if (!PhoneHinge.available) handoff(motion, now, recent()?.let(::renderAngle))
        }
        request()
    }

    private fun rememberPanel() {
        if (wallpaper && cover != null) {
            lastWallpaperCover = cover
            lastWallpaperTime = SystemClock.elapsedRealtime()
        }
    }

    fun active(show: Boolean) {
        if (visible == show) return
        visible = show
        if (show) {
            if (!PhoneHinge.available && wallpaper && cover != null && lastWallpaperCover != null &&
                lastWallpaperCover != cover && SystemClock.elapsedRealtime()-lastWallpaperTime < 1400L) {
                handoff(motion,cover == true,recent()?.let(::renderAngle))
            }
            last = 0L
            PhoneHinge.watch(app,hinge)
            request()
        } else {
            rememberPanel()
            PhoneHinge.unwatch(hinge)
            cancel()
        }
    }

    fun preview(deg: Float, play: Boolean = false) {
        demo = true
        playing = play
        autoStart = SystemClock.elapsedRealtime()
        motion.aim(deg, true)
        request()
    }

    fun live() {
        demo = false
        playing = false
        motion.aim(physical(publicTarget()),true)
        request()
    }

    fun request() {
        if (!posted && attached && visible && width > 0 && height > 0) {
            posted = true
            clock.postFrameCallback(this)
        }
    }
    override fun doFrame(frameTimeNanos: Long) {
        posted = false
        val dt = if (last == 0L || frameTimeNanos-last > 100_000_000L) .016f
            else (frameTimeNanos-last)*1e-9f
        last = frameTimeNanos
        if (playing) {
            val seconds = ((SystemClock.elapsedRealtime()-autoStart)%8400L)/1000f
            val phase = if (seconds<4.2f) (seconds-.30f)/3.6f else (8.10f-seconds)/3.6f
            motion.aim(opening.sample(9f*phase.coerceIn(0f,1f)),true)
        }
        val moving = motion.step(dt)
        rememberPanel()
        val mode = if (demo) 2 else if (cover == true) 0 else 1
        draw.show(Frame(width, height, motion.value, mode, if (demo) 0 else rotation,
            viewModel=screen.getInt(FoldLightCurve.EFFECT_KEY,FoldLightCurve.LEAF).coerceIn(0,3)))
        changed(motion.value, raw, cover == true)
        if (moving || playing) request()
    }
    private fun cancel() {
        clock.removeFrameCallback(this)
        posted = false
    }
    fun lost() {
        cancel()
        attached = false
        draw.detach()
    }
    fun close() {
        active(false)
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
        draw.close()
    }
}
