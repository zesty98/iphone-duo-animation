package dev.gom.foldlight

import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder

class FoldWallpaper : WallpaperService() {
    override fun onCreateEngine(): Engine = Live()
    private inner class Live : Engine() {
        private lateinit var control: FoldController
        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            setTouchEventsEnabled(false)
            setOffsetNotificationsEnabled(false)
            control = FoldController(applicationContext, { displayContext?.display }, wallpaper = true)
        }
        override fun onSurfaceCreated(holder: SurfaceHolder) = control.surface(holder)
        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) =
            control.size(holder)
        override fun onSurfaceRedrawNeeded(holder: SurfaceHolder) = control.request()
        override fun onVisibilityChanged(visible: Boolean) {
            if (visible) control.size(surfaceHolder)
            control.active(visible)
        }
        override fun onSurfaceDestroyed(holder: SurfaceHolder) = control.lost()
        override fun onDestroy() {
            control.close()
            super.onDestroy()
        }
    }
}
