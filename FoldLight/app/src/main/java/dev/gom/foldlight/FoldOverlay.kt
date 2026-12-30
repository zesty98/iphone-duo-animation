package dev.gom.foldlight

import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.*
import android.widget.FrameLayout
import android.view.WindowManager.LayoutParams as LP

/** One window per gesture, including stationary intermediate poses. Service retains the image and reader. */
internal class FoldOverlay(
    private val context: Context,
    private val manager: WindowManager,
    private val draw: Draw?,
    private val gate: ScreenMotion,
    val dismiss: () -> Unit,
    val testing: Boolean,
    private val meter:()-> FrameRange?,
    private val link:LeafLink?,
    private val sourceCover:Boolean,
    edgeImage:EdgeImage?,
    private val route:EdgeRoute,
    val report: (String) -> Unit,
    val onFailure: (String) -> Unit
) : SurfaceHolder.Callback, Choreographer.FrameCallback {
    private val motion get()=gate.motion
    // A dedicated secure buffer queue lets EGL present without waiting for
    // HWUI to acquire the first TextureView image in a previous window.
    private val direct=edgeImage!=null && route.canvasOnly
    private val view=if (direct) null else SurfaceView(context).apply {
        setSecure(true)
        holder.setFormat(PixelFormat.TRANSLUCENT)
    }
    private val native=edgeImage?.let { EdgeCanvas(context,it) { report("CANVAS_FRAME") } }
    private val content=FrameLayout(context).apply {
        view?.let { addView(it,-1,-1) }
        native?.let { addView(it,-1,-1) }
    }
    private val canvasOnly get()=native!=null && route.canvasOnly
    private val main=Handler(Looper.getMainLooper())
    private val origin=link?.last
    private val startup=FrameStartup(if (origin!=null || (link!=null && sourceCover)) 2f else 1f)
    private val deadline=Runnable {
        if (!closed && !startup.presented && !canvasOnly) {
            fallback(if (bound) "SWAP_TIMEOUT" else "SURFACE_TIMEOUT")
        }
    }
    private fun fallback(reason:String) {
        if (closed || canvasOnly) return
        if (native==null) { onFailure(reason); return }
        report(reason)
        route.failed()
        cancelFrames()
        main.removeCallbacks(deadline)
        report("CANVAS_PIN")
        // The native view is already presenting the same capture. Never
        // synchronously tear down a busy EGL surface on the deadline path.
        request()
    }
    private fun watch() {
        if (canvasOnly) return
        main.removeCallbacks(deadline)
        main.postDelayed(deadline,FrameStartup.TIMEOUT_MS)
    }
    private val root=OverlayRoot(context,content,report)
    private var bound=false
    private var last=0L
    private var closed=false
    private var posted=false
    private val projection=if (edgeImage!=null) FoldLightCurve.LEAF else context.getSharedPreferences("screen",Context.MODE_PRIVATE)
        .getInt(FoldLightCurve.EFFECT_KEY,FoldLightCurve.LEAF).coerceIn(0,3)
    private val clock=Choreographer.getInstance()
    // A direct window has no SurfaceHolder to start the clock. Drive it
    // from the service looper, also when the activity has stopped.
    private val pulse=Runnable { doFrame(System.nanoTime()) }
    private val firstCanvas=Runnable {
        if (!closed && canvasOnly && native?.drew!=true) {
            onFailure(if (content.width<=0 || content.height<=0) "NO_LAYOUT" else "NO_CANVAS_DRAW")
        }
    }
    private fun cancelFrames() {
        main.removeCallbacks(pulse)
        clock.removeFrameCallback(this)
        posted=false
    }

    fun attach() {
        val params=LP(LP.MATCH_PARENT,LP.MATCH_PARENT,LP.TYPE_APPLICATION_OVERLAY,
            LP.FLAG_NOT_FOCUSABLE or LP.FLAG_LAYOUT_IN_SCREEN or LP.FLAG_SECURE, PixelFormat.TRANSLUCENT).apply {
            setFitInsetsTypes(0)
            layoutInDisplayCutoutMode=LP.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            title="FoldLightCapture"
        }
        if (view!=null) view.holder.addCallback(this) else report("CANVAS_ONLY")
        content.importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        // Never pass a tap through the frozen image to a possibly different app.
        // A grip or a cancelled pointer during folding must not dismiss the frame.
        val slop=ViewConfiguration.get(context).scaledTouchSlop.toFloat()
        var x=0f
        var y=0f
        var tap=false
        content.setOnTouchListener { _,event ->
            when(event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { x=event.x; y=event.y; tap=true }
                MotionEvent.ACTION_MOVE -> if (kotlin.math.abs(event.x-x)>slop ||
                    kotlin.math.abs(event.y-y)>slop) tap=false
                MotionEvent.ACTION_UP -> {
                    if (tap && event.eventTime-event.downTime<=ViewConfiguration.getLongPressTimeout() &&
                        kotlin.math.abs(event.x-x)<=slop && kotlin.math.abs(event.y-y)<=slop)
                        content.post { if (!closed) dismiss() }
                    tap=false
                }
                else -> tap=false
            }
            true
        }
        root.showBadge(testing)
        watch()
        manager.addView(root,params)
        if (direct) {
            main.postDelayed(firstCanvas,400L)
            content.addOnLayoutChangeListener { _,l,t,r,b,ol,ot,or,ob ->
                if (r-l!=or-ol || b-t!=ob-ot) request()
            }
        }
        request()
    }
    fun keepFrame(): Boolean {
        if (closed || !root.isAttachedToWindow) return false
        request()
        if (native!=null && route.useCanvas(startup.presented)) return native.drew &&
            sourceCover==isCover(content.width,content.height)
        return bound && view?.holder?.surface?.isValid==true && startup.presented
    }
    fun refresh() = request()
    private fun request() {
        if (!closed && !posted && (bound || native!=null)) {
            posted=true
            if (canvasOnly) {
                val age=if (last==0L) 16L else (System.nanoTime()-last)/1_000_000L
                main.postDelayed(pulse,(16L-age).coerceIn(0L,16L))
            } else clock.postFrameCallback(this)
        }
    }
    private var mismatch=false
    private val recheck=Runnable {
        if (!closed && mismatch) {
            if (sourceCover!=isCover(content.width,content.height)) onFailure("PANEL_SIZE")
            else request()
        }
    }
    override fun doFrame(nanos: Long) {
        posted=false
        if (closed || (!bound && native==null)) return
        val w=content.width
        val h=content.height
        if (w<=0 || h<=0) { if (!direct) request(); return }
        if (native!=null && sourceCover!=isCover(w,h)) {
            if (!mismatch) {
                mismatch=true
                report("PANEL_SIZE")
                main.postDelayed(recheck,110)
            }
            return
        }
        mismatch=false
        main.removeCallbacks(recheck)
        val dt=if (last==0L || nanos-last>100_000_000L) .016f else (nanos-last)*1e-9f
        last=nanos
        // Never gate motion or effect strength on an asynchronous swap.
        val more=startup.tick(motion,dt,native!=null)
        val frame=Frame(w,h,motion.value,if (isCover(w,h)) 0 else 1,
            content.display?.rotation ?: 0,meter(),gate.wantsFrame(android.os.SystemClock.uptimeMillis()),
            startup.entry,projection,origin)
        link?.frame(frame)
        root.showAngle(frame.angle,frame.strength)
        if (native!=null) {
            if (route.useCanvas(startup.presented)) native.submit(frame)
            else native.visibility=View.INVISIBLE
        }
        if (bound && !canvasOnly && view!=null && draw!=null) {
            val surface=view.holder.surfaceFrame
            if (surface.width()==w && surface.height()==h) draw.show(frame)
            else if (native!=null) {
                native.submit(frame)
                if (!wrongSurface) report("SURFACE_SIZE")
                wrongSurface=true
            }
        }
        if (more) request()
    }
    private var wrongSurface=false
    override fun surfaceCreated(holder:SurfaceHolder) {
        if (closed || bound || canvasOnly) return
        bound=true
        val token=startup.bind()
        last=0L
        watch()
        report("SURFACE_READY")
        checkNotNull(draw).attach(holder.surface, {
            main.post {
                if (!closed && !canvasOnly && startup.swap(token)) {
                    main.removeCallbacks(deadline)
                    report("CAPTURE_FRAME")
                    request()
                }
            }
        }, { _ ->
            main.post { if (!closed && startup.current(token)) fallback("GL_ERROR") }
        })
        request()
    }
    override fun surfaceChanged(holder:SurfaceHolder,format:Int,width:Int,height:Int) = request()
    private fun unbind() {
        if (!bound) return
        bound=false
        startup.detach()
        cancelFrames()
        draw?.detach()
    }
    override fun surfaceDestroyed(holder:SurfaceHolder) {
        unbind()
        if (!closed) { watch(); request() }
    }
    fun close(retainShot:Boolean=false) {
        if (closed) return
        closed=true
        main.removeCallbacks(recheck)
        main.removeCallbacks(firstCanvas)
        cancelFrames()
        main.removeCallbacks(deadline)
        view?.holder?.removeCallback(this)
        // SurfaceHolder owns this Surface. Stop EGL before removing the window.
        unbind()
        runCatching { manager.removeViewImmediate(root) }
        if (!retainShot) draw?.discardShot()
    }
}
