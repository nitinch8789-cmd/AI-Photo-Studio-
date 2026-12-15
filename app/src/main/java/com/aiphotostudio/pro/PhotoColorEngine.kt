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
        warmth: Int
    ): Bitmap = withContext(Dispatchers.Default) {
        require(exposure in -100..100 && contrast in -100..100)
        require(saturation in -100..100 && warmth in -100..100)
        val pixels = IntArray(input.width * input.height)
        input.getPixels(pixels, 0, input.width, 0, 0, input.width, input.height)
        val exposureFactor = 2.0.pow(exposure / 100.0 * 1.5).toFloat()
        val contrastFactor = (259f * (contrast + 255f)) / (255f * (259f - contrast))
        val saturationFactor = 1f + saturation / 100f
        val warm = warmth * 0.42f
        for (i in pixels.indices) {
            val color = pixels[i]
            val alpha = (color ushr 24) and 255
            var red = ((color shr 16) and 255) * exposureFactor
            var green = ((color shr 8) and 255) * exposureFactor
            var blue = (color and 255) * exposureFactor
            red = contrastFactor * (red - 128f) + 128f + warm
            green = contrastFactor * (green - 128f) + 128f + warm * 0.08f
            blue = contrastFactor * (blue - 128f) + 128f - warm
            val luma = 0.2126f * red + 0.7152f * green + 0.0722f * blue
            red = luma + (red - luma) * saturationFactor
            green = luma + (green - luma) * saturationFactor
            blue = luma + (blue - luma) * saturationFactor
            val r = red.toInt().coerceIn(0, 255)
            val g = green.toInt().coerceIn(0, 255)
            val b = blue.toInt().coerceIn(0, 255)
            pixels[i] = (alpha shl 24) or (r shl 16) or (g shl 8) or b
        }
        Bitmap.createBitmap(input.width, input.height, Bitmap.Config.ARGB_8888).also {
            it.setPixels(pixels, 0, input.width, 0, 0, input.width, input.height)
        }
    }
}
