package com.aiphotostudio.pro

import android.graphics.Bitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.pow

/**
 * Deterministic, on-device Lightroom-style global color adjustments.
 * Sliders are applied to the original image to avoid cumulative degradation.
 */
object PhotoColorEngine {
    suspend fun apply(
        input: Bitmap,
        exposure: Int,
        contrast: Int,
        saturation: Int,
        warmth: Int,
        highlights: Int = 0,
        shadows: Int = 0,
        clarity: Int = 0,
        vignette: Int = 0
    ): Bitmap = withContext(Dispatchers.Default) {
        require(listOf(exposure, contrast, saturation, warmth, highlights, shadows, clarity, vignette).all { it in -100..100 })
        val width = input.width
        val height = input.height
        val pixels = IntArray(width * height)
        input.getPixels(pixels, 0, width, 0, 0, width, height)
        val exposureFactor = 2.0.pow(exposure / 100.0 * 1.5).toFloat()
        val contrastFactor = (259f * (contrast + 255f)) / (255f * (259f - contrast))
        val saturationFactor = 1f + saturation / 100f
        val warm = warmth * 0.42f
        val highlightAmount = highlights / 100f * 0.65f
        val shadowAmount = shadows / 100f * 0.65f
        val clarityAmount = clarity / 100f * 0.8f
        val vignetteAmount = vignette / 100f * 0.85f
        for (y in 0 until height) {
            for (x in 0 until width) {
                val i = y * width + x
                val color = pixels[i]
                val alpha = (color ushr 24) and 255
                var red = ((color shr 16) and 255) * exposureFactor
                var green = ((color shr 8) and 255) * exposureFactor
                var blue = (color and 255) * exposureFactor
                red = contrastFactor * (red - 128f) + 128f + warm
                green = contrastFactor * (green - 128f) + 128f + warm * 0.08f
                blue = contrastFactor * (blue - 128f) + 128f - warm
                var luma = (0.2126f * red + 0.7152f * green + 0.0722f * blue).coerceIn(0f, 255f)

                // Smooth tonal masks protect midtones while adjusting highlights and shadows.
                val hiMask = ((luma - 96f) / 159f).coerceIn(0f, 1f)
                val hiWeight = hiMask * hiMask * (3f - 2f * hiMask)
                val loMask = ((160f - luma) / 160f).coerceIn(0f, 1f)
                val loWeight = loMask * loMask * (3f - 2f * loMask)
                val toneShift = hiWeight * highlightAmount * 90f + loWeight * shadowAmount * 90f
                red += toneShift
                green += toneShift
                blue += toneShift

                if (clarityAmount != 0f && x in 1 until width - 1 && y in 1 until height - 1) {
                    var sum = 0f
                    for (dy in -1..1) for (dx in -1..1) {
                        val p = pixels[(y + dy) * width + x + dx]
                        sum += 0.2126f * ((p shr 16) and 255) +
                            0.7152f * ((p shr 8) and 255) + 0.0722f * (p and 255)
                    }
                    val localDetail = luma - sum / 9f
                    val detail = localDetail * clarityAmount
                    red += detail
                    green += detail
                    blue += detail
                }

                luma = (0.2126f * red + 0.7152f * green + 0.0722f * blue)
                red = luma + (red - luma) * saturationFactor
                green = luma + (green - luma) * saturationFactor
                blue = luma + (blue - luma) * saturationFactor

                if (vignetteAmount != 0f) {
                    val nx = (x - width / 2f) / (width / 2f).coerceAtLeast(1f)
                    val ny = (y - height / 2f) / (height / 2f).coerceAtLeast(1f)
                    val radius = (nx * nx + ny * ny).coerceAtMost(2f) / 2f
                    val falloff = (radius * radius).coerceIn(0f, 1f)
                    val factor = 1f - vignetteAmount * falloff
                    red *= factor
                    green *= factor
                    blue *= factor
                }

                val r = red.toInt().coerceIn(0, 255)
                val g = green.toInt().coerceIn(0, 255)
                val b = blue.toInt().coerceIn(0, 255)
                pixels[i] = (alpha shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
            it.setPixels(pixels, 0, width, 0, 0, width, height)
        }
    }
}
