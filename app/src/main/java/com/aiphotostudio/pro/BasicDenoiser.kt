package com.aiphotostudio.pro

import android.graphics.Bitmap

/**
 * Lightweight, non-AI 3x3 median denoiser.
 * Intended for mild salt-and-pepper noise; it is not a neural denoising model.
 */
object BasicDenoiser {
    fun apply(source: Bitmap): Bitmap {
        val width = source.width
        val height = source.height
        val input = IntArray(width * height)
        source.getPixels(input, 0, width, 0, 0, width, height)
        val output = input.copyOf()
        val r = IntArray(9)
        val g = IntArray(9)
        val b = IntArray(9)
        for (y in 1 until height - 1) {
            for (x in 1 until width - 1) {
                var n = 0
                for (dy in -1..1) for (dx in -1..1) {
                    val color = input[(y + dy) * width + x + dx]
                    r[n] = (color shr 16) and 255
                    g[n] = (color shr 8) and 255
                    b[n] = color and 255
                    n++
                }
                r.sort(); g.sort(); b.sort()
                val index = y * width + x
                output[index] = (input[index] and -0x1000000) or
                    (r[4] shl 16) or (g[4] shl 8) or b[4]
            }
        }
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
            it.setPixels(output, 0, width, 0, 0, width, height)
        }
    }
}
