package com.livepixel.app.render

import android.content.Context
import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.os.PowerManager
import android.os.SystemClock
import com.livepixel.app.R
import com.livepixel.app.data.LivePixelPreset
import com.livepixel.app.data.MediaKind
import com.livepixel.app.interactive.PixelIconController
import com.livepixel.app.pixelfx.NormalizedFrame
import com.livepixel.app.pixelfx.SpriteSheetCatalog
import java.io.File
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.sin

/**
 * Shared 4-pass OpenGL ES 3.0 compositor used identically by:
 *   1. Compose Studio Editor live preview
 *   2. Android LivePixelWallpaperService (Home & Lock background)
 *   3. Opt-In LockScreenActivity (Wake overlay)
 */
class LivePixelRenderer(
    private val context: Context,
    private val catalog: SpriteSheetCatalog,
    val iconController: PixelIconController = PixelIconController(),
    private val presetDirResolver: (String) -> File,
    private val onRequestRender: () -> Unit = {},
) : GLSurfaceView.Renderer {

    private var videoProgram: ShaderProgram? = null
    private var bitmapBgProgram: ShaderProgram? = null
    private var spriteProgram: ShaderProgram? = null
    private var quadBuffer: FloatBuffer? = null

    private val videoSource = VideoMediaSource(context, onRequestRender)
    private val gifSource = GifMediaSource()
    private val spriteBatcher = PixelSpriteBatcher(context, catalog)
    private val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager

    @Volatile
    private var currentPreset: LivePixelPreset = LivePixelPreset()

    @Volatile
    private var powerSaverThrottleEnabled: Boolean = true

    @Volatile
    private var mediaDirty = true

    @Volatile
    var viewportWidth: Int = 1080
        private set

    @Volatile
    var viewportHeight: Int = 1920
        private set

    private var startTimeMs: Long = SystemClock.uptimeMillis()
    private var lastFrameDrawMs: Long = 0L

    fun updatePreset(preset: LivePixelPreset, powerSaverThrottle: Boolean = true) {
        val prev = currentPreset
        currentPreset = preset
        powerSaverThrottleEnabled = powerSaverThrottle
        if (prev.id != preset.id ||
            prev.media.kind != preset.media.kind ||
            prev.media.sourceRef != preset.media.sourceRef ||
            prev.media.trimStartMs != preset.media.trimStartMs ||
            prev.media.trimEndMs != preset.media.trimEndMs
        ) {
            mediaDirty = true
        } else if (prev.media.kind == MediaKind.VIDEO &&
            (prev.media.speed != preset.media.speed || prev.media.muted != preset.media.muted)
        ) {
            videoSource.updatePlaybackSettings(preset.media)
        }
        onRequestRender()
    }

    fun getCurrentPreset(): LivePixelPreset = currentPreset

    fun setLifecyclePaused(paused: Boolean) {
        videoSource.setLifecyclePaused(paused)
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glClearColor(0.05f, 0.04f, 0.08f, 1f)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)

        // Invalidate stale GPU handles if EGL context was lost & recreated
        spriteBatcher.resetForNewContext()
        videoSource.resetForNewContext()
        gifSource.resetForNewContext()

        quadBuffer = ShaderProgram.createUnitQuadBuffer()
        videoProgram = ShaderProgram(context, R.raw.quad_vert, R.raw.video_bg_frag)
        bitmapBgProgram = ShaderProgram(context, R.raw.quad_vert, R.raw.bitmap_bg_frag)
        spriteProgram = ShaderProgram(context, R.raw.quad_vert, R.raw.pixel_sprite_frag)

        videoSource.initGl()
        startTimeMs = SystemClock.uptimeMillis()
        mediaDirty = true
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewportWidth = width.coerceAtLeast(1)
        viewportHeight = height.coerceAtLeast(1)
        GLES30.glViewport(0, 0, viewportWidth, viewportHeight)
    }

    override fun onDrawFrame(gl: GL10?) {
        var nowMs = SystemClock.uptimeMillis()
        val isPowerSave = powerSaverThrottleEnabled && powerManager.isPowerSaveMode
        if (isPowerSave && lastFrameDrawMs > 0L) {
            val remaining = 33L - (nowMs - lastFrameDrawMs)
            if (remaining > 0L) {
                SystemClock.sleep(remaining)
                nowMs = SystemClock.uptimeMillis()
            }
        }
        lastFrameDrawMs = nowMs

        val preset = currentPreset
        val qb = quadBuffer ?: return
        val presetDir = presetDirResolver(preset.id)

        if (mediaDirty) {
            mediaDirty = false
            syncMediaSourceOnGlThread(preset, presetDir)
        }

        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        val elapsedMs = (nowMs - startTimeMs).coerceAtLeast(0L)

        // Pass 1 + Pass 2: Background Media (Video / GIF / pixelfx loop) + Dim & Vignette
        GLES30.glDisable(GLES30.GL_BLEND)
        drawBackgroundPass(preset, qb, elapsedMs)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)

        val sp = spriteProgram ?: return

        // Pass 3: Optional pixelfx Ambient Weather Overlay (paused automatically in Power Saver)
        if (preset.ambient.enabled && !isPowerSave) {
            val ambAtlas = spriteBatcher.getOrLoadAsset(preset.ambient.effectId, role = "ambient")
            if (ambAtlas != null) {
                val ambTime = (elapsedMs * preset.ambient.speed.coerceIn(0.25f, 2.0f)).toLong()
                val frame = ambAtlas.frameAt(ambTime)
                if (frame != null) {
                    // Preserve aspect ratio by center-cropping overlay quad across the viewport
                    val (halfW, halfH) = computeCoverQuadHalfExtents(
                        ambAtlas.sheet.frameWidth,
                        ambAtlas.sheet.frameHeight,
                        viewportWidth,
                        viewportHeight,
                    )
                    spriteBatcher.drawQuad(
                        program = sp,
                        quadBuffer = qb,
                        textureId = ambAtlas.textureId,
                        frame = frame,
                        centerX = 0f,
                        centerY = 0f,
                        halfW = halfW,
                        halfH = halfH,
                        opacity = preset.ambient.opacity.coerceIn(0f, 1f),
                    )
                }
            }
        }

        // Pass 4A: Clickable Pixel Icons (GL_NEAREST)
        val aspect = viewportWidth.toFloat() / viewportHeight.toFloat()
        for (icon in preset.icons) {
            val atlas = spriteBatcher.getOrLoadIcon(icon.sourceKind, icon.spriteRef, presetDir) ?: continue
            val frame = atlas.frameAt(elapsedMs) ?: continue
            val flash = iconController.tapFeedbackEnvelope(icon.id, nowMs)
            val bobOffset = if (icon.idleBob) {
                sin((elapsedMs / 480.0) + icon.normX * 6.28).toFloat() * 0.012f
            } else {
                0f
            }
            val tapScale = 1f + flash * 0.16f

            val ndcX = icon.normX * 2f - 1f
            val ndcY = (1f - icon.normY * 2f) + bobOffset
            val spriteAspect = atlas.sheet.frameHeight.toFloat() / atlas.sheet.frameWidth.coerceAtLeast(1).toFloat()
            val halfW = icon.sizeFraction * tapScale
            val halfH = halfW * aspect * spriteAspect

            spriteBatcher.drawQuad(
                program = sp,
                quadBuffer = qb,
                textureId = atlas.textureId,
                frame = frame,
                centerX = ndcX,
                centerY = ndcY,
                halfW = halfW,
                halfH = halfH,
                opacity = icon.opacity.coerceIn(0f, 1f),
                flash = flash,
            )
        }

        // Pass 4B: Active One-Shot pixelfx Tap Bursts
        for (burst in iconController.snapshotBursts()) {
            val atlas = spriteBatcher.getOrLoadAsset(burst.burstEffectId, role = "bursts")
            if (atlas == null) {
                iconController.pruneExpiredBurst(burst)
                continue
            }
            val burstElapsed = nowMs - burst.startedAtMs
            val frame = atlas.frameAt(burstElapsed)
            if (frame == null) {
                iconController.pruneExpiredBurst(burst)
                continue
            }
            val ndcX = burst.normX * 2f - 1f
            val ndcY = 1f - burst.normY * 2f
            val spriteAspect = atlas.sheet.frameHeight.toFloat() / atlas.sheet.frameWidth.coerceAtLeast(1).toFloat()
            val halfW = burst.sizeFraction
            val halfH = halfW * aspect * spriteAspect

            spriteBatcher.drawQuad(
                program = sp,
                quadBuffer = qb,
                textureId = atlas.textureId,
                frame = frame,
                centerX = ndcX,
                centerY = ndcY,
                halfW = halfW,
                halfH = halfH,
                opacity = 1f,
            )
        }
    }

    private fun syncMediaSourceOnGlThread(preset: LivePixelPreset, presetDir: File) {
        when (preset.media.kind) {
            MediaKind.VIDEO -> {
                gifSource.release()
                val file = resolveMediaFile(preset.media.sourceRef, presetDir)
                if (file != null) {
                    videoSource.load(file, preset.media)
                }
            }
            MediaKind.GIF -> {
                videoSource.setLifecyclePaused(true)
                val file = resolveMediaFile(preset.media.sourceRef, presetDir)
                if (file != null) {
                    gifSource.load(file)
                }
            }
            MediaKind.PIXELFX_LOOP -> {
                videoSource.setLifecyclePaused(true)
                gifSource.release()
                spriteBatcher.getOrLoadAsset(preset.media.sourceRef, role = "backgrounds")
            }
        }
    }

    private fun drawBackgroundPass(preset: LivePixelPreset, qb: FloatBuffer, elapsedMs: Long) {
        val m = preset.media
        when (m.kind) {
            MediaKind.VIDEO -> {
                videoSource.updateTexImageIfNeeded()
                val prog = videoProgram ?: return
                if (videoSource.oesTextureId == 0) return

                val (cropX, cropY) = computeCropScale(
                    videoSource.videoWidth,
                    videoSource.videoHeight,
                    viewportWidth,
                    viewportHeight,
                    m.zoom,
                )

                prog.use()
                GLES30.glUniform4f(prog.uniform("uQuadBounds"), 0f, 0f, 1f, 1f)
                GLES30.glUniformMatrix4fv(prog.uniform("uTexMatrix"), 1, false, videoSource.texMatrix, 0)
                GLES30.glUniform2f(prog.uniform("uCropScale"), cropX, cropY)
                GLES30.glUniform2f(prog.uniform("uPanOffset"), m.panX, m.panY)
                GLES30.glUniform1f(prog.uniform("uDim"), m.dimAmount.coerceIn(0f, 0.75f))
                GLES30.glUniform1f(prog.uniform("uVignette"), m.vignetteAmount.coerceIn(0f, 1f))

                GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, videoSource.oesTextureId)
                GLES30.glUniform1i(prog.uniform("uVideoTex"), 0)

                drawFullscreenQuad(qb)
            }

            MediaKind.GIF -> {
                gifSource.updateFrame(elapsedMs, m.speed)
                if (gifSource.textureId == 0) return
                drawBitmapBackground(
                    qb = qb,
                    textureId = gifSource.textureId,
                    frame = FULL_FRAME,
                    srcW = gifSource.gifWidth,
                    srcH = gifSource.gifHeight,
                    preset = preset,
                )
            }

            MediaKind.PIXELFX_LOOP -> {
                val atlas = spriteBatcher.getOrLoadAsset(m.sourceRef, role = "backgrounds") ?: return
                val scaledTime = (elapsedMs * m.speed.coerceIn(0.25f, 2.0f)).toLong()
                val frame = atlas.frameAt(scaledTime) ?: return
                drawBitmapBackground(
                    qb = qb,
                    textureId = atlas.textureId,
                    frame = frame,
                    srcW = atlas.sheet.frameWidth,
                    srcH = atlas.sheet.frameHeight,
                    preset = preset,
                )
            }
        }
    }

    private fun drawBitmapBackground(
        qb: FloatBuffer,
        textureId: Int,
        frame: NormalizedFrame,
        srcW: Int,
        srcH: Int,
        preset: LivePixelPreset,
    ) {
        val prog = bitmapBgProgram ?: return
        val m = preset.media
        val (cropX, cropY) = computeCropScale(srcW, srcH, viewportWidth, viewportHeight, m.zoom)

        prog.use()
        GLES30.glUniform4f(prog.uniform("uQuadBounds"), 0f, 0f, 1f, 1f)
        GLES30.glUniform4f(prog.uniform("uFrameRect"), frame.u, frame.v, frame.uWidth, frame.vHeight)
        GLES30.glUniform2f(prog.uniform("uCropScale"), cropX, cropY)
        GLES30.glUniform2f(prog.uniform("uPanOffset"), m.panX, m.panY)
        GLES30.glUniform1f(prog.uniform("uDim"), m.dimAmount.coerceIn(0f, 0.75f))
        GLES30.glUniform1f(prog.uniform("uVignette"), m.vignetteAmount.coerceIn(0f, 1f))

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textureId)
        GLES30.glUniform1i(prog.uniform("uBgTex"), 0)

        drawFullscreenQuad(qb)
    }

    private fun drawFullscreenQuad(qb: FloatBuffer) {
        qb.position(0)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 16, qb)
        qb.position(2)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 16, qb)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDisableVertexAttribArray(1)
    }

    private fun resolveMediaFile(sourceRef: String, presetDir: File): File? {
        val direct = File(sourceRef)
        if (direct.isAbsolute && direct.exists()) return direct
        val inPreset = File(presetDir, sourceRef)
        if (inPreset.exists()) return inPreset
        val inApp = File(context.filesDir, sourceRef)
        return if (inApp.exists()) inApp else null
    }

    private fun computeCropScale(
        srcW: Int,
        srcH: Int,
        dstW: Int,
        dstH: Int,
        zoom: Float,
    ): Pair<Float, Float> {
        val srcAspect = srcW.coerceAtLeast(1).toFloat() / srcH.coerceAtLeast(1).toFloat()
        val dstAspect = dstW.coerceAtLeast(1).toFloat() / dstH.coerceAtLeast(1).toFloat()
        val z = zoom.coerceIn(1f, 3.5f)
        return if (srcAspect > dstAspect) {
            (dstAspect / srcAspect) / z to (1f / z)
        } else {
            (1f / z) to (srcAspect / dstAspect) / z
        }
    }

    private fun computeCoverQuadHalfExtents(
        srcW: Int,
        srcH: Int,
        dstW: Int,
        dstH: Int,
    ): Pair<Float, Float> {
        val srcAspect = srcW.coerceAtLeast(1).toFloat() / srcH.coerceAtLeast(1).toFloat()
        val dstAspect = dstW.coerceAtLeast(1).toFloat() / dstH.coerceAtLeast(1).toFloat()
        return if (srcAspect > dstAspect) {
            (srcAspect / dstAspect) to 1f
        } else {
            1f to (dstAspect / srcAspect)
        }
    }

    fun releaseGl() {
        videoSource.release()
        gifSource.release()
        spriteBatcher.releaseAll()
        videoProgram?.release()
        videoProgram = null
        bitmapBgProgram?.release()
        bitmapBgProgram = null
        spriteProgram?.release()
        spriteProgram = null
    }

    companion object {
        private val FULL_FRAME = NormalizedFrame(0f, 0f, 1f, 1f, 1000)
    }
}
