package com.livepixel.app.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Movie
import android.opengl.GLES30
import android.opengl.GLUtils
import java.io.File

/**
 * Lightweight animated GIF wallpaper decoder that renders each timed frame into
 * a pooled Bitmap and uploads via glTexSubImage2D with GL_NEAREST filtering so
 * pixel-art GIFs stay razor-sharp.
 */
@Suppress("DEPRECATION")
class GifMediaSource {
    private var movie: Movie? = null
    private var frameBitmap: Bitmap? = null
    private var frameCanvas: Canvas? = null
    private var durationMs: Int = 1000
    private var currentPath: String? = null
    private var lastRenderedMovieTime: Int = -1

    var textureId: Int = 0
        private set

    var gifWidth: Int = 1
        private set

    var gifHeight: Int = 1
        private set

    fun load(gifFile: File): Boolean {
        if (!gifFile.exists()) return false
        if (currentPath == gifFile.absolutePath && movie != null && textureId != 0) return true

        release()
        val decoded = runCatching { Movie.decodeFile(gifFile.absolutePath) }.getOrNull() ?: return false
        if (decoded.width() <= 0 || decoded.height() <= 0) return false

        movie = decoded
        gifWidth = decoded.width()
        gifHeight = decoded.height()
        durationMs = decoded.duration().let { if (it <= 0) 1000 else it }
        currentPath = gifFile.absolutePath
        lastRenderedMovieTime = -1

        val bmp = Bitmap.createBitmap(gifWidth, gifHeight, Bitmap.Config.ARGB_8888)
        frameBitmap = bmp
        frameCanvas = Canvas(bmp)
        textureId = ShaderProgram.uploadBitmapTexture(bmp, nearest = true)
        return true
    }

    /** Called on GL thread. Updates texture only when the animated GIF advances. */
    fun updateFrame(elapsedMs: Long, speed: Float): Boolean {
        val m = movie ?: return false
        val bmp = frameBitmap ?: return false
        val canvas = frameCanvas ?: return false
        if (textureId == 0) return false

        val scaled = (elapsedMs * speed.coerceIn(0.25f, 2.0f)).toLong()
        val relTime = ((scaled % durationMs) + durationMs).toInt() % durationMs

        // Quantize to ~16ms buckets to avoid redundant uploads
        val bucket = relTime / 16
        if (bucket == lastRenderedMovieTime) return false
        lastRenderedMovieTime = bucket

        m.setTime(relTime)
        canvas.drawColor(Color.BLACK)
        m.draw(canvas, 0f, 0f)

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textureId)
        GLUtils.texSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, 0, bmp)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        return true
    }

    fun resetForNewContext() {
        // Old EGL context already destroyed textureId; force re-upload on next syncMediaSourceOnGlThread
        textureId = 0
        currentPath = null
        lastRenderedMovieTime = -1
    }

    fun release() {
        ShaderProgram.deleteTexture(textureId)
        textureId = 0
        frameCanvas = null
        frameBitmap?.recycle()
        frameBitmap = null
        movie = null
        currentPath = null
        lastRenderedMovieTime = -1
    }
}
