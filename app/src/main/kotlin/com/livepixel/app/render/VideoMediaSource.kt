package com.livepixel.app.render

import android.content.Context
import android.graphics.SurfaceTexture
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.Surface
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import com.livepixel.app.data.MediaConfig
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Hardware-accelerated MP4/WebM wallpaper playback bridging Media3 ExoPlayer
 * straight to an OpenGL ES 3.0 GL_TEXTURE_EXTERNAL_OES texture.
 */
class VideoMediaSource(
    private val context: Context,
    private val onFrameAvailableCallback: () -> Unit,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val frameAvailable = AtomicBoolean(false)

    @Volatile
    var videoWidth: Int = 1080
        private set

    @Volatile
    var videoHeight: Int = 1920
        private set

    var oesTextureId: Int = 0
        private set

    private var surfaceTexture: SurfaceTexture? = null
    private var outputSurface: Surface? = null
    private var exoPlayer: ExoPlayer? = null

    val texMatrix: FloatArray = FloatArray(16).also {
        android.opengl.Matrix.setIdentityM(it, 0)
    }

    private var currentKey: String? = null
    private var isPausedByLifecycle = false

    fun resetForNewContext() {
        // Drop stale EGL texture & surface handles before recreating them in initGl()
        frameAvailable.set(false)
        oesTextureId = 0
        val oldSurface = outputSurface
        outputSurface = null
        val oldSt = surfaceTexture
        surfaceTexture = null
        oldSt?.setOnFrameAvailableListener(null)
        mainHandler.post {
            exoPlayer?.clearVideoSurface()
            oldSurface?.release()
            oldSt?.release()
        }
    }

    fun initGl() {
        if (oesTextureId != 0) return
        oesTextureId = ShaderProgram.createExternalOesTexture()
        val st = SurfaceTexture(oesTextureId).apply {
            setOnFrameAvailableListener {
                frameAvailable.set(true)
                onFrameAvailableCallback()
            }
        }
        val surface = Surface(st)
        surfaceTexture = st
        outputSurface = surface
        mainHandler.post {
            exoPlayer?.setVideoSurface(surface)
        }
    }

    fun load(videoFile: File, config: MediaConfig) {
        if (!videoFile.exists()) return
        val key = "${videoFile.absolutePath}|${config.trimStartMs}|${config.trimEndMs}"
        val uri = Uri.fromFile(videoFile)

        mainHandler.post {
            val player = exoPlayer ?: ExoPlayer.Builder(context).build().also { created ->
                created.repeatMode = Player.REPEAT_MODE_ONE
                created.addListener(object : Player.Listener {
                    override fun onVideoSizeChanged(size: VideoSize) {
                        if (size.width > 0 && size.height > 0) {
                            videoWidth = size.width
                            videoHeight = size.height
                        }
                    }
                })
                outputSurface?.let { created.setVideoSurface(it) }
                exoPlayer = created
            }

            if (key != currentKey) {
                currentKey = key
                val itemBuilder = MediaItem.Builder().setUri(uri)
                if (config.trimStartMs > 0L || config.trimEndMs > 0L) {
                    val clip = MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(config.trimStartMs.coerceAtLeast(0L))
                    if (config.trimEndMs > config.trimStartMs) {
                        clip.setEndPositionMs(config.trimEndMs)
                    }
                    itemBuilder.setClippingConfiguration(clip.build())
                }
                player.setMediaItem(itemBuilder.build())
                player.prepare()
            }

            player.volume = if (config.muted) 0f else 1f
            player.playbackParameters = PlaybackParameters(config.speed.coerceIn(0.25f, 2.0f))
            player.playWhenReady = !isPausedByLifecycle
        }
    }

    fun updatePlaybackSettings(config: MediaConfig) {
        mainHandler.post {
            exoPlayer?.let { player ->
                player.volume = if (config.muted) 0f else 1f
                player.playbackParameters = PlaybackParameters(config.speed.coerceIn(0.25f, 2.0f))
            }
        }
    }

    /** Called on GL thread before drawing Pass 1. */
    fun updateTexImageIfNeeded(): Boolean {
        val st = surfaceTexture ?: return false
        if (frameAvailable.compareAndSet(true, false)) {
            runCatching {
                st.updateTexImage()
                st.getTransformMatrix(texMatrix)
            }
            return true
        }
        return false
    }

    fun setLifecyclePaused(paused: Boolean) {
        isPausedByLifecycle = paused
        mainHandler.post {
            exoPlayer?.playWhenReady = !paused
        }
    }

    fun release() {
        currentKey = null
        val playerToRelease = exoPlayer
        exoPlayer = null
        mainHandler.post {
            playerToRelease?.clearVideoSurface()
            playerToRelease?.release()
        }
        outputSurface?.release()
        outputSurface = null
        surfaceTexture?.setOnFrameAvailableListener(null)
        surfaceTexture?.release()
        surfaceTexture = null
        ShaderProgram.deleteTexture(oesTextureId)
        oesTextureId = 0
    }
}
