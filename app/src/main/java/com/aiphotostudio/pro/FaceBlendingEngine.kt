package com.aiphotostudio.pro

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import kotlin.math.min

/**
 * Composites a restored 512x512 aligned face back into the original photo.
 *
 * The alignment matrix must be the source-to-aligned matrix returned by
 * FaceAlignmentEngine. A feathered alpha mask softens the crop boundary.
 * This stage does not run a restoration model.
 */
object FaceBlendingEngine {
    private const val EDGE_FEATHER_PX = 36f

    fun blend(
        original: Bitmap,
        restoredAlignedFace: Bitmap,
        sourceToAligned: Matrix
    ): Bitmap {
        require(restoredAlignedFace.width == FaceAlignmentEngine.FACE_SIZE)
        require(restoredAlignedFace.height == FaceAlignmentEngine.FACE_SIZE)

        val inverse = Matrix()
        require(sourceToAligned.invert(inverse)) { "Face alignment matrix is not invertible" }

        val width = original.width
        val height = original.height
        val warpedFace = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val warpedMask = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)

        val faceMask = createFeatherMask(
            FaceAlignmentEngine.FACE_SIZE,
            FaceAlignmentEngine.FACE_SIZE,
            EDGE_FEATHER_PX
        )

        try {
            Canvas(warpedFace).drawBitmap(
                restoredAlignedFace,
                inverse,
                Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            )
            Canvas(warpedMask).drawBitmap(
                faceMask,
                inverse,
                Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            )

            val basePixels = IntArray(width * height)
            val facePixels = IntArray(width * height)
            val maskPixels = IntArray(width * height)
            original.getPixels(basePixels, 0, width, 0, 0, width, height)
            warpedFace.getPixels(facePixels, 0, width, 0, 0, width, height)
            warpedMask.getPixels(maskPixels, 0, width, 0, 0, width, height)

            for (i in basePixels.indices) {
                val alpha = Color.alpha(maskPixels[i]) / 255f
                if (alpha <= 0f) continue
                val base = basePixels[i]
                val face = facePixels[i]
                val inv = 1f - alpha
                val a = (Color.alpha(base) * inv + Color.alpha(face) * alpha).toInt()
                val r = (Color.red(base) * inv + Color.red(face) * alpha).toInt()
                val g = (Color.green(base) * inv + Color.green(face) * alpha).toInt()
                val b = (Color.blue(base) * inv + Color.blue(face) * alpha).toInt()
                basePixels[i] = Color.argb(a, r, g, b)
            }

            return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
                it.setPixels(basePixels, 0, width, 0, 0, width, height)
            }
        } finally {
            faceMask.recycle()
            warpedFace.recycle()
            warpedMask.recycle()
        }
    }

    private fun createFeatherMask(width: Int, height: Int, feather: Float): Bitmap {
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val edgeDistance = min(
                    min(x.toFloat(), (width - 1 - x).toFloat()),
                    min(y.toFloat(), (height - 1 - y).toFloat())
                )
                val alpha = (edgeDistance / feather).coerceIn(0f, 1f)
                val value = (alpha * 255f).toInt()
                pixels[y * width + x] = Color.argb(value, 255, 255, 255)
            }
        }
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
            it.setPixels(pixels, 0, width, 0, 0, width, height)
        }
    }
}
