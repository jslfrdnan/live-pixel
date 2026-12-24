package com.livepixel.app.lockscreen

import android.app.KeyguardManager
import android.content.Context
import android.opengl.GLSurfaceView
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.livepixel.app.LivePixelApp
import com.livepixel.app.data.PixelIconBinding
import com.livepixel.app.data.ShortcutActionType
import com.livepixel.app.interactive.ActionLauncher
import com.livepixel.app.interactive.PixelIconController
import com.livepixel.app.render.LivePixelRenderer
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Opt-in Lock-Screen Mode Activity displayed on wake using official setShowWhenLocked APIs.
 * Plays the active live video/GIF + pixelfx wallpaper with clickable pixel icons:
 *   - Tapping a pixel icon plays its pixelfx burst, prompts biometric/PIN unlock via
 *     KeyguardManager.requestDismissKeyguard(), and immediately launches the bound app.
 *   - Swiping up dismisses cleanly to the stock unlock / home screen.
 *   - Optionally displays a minimal retro pixel time readout at the top.
 */
class LockScreenActivity : ComponentActivity() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val iconController = PixelIconController()

    private var glView: GLSurfaceView? = null
    private var renderer: LivePixelRenderer? = null

    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureLockScreenWindow()

        val app = application as LivePixelApp
        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop

        setContent {
            val activePreset by app.repository.activePreset.collectAsState(initial = null)
            val settings by app.repository.settings.collectAsState()

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF0C0B12))
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        GLSurfaceView(ctx).apply {
                            setEGLContextClientVersion(3)
                            preserveEGLContextOnPause = true
                            val r = LivePixelRenderer(
                                context = ctx,
                                catalog = app.catalog,
                                iconController = iconController,
                                presetDirResolver = { id -> app.repository.presetDirectory(id) },
                                onRequestRender = { requestRender() },
                            )
                            setRenderer(r)
                            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY

                            setOnTouchListener { _, event ->
                                handleTouch(event, r, touchSlop)
                                true
                            }

                            renderer = r
                            glView = this
                        }
                    },
                    update = {
                        activePreset?.let { preset ->
                            renderer?.updatePreset(
                                preset = preset,
                                powerSaverThrottle = settings.powerSaverAdaptiveThrottle,
                            )
                        }
                    },
                )

                if (settings.lockScreenShowPixelClock) {
                    MinimalPixelClockHeader(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 56.dp),
                    )
                }

                Text(
                    text = "SWIPE UP TO UNLOCK",
                    color = Color.White.copy(alpha = 0.55f),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    letterSpacing = 2.sp,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 26.dp),
                )
            }
        }
    }

    private fun handleTouch(event: MotionEvent, r: LivePixelRenderer, touchSlop: Int) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                downTime = event.eventTime
            }

            MotionEvent.ACTION_UP -> {
                val dx = event.x - downX
                val dy = event.y - downY
                val dist = hypot(dx, dy)
                val dt = event.eventTime - downTime

                // Swipe up dismisses Lock-Screen Mode cleanly
                if (dy < -140f && abs(dy) > abs(dx) * 1.4f) {
                    finish()
                    return
                }

                if (dist <= touchSlop * 1.6f && dt <= 500L) {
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
                        onPixelIconTapped(hit)
                    }
                }
            }
        }
    }

    private fun onPixelIconTapped(icon: PixelIconBinding) {
        iconController.triggerTapVisual(icon)
        glView?.requestRender()
        if (icon.action.type == ShortcutActionType.NONE) return

        mainHandler.postDelayed({
            val km = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
            if (km.isKeyguardLocked) {
                km.requestDismissKeyguard(
                    this,
                    object : KeyguardManager.KeyguardDismissCallback() {
                        override fun onDismissSucceeded() {
                            ActionLauncher.execute(this@LockScreenActivity, icon.action)
                            finish()
                        }

                        override fun onDismissCancelled() {
                            // User cancelled unlock; keep lock screen active
                        }

                        override fun onDismissError() {
                            finish()
                        }
                    },
                )
            } else {
                ActionLauncher.execute(this@LockScreenActivity, icon.action)
                finish()
            }
        }, 180L)
    }

    @Suppress("DEPRECATION")
    private fun configureLockScreenWindow() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }

        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    override fun onResume() {
        super.onResume()
        renderer?.setLifecyclePaused(false)
        glView?.onResume()
    }

    override fun onPause() {
        super.onPause()
        renderer?.setLifecyclePaused(true)
        glView?.onPause()
    }

    override fun onDestroy() {
        super.onDestroy()
        mainHandler.removeCallbacksAndMessages(null)
        val r = renderer
        glView?.queueEvent { r?.releaseGl() }
        iconController.clear()
        renderer = null
        glView = null
    }
}

@Composable
private fun MinimalPixelClockHeader(modifier: Modifier = Modifier) {
    var timeText by remember { mutableStateOf("") }
    var dateText by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        val dateFmt = SimpleDateFormat("EEE, MMM dd", Locale.getDefault())
        while (true) {
            val now = Date()
            timeText = timeFmt.format(now)
            dateText = dateFmt.format(now).uppercase(Locale.getDefault())
            delay(1_000L)
        }
    }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = timeText,
            style = TextStyle(
                color = Color.White,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 52.sp,
                letterSpacing = 4.sp,
                shadow = Shadow(
                    color = Color.Black.copy(alpha = 0.85f),
                    offset = Offset(4f, 4f),
                    blurRadius = 0f, // Hard pixel drop shadow
                ),
            ),
        )
        Text(
            text = dateText,
            style = TextStyle(
                color = Color(0xFFCCE8FF),
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Medium,
                fontSize = 13.sp,
                letterSpacing = 2.sp,
                shadow = Shadow(
                    color = Color.Black.copy(alpha = 0.85f),
                    offset = Offset(2f, 2f),
                    blurRadius = 0f,
                ),
            ),
        )
    }
}
