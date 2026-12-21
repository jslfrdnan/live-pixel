package com.livepixel.app.pixelfx

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Drawable
import java.io.File
import java.io.FileOutputStream

data class InstalledAppInfo(
    val packageName: String,
    val label: String,
    val icon: Drawable,
)

/**
 * Converts any installed Android app icon into a crisp 24x24 pixel-art PNG
 * with color quantization and a clean dark pixel outline so it matches pixelfx sprites.
 */
object AppIconPixelator {

    fun queryLaunchableApps(context: Context): List<InstalledAppInfo> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val activities = pm.queryIntentActivities(intent, 0)
        return activities
            .mapNotNull { info ->
                val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                if (pkg == context.packageName) return@mapNotNull null
                InstalledAppInfo(
                    packageName = pkg,
                    label = info.loadLabel(pm).toString(),
                    icon = info.loadIcon(pm),
                )
            }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }

    fun pixelateDrawable(
        drawable: Drawable,
        gridSize: Int = 24,
        quantizeLevels: Int = 6,
        addOutline: Boolean = true,
    ): Bitmap {
        val innerSize = if (addOutline) (gridSize - 2).coerceAtLeast(8) else gridSize
        val raw = Bitmap.createBitmap(innerSize, innerSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(raw)
        drawable.setBounds(0, 0, innerSize, innerSize)
        drawable.draw(canvas)

        val out = Bitmap.createBitmap(gridSize, gridSize, Bitmap.Config.ARGB_8888)
        val offset = if (addOutline) 1 else 0
        val step = 255f / (quantizeLevels - 1).coerceAtLeast(1)

        // Quantize and copy pixels into centered inner grid
        for (y in 0 until innerSize) {
            for (x in 0 until innerSize) {
                val px = raw.getPixel(x, y)
                val a = Color.alpha(px)
                if (a < 110) {
                    out.setPixel(x + offset, y + offset, Color.TRANSPARENT)
                } else {
                    val r = (Math.round(Color.red(px) / step) * step).toInt().coerceIn(0, 255)
                    val g = (Math.round(Color.green(px) / step) * step).toInt().coerceIn(0, 255)
                    val b = (Math.round(Color.blue(px) / step) * step).toInt().coerceIn(0, 255)
                    out.setPixel(x + offset, y + offset, Color.argb(255, r, g, b))
                }
            }
        }
        raw.recycle()

        if (addOutline) {
            val outlineColor = Color.argb(235, 18, 16, 28)
            val outlineCoords = mutableListOf<Pair<Int, Int>>()
            for (y in 0 until gridSize) {
                for (x in 0 until gridSize) {
                    if (Color.alpha(out.getPixel(x, y)) != 0) continue
                    val hasNeighbor =
                        (x > 0 && Color.alpha(out.getPixel(x - 1, y)) > 0) ||
                            (x + 1 < gridSize && Color.alpha(out.getPixel(x + 1, y)) > 0) ||
                            (y > 0 && Color.alpha(out.getPixel(x, y - 1)) > 0) ||
                            (y + 1 < gridSize && Color.alpha(out.getPixel(x, y + 1)) > 0)
                    if (hasNeighbor) outlineCoords += x to y
                }
            }
            for ((x, y) in outlineCoords) {
                out.setPixel(x, y, outlineColor)
            }
        }
        return out
    }

    fun exportPixelatedAppIcon(context: Context, packageName: String, destFile: File): File? = runCatching {
        val drawable = context.packageManager.getApplicationIcon(packageName)
        val bmp = pixelateDrawable(drawable)
        destFile.parentFile?.mkdirs()
        FileOutputStream(destFile).use { fos ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
        }
        bmp.recycle()
        destFile
    }.getOrNull()
}
