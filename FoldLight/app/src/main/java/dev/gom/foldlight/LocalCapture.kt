package dev.gom.foldlight

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import java.util.concurrent.Executors

/** No UI event subscriptions, node retrieval, gestures, file output or network. */
class LocalCapture:AccessibilityService() {
    companion object {
        internal var current:LocalCapture?=null
            private set
        private val worker=Executors.newSingleThreadExecutor()
    }
    private val main=Handler(Looper.getMainLooper())
    internal val throttle=FrameThrottle()
    override fun onAccessibilityEvent(event:AccessibilityEvent?)=Unit
    override fun onInterrupt()=Unit
    override fun onServiceConnected() {
        super.onServiceConnected()
        current=this
    }
    private fun detached() {
        if (current===this) {
            current=null
            ScreenFoldService.localDetached()
        }
    }
    override fun onUnbind(intent:Intent?):Boolean {
        detached()
        return super.onUnbind(intent)
    }
    override fun onDestroy() {
        detached()
        super.onDestroy()
    }

    internal fun capture(edge:Boolean,result:(Bitmap?,Int,EdgeImage?)->Unit) {
        check(current===this && ScreenFoldService.running && !ScreenFoldService.liveOnly)
        throttle.start(SystemClock.uptimeMillis())
        takeScreenshot(Display.DEFAULT_DISPLAY,worker,object:TakeScreenshotCallback {
            override fun onFailure(errorCode:Int) { main.post { result(null,errorCode,null) } }
            override fun onSuccess(screenshot:ScreenshotResult) {
                val frame=runCatching {
                    screenshot.hardwareBuffer.use { buffer ->
                        val wrapped=Bitmap.wrapHardwareBuffer(buffer,screenshot.colorSpace)
                            ?: return@use null
                        try { wrapped.copy(Bitmap.Config.ARGB_8888,false) }
                        finally { wrapped.recycle() }
                    }
                }.getOrNull()
                val blank=frame==null || blankFrame(frame)
                val filtered=if (edge && !blank) EdgeImage(frame) else null
                main.post {
                    if (blank || current!==this@LocalCapture) {
                        frame?.recycle()
                        result(null,-1,null)
                    } else result(frame,0,filtered)
                }
            }
        })
    }
    private fun blankFrame(b:Bitmap):Boolean {
        for (j in 1..8) for (i in 1..8) {
            val c=b.getPixel(b.width*i/9,b.height*j/9)
            if ((c and 0xf0f0f0)!=0) return false
        }
        return true
    }
}
