package dev.gom.foldlight

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Bitmap
import android.opengl.EGL14.*
import android.opengl.EGLConfig
import android.opengl.GLES30.*
import android.opengl.GLUtils
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import java.io.File
import java.util.concurrent.CountDownLatch

internal data class Frame(val width: Int, val height: Int, val angle: Float,
                          val mode: Int, val rotation: Int, val meter:FrameRange?=null,
                          val holdClosed:Boolean=false,val entry:Float=1f,val viewModel:Int=0,
                          val origin:LightSample?=null) {
    // A late capture or a switch may skip most of a gesture. Even in
    // that case, enter soft first and recover light before sharp detail.
    private fun blend(start:Float?,end:Float,light:Boolean):Float {
        val a=start ?: 0f
        if (entry>=1f) return end
        if (entry<=0f) return a
        val lead=(end<a)==light
        val u=if (lead) entry*(2f-entry) else entry*entry
        return a+(end-a)*u
    }
    private val outer=mode==0 || (mode==2 && angle<90f)
    // Blend exposure and focus separately, including across display handoffs.
    val shade=if (viewModel==FoldLightCurve.LEAF)
        blend(origin?.shade,FoldLightCurve.closure(angle,outer),light=true) else 0f
    val tilt=if (mode==1 && viewModel!=FoldLightCurve.LEAF) FoldLightCurve.imageTilt(angle,viewModel)*entry else 0f
    val strength=if (viewModel==FoldLightCurve.LEAF)
        blend(origin?.blur,FoldLightCurve.leafStrength(angle,outer),light=false)
        else FoldLightCurve.panelStrength(angle,holdClosed)*entry
}

/** One EGL worker per surface owner. Coalesce input during shader compilation/upload. */
internal class Draw(private val app: Context, private val wallpaper: Boolean, private val report: (String) -> Unit,
                    private var snapshot: Bitmap? = null) {
    private val worker = HandlerThread("FoldLight-EGL").apply { start() }
    private val handler = Handler(worker.looper)
    private var display = EGL_NO_DISPLAY
    private var context = EGL_NO_CONTEXT
    private var window = EGL_NO_SURFACE
    private var config: EGLConfig? = null
    private var dirty = true
    private var program = 0
    private var texture = 0
    private var filtered:EdgeImage?=null
    private val blurMaps=IntArray(SoftBlur.widths.size)
    private var useLevels=-1
    private var angle = -1
    private var tilt = -1
    private var model = -1
    private var blur = -1
    private var shade = -1
    private var viewport = -1
    private var mode = -1
    private var artwork = -1
    private var rotation = -1
    private var surface: Surface? = null
    private var last: Frame? = null
    // Bound on the render thread in the same FIFO as surface replacement.
    private var firstSwap:(() -> Unit)?=null
    private var onWindowError:((String) -> Unit)?=null
    private val render = Runnable {
        val frame = synchronized(this) { last } ?: return@Runnable
        val s = surface ?: return@Runnable
        if (!s.isValid) return@Runnable
        try {
            if (window == EGL_NO_SURFACE) initGL(s)
            if (dirty) {
                if (texture != 0) deleteMaps()
                upload()
                dirty = false
            }
            glViewport(0, 0, frame.width, frame.height)
            glUniform2f(viewport, frame.width.toFloat(), frame.height.toFloat())
            glUniform1f(angle, frame.angle)
            glUniform1f(tilt,frame.tilt)
            glUniform1i(model,frame.viewModel)
            glUniform1f(blur,frame.strength)
            glUniform1f(shade,frame.shade)
            glUniform1i(mode, frame.mode)
            glUniform1i(rotation, frame.rotation)
            glDrawArrays(GL_TRIANGLES, 0, 3)
            check(eglSwapBuffers(display, window)) { "Swap failed, EGL ${eglGetError()}" }
            frame.meter?.submit(frame.angle,frame.strength)
            firstSwap?.let { firstSwap=null; it() }
        } catch (e: Exception) {
            Log.e("FoldLight", "GL frame failed", e)
            releaseGL()
            (onWindowError ?: report)(e.message ?: "GL error")
        }
    }

    // The service owns this EGL context. Retain the linked program across
    // gestures, release the previous screenshot texture on the GL worker.
    fun setShot(bitmap:Bitmap,image:EdgeImage?) {
        handler.post {
            filtered=image
            snapshot=bitmap
            dirty=true
        }
    }
    fun attach(s: Surface, swapped:(() -> Unit)?=null, failed:((String) -> Unit)?=null) {
        handler.post {
            surface=s
            firstSwap=swapped
            onWindowError=failed
        }
    }
    // Only called after the old surface has detached. Keep the gesture's
    // original bitmap so recovery needs no additional screenshot permission.
    fun resetWindow() { handler.post { releaseGL(); dirty=true } }
    @Synchronized fun show(frame: Frame) {
        last = frame
        if (!handler.hasCallbacks(render)) handler.post(render)
    }
    fun reload() {
        handler.post { dirty = true; render.run() }
    }
    // Keep the scene and shader across brief Surface replacements during a fold.
    // The main thread must not return from surfaceDestroyed while GL uses the window.
    // Ordered after SurfaceHolder teardown on the same worker.
    fun discardShot() {
        handler.post {
            filtered=null
            snapshot=null
            dirty=true
        }
    }
    fun detach(final: Boolean = false) {
        handler.removeCallbacks(render)
        val done = CountDownLatch(1)
        handler.post {
            try {
                surface = null
                firstSwap=null
                onWindowError=null
                if (final) { snapshot=null; filtered=null; releaseGL() }
                else if (window != EGL_NO_SURFACE) {
                    // A captured frame must not stay in the texture cache after
                    // the gesture. Delete it before unbinding this context.
                    if (snapshot!=null && texture!=0) {
                        deleteMaps()
                        dirty=true
                    }
                    eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT)
                    eglDestroySurface(display, window)
                    window = EGL_NO_SURFACE
                }
            } finally { done.countDown() }
        }
        done.await()
    }
    fun close() { detach(true); worker.quitSafely() }

    private fun shader(type: Int, path: String): Int {
        val id = glCreateShader(type)
        glShaderSource(id, app.assets.open(path).bufferedReader().use { it.readText() })
        glCompileShader(id)
        val ok = IntArray(1)
        glGetShaderiv(id, GL_COMPILE_STATUS, ok, 0)
        check(ok[0] != 0) { glGetShaderInfoLog(id) }
        return id
    }
    private fun bindWindow(s: Surface) {
        window = eglCreateWindowSurface(display, config, s, intArrayOf(EGL_NONE), 0)
        check(window != EGL_NO_SURFACE && eglMakeCurrent(display, window, window, context))
    }
    private fun initGL(s: Surface) {
        if (context != EGL_NO_CONTEXT) {
            bindWindow(s)
            glUseProgram(program)
            if (texture!=0) {
                glActiveTexture(GL_TEXTURE0)
                glBindTexture(GL_TEXTURE_2D,texture)
            }
            return
        }
        val version = IntArray(2)
        display = eglGetDisplay(EGL_DEFAULT_DISPLAY)
        check(display != EGL_NO_DISPLAY && eglInitialize(display, version, 0, version, 1))
        val attrs = intArrayOf(EGL_RENDERABLE_TYPE, 0x40, EGL_SURFACE_TYPE, EGL_WINDOW_BIT,
            EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8, EGL_NONE)
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        check(eglChooseConfig(display, attrs, 0, configs, 0, 1, count, 0) && count[0] == 1)
        config = configs[0]
        context = eglCreateContext(display, config, EGL_NO_CONTEXT,
            intArrayOf(EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE), 0)
        check(context != EGL_NO_CONTEXT)
        bindWindow(s)
        program = glCreateProgram()
        val vs = shader(GL_VERTEX_SHADER, "full.vert")
        val fs = shader(GL_FRAGMENT_SHADER, "fold.frag")
        glAttachShader(program, vs)
        glAttachShader(program, fs)
        glLinkProgram(program)
        glDeleteShader(vs)
        glDeleteShader(fs)
        val ok = IntArray(1)
        glGetProgramiv(program, GL_LINK_STATUS, ok, 0)
        check(ok[0] != 0) { glGetProgramInfoLog(program) }
        glUseProgram(program)
        fun uniform(name: String) = glGetUniformLocation(program, name).also { check(it >= 0) }
        angle = uniform("degreesOpen")
        tilt = uniform("imageTilt")
        model = uniform("viewModel")
        blur = uniform("blurStrength")
        shade = uniform("closure")
        mode = uniform("mode")
        artwork = uniform("artwork")
        rotation = uniform("rotation")
        viewport = uniform("viewport")
        glUniform1i(uniform("scene"), 0)
        useLevels=uniform("useLevels")
        for(i in blurMaps.indices) glUniform1i(uniform("soft$i"),i+1)
        dirty = true
    }

    private fun deleteMaps() {
        glDeleteTextures(1,intArrayOf(texture),0)
        texture=0
        glDeleteTextures(blurMaps.size,blurMaps,0)
        blurMaps.fill(0)
    }

    private fun uploadLevels(image:EdgeImage) {
        glGenTextures(blurMaps.size,blurMaps,0)
        for (i in blurMaps.indices) {
            glActiveTexture(GL_TEXTURE0+i+1)
            glBindTexture(GL_TEXTURE_2D,blurMaps[i])
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE)
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE)
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR)
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR)
            GLUtils.texImage2D(GL_TEXTURE_2D,0,image.levels[i],0)
        }
        glActiveTexture(GL_TEXTURE0)
    }

    private fun textureSetup() {
        val ids = IntArray(1)
        glGenTextures(1, ids, 0)
        texture = ids[0]
        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_2D, texture)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
    }

    private fun upload() {
        // The overlay owns this image until close() has drained the GL worker.
        glUniform1i(useLevels,if (filtered!=null) 1 else 0)
        snapshot?.let { frame ->
            textureSetup()
            glUniform1i(artwork,3)
            GLUtils.texImage2D(GL_TEXTURE_2D,0,frame,0)
            val source=filtered
            if (source==null) glGenerateMipmap(GL_TEXTURE_2D)
            else {
                glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR)
                uploadLevels(source)
            }
            check(glGetError()==GL_NO_ERROR) { "Local upload failed" }
            return
        }
        val file = File(app.filesDir, "scene.jpg")
        val prefs=app.getSharedPreferences("scene",Context.MODE_PRIVATE)
        val custom = if (file.isFile) BitmapFactory.decodeFile(file.path) else null
        val study = !wallpaper && prefs.getBoolean("study",true)
        val bitmap = custom ?: app.assets.open(if (study) "study.webp" else "dunes.webp")
            .use { requireNotNull(BitmapFactory.decodeStream(it)) }
        glUniform1i(artwork, if (custom!=null) 0 else if (study) 2 else 1)
        try {
            textureSetup()
            GLUtils.texImage2D(GL_TEXTURE_2D, 0, bitmap, 0)
            glGenerateMipmap(GL_TEXTURE_2D)
            check(glGetError() == GL_NO_ERROR) { "Texture error" }
        } finally { bitmap.recycle() }
    }

    private fun releaseGL() {
        if (display != EGL_NO_DISPLAY) {
            eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT)
            if (window != EGL_NO_SURFACE) eglDestroySurface(display, window)
            if (context != EGL_NO_CONTEXT) eglDestroyContext(display, context)
            eglTerminate(display)
            eglReleaseThread()
        }
        window = EGL_NO_SURFACE
        context = EGL_NO_CONTEXT
        display = EGL_NO_DISPLAY
        texture = 0
        blurMaps.fill(0)
        config = null
    }
}
