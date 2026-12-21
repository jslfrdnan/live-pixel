package com.livepixel.app.render

import android.content.Context
import android.opengl.GLES30
import com.livepixel.app.data.IconSourceKind
import com.livepixel.app.pixelfx.LoadedSpriteSheet
import com.livepixel.app.pixelfx.NormalizedFrame
import com.livepixel.app.pixelfx.ParsedSpriteSheet
import com.livepixel.app.pixelfx.SpriteSheetCatalog
import java.io.File

data class GpuSpriteAtlas(
    val textureId: Int,
    val sheet: ParsedSpriteSheet,
) {
    fun frameAt(elapsedMs: Long): NormalizedFrame? {
        val idx = sheet.frameIndexAt(elapsedMs)
        return if (idx in sheet.frames.indices) sheet.frames[idx] else null
    }
}

/**
 * Caches GPU textures (all bound with GL_NEAREST for crisp pixel edges) for pixelfx
 * backgrounds, ambient weather overlays, interactive pixel icons, and tap bursts.
 */
class PixelSpriteBatcher(
    private val context: Context,
    private val catalog: SpriteSheetCatalog,
) {
    private val cache = LinkedHashMap<String, GpuSpriteAtlas>()

    fun getOrLoadAsset(effectId: String, role: String): GpuSpriteAtlas? {
        val key = "asset:$role:$effectId"
        cache[key]?.let { return it }

        val entry = catalog.findById(effectId, role = role) ?: return null
        val loaded = catalog.loadFromAsset(entry) ?: return null
        return uploadAndCache(key, loaded)
    }

    fun getOrLoadIcon(
        sourceKind: IconSourceKind,
        spriteRef: String,
        presetDir: File?,
    ): GpuSpriteAtlas? {
        return when (sourceKind) {
            IconSourceKind.PIXELFX_SPRITE -> getOrLoadAsset(spriteRef, role = "icons")
            IconSourceKind.PIXELATED_APP_ICON,
            IconSourceKind.CUSTOM_IMAGE -> {
                val file = resolveSpriteFile(spriteRef, presetDir) ?: return null
                val key = "file:${file.absolutePath}:${file.lastModified()}"
                cache[key]?.let { return it }

                // Support custom pixelfx PNG+JSON pairs as well as standalone PNG sprites
                val jsonSibling = File(file.parentFile, "${file.nameWithoutExtension}.json")
                val loaded = if (jsonSibling.exists()) {
                    catalog.loadFromFilePair(file, jsonSibling, id = file.nameWithoutExtension)
                } else {
                    catalog.loadSingleSpriteBitmap(file)
                } ?: return null
                uploadAndCache(key, loaded)
            }
        }
    }

    private fun resolveSpriteFile(spriteRef: String, presetDir: File?): File? {
        val direct = File(spriteRef)
        if (direct.isAbsolute && direct.exists()) return direct
        if (presetDir != null) {
            val inside = File(presetDir, spriteRef)
            if (inside.exists()) return inside
        }
        val appLocal = File(context.filesDir, spriteRef)
        return if (appLocal.exists()) appLocal else null
    }

    private fun uploadAndCache(key: String, loaded: LoadedSpriteSheet): GpuSpriteAtlas {
        val texId = ShaderProgram.uploadBitmapTexture(loaded.bitmap, nearest = true)
        loaded.bitmap.recycle()
        val atlas = GpuSpriteAtlas(textureId = texId, sheet = loaded.parsed)
        cache[key] = atlas
        return atlas
    }

    fun drawQuad(
        program: ShaderProgram,
        quadBuffer: java.nio.FloatBuffer,
        textureId: Int,
        frame: NormalizedFrame,
        centerX: Float,
        centerY: Float,
        halfW: Float,
        halfH: Float,
        opacity: Float,
        flash: Float = 0f,
    ) {
        program.use()
        GLES30.glUniform4f(program.uniform("uQuadBounds"), centerX, centerY, halfW, halfH)
        GLES30.glUniform4f(program.uniform("uFrameRect"), frame.u, frame.v, frame.uWidth, frame.vHeight)
        GLES30.glUniform1f(program.uniform("uOpacity"), opacity)
        GLES30.glUniform1f(program.uniform("uFlash"), flash)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textureId)
        GLES30.glUniform1i(program.uniform("uSheetTex"), 0)

        quadBuffer.position(0)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 16, quadBuffer)
        quadBuffer.position(2)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 16, quadBuffer)

        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)

        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDisableVertexAttribArray(1)
    }

    fun resetForNewContext() {
        // Old EGL context already freed its texture handles; clear cache so textures re-upload cleanly
        cache.clear()
    }

    fun releaseAll() {
        for (atlas in cache.values) {
            ShaderProgram.deleteTexture(atlas.textureId)
        }
        cache.clear()
    }
}
