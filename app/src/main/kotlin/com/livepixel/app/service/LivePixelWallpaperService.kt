package com.livepixel.app.service

import android.content.Context
import android.opengl.GLSurfaceView
import android.os.Handler
import android.os.Looper
import android.service.wallpaper.WallpaperService
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.ViewConfiguration
import com.livepixel.app.LivePixelApp
import com.livepixel.app.data.ShortcutActionType
import com.livepixel.app.interactive.ActionLauncher
import com.livepixel.app.interactive.PixelIconController
import com.livepixel.app.render.LivePixelRenderer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlin.math.hypot

/**
 * Android Live Wallpaper Engine rendering video, GIF, and pixelfx sprites
 * via OpenGL ES 3.0 with strict visibility-based power management and
 * native Home-Screen clickable pixel icon launching.
 */
class LivePixelWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = LivePixelEngine()

    private inner class LivePixelEngine : Engine() {
        private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        private val mainHandler = Handler(Looper.getMainLooper())
        private val iconController = PixelIconController()

        private var glView: WallpaperGlSurfaceView? = null
        private var renderer: LivePixelRenderer? = null

        private var downX = 0f
        private var downY = 0f
        private var downTime = 0L
        private val touchSlop by lazy { ViewConfiguration.get(this@LivePixelWallpaperService).scaledTouchSlop }

        private inner class WallpaperGlSurfaceView(context: Context) : GLSurfaceView(context) {
            // Outer LivePixelEngine reference is initialized before super(context) runs GLSurfaceView.init()
            override fun getHolder(): SurfaceHolder = this@LivePixelEngine.surfaceHolder

            fun destroyView() {
                super.onDetachedFromWindow()
            }
        }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            setTouchEventsEnabled(true)

            val app = application as LivePixelApp
            val view = WallpaperGlSurfaceView(this@LivePixelWallpaperService)
            view.setEGLContextClientVersion(3)
            view.preserveEGLContextOnPause = true

            val r = LivePixelRenderer(
                context = this@LivePixelWallpaperService,
                catalog = app.catalog,
                iconController = iconController,
                presetDirResolver = { presetId -> app.repository.presetDirectory(presetId) },
                onRequestRender = { view.requestRender() },
            )
            view.setRenderer(r)
            view.renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY

            glView = view
            renderer = r

            engineScope.launch {
                combine(app.repository.activePreset, app.repository.settings) { preset, settings ->
                    preset to settings
                }.collect { (preset, settings) ->
                    r.updatePreset(preset, powerSaverThrottle = settings.powerSaverAdaptiveThrottle)
                }
            }
        }

        override fun onVisibilityChanged(visible: Boolean) {
            super.onVisibilityChanged(visible)
            val view = glView ?: return
            val r = renderer ?: return
            if (visible) {
                r.setLifecyclePaused(false)
                view.onResume()
                view.renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
            } else {
                // Zero-FPS / zero-CPU battery guardrail whenever screen is off or covered
                view.renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
                view.onPause()
                r.setLifecyclePaused(true)
            }
        }

        override fun onTouchEvent(event: MotionEvent) {
            super.onTouchEvent(event)
            if (isPreview) return
            val r = renderer ?: return

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    downY = event.y
                    downTime = event.eventTime
                }

                MotionEvent.ACTION_UP -> {
                    val dist = hypot(event.x - downX, event.y - downY)
                    val dt = event.eventTime - downTime
                    // Distinguish deliberate tap from launcher page swipe
                    if (dist <= touchSlop * 1.5f && dt <= 450L) {
                        val preset = r.getCurrentPreset()
                        val hit = iconController.hitTest(
                            touchX = event.x,
                            touchY = event.y,
                            viewWidth = r.viewportWidth,
                            viewHeight = r.viewportHeight,
                            icons = preset.icons,
                            clickableOnly = true,
                        )
                        if (hit != null) {
                            iconController.triggerTapVisual(hit)
                            glView?.requestRender()
                            if (hit.action.type != ShortcutActionType.NONE) {
                                mainHandler.postDelayed({
                                    ActionLauncher.execute(this@LivePixelWallpaperService, hit.action)
                                }, 180L)
                            }
                        }
                    }
                }
            }
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            super.onSurfaceDestroyed(holder)
            renderer?.setLifecyclePaused(true)
            glView?.onPause()
        }

        override fun onDestroy() {
            super.onDestroy()
            mainHandler.removeCallbacksAndMessages(null)
            engineScope.cancel()
            val r = renderer
            val view = glView
            view?.queueEvent { r?.releaseGl() }
            view?.destroyView()
            iconController.clear()
            renderer = null
            glView = null
        }
    }
}
