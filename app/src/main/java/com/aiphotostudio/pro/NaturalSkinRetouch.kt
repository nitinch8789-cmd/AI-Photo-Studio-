package com.aiphotostudio.pro

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max
import kotlin.math.min

/**
 * Local, non-generative skin smoothing. Uses ML Kit face boxes to limit a
 * subtle low-pass blend to the central facial skin area. This is not an AI
 * restoration model and intentionally does not synthesize facial detail.
 */
class NaturalSkinRetouch : AutoCloseable {
    private val detector = FaceDetection.getClient(
        FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
            .build()
    )

    suspend fun apply(input: Bitmap, strength: Int): Bitmap = withContext(Dispatchers.Default) {
        require(strength in 0..100)
        val faces = suspendCancellableCoroutine { continuation ->
            detector.process(InputImage.fromBitmap(input, 0))
                .addOnSuccessListener { if (continuation.isActive) continuation.resume(it) }
                .addOnFailureListener { if (continuation.isActive) continuation.resumeWithException(it) }
        }
        if (faces.isEmpty()) throw IllegalStateException("इस फोटो में कोई चेहरा नहीं मिला।")
        if (strength == 0) return@withContext input.copy(Bitmap.Config.ARGB_8888, true)

        val output = input.copy(Bitmap.Config.ARGB_8888, true)
        try {
            val amount = (strength / 100f) * 0.48f
            for (face in faces) {
                val bounds = Rect(face.boundingBox)
                bounds.left = bounds.left.coerceIn(0, input.width)
                bounds.top = bounds.top.coerceIn(0, input.height)
                bounds.right = bounds.right.coerceIn(0, input.width)
                bounds.bottom = bounds.bottom.coerceIn(0, input.height)
                if (bounds.width() < 12 || bounds.height() < 12) continue

                val cx = bounds.exactCenterX()
                val cy = bounds.exactCenterY()
                val rx = max(1f, bounds.width() * 0.52f)
                val ry = max(1f, bounds.height() * 0.58f)
                val region = Rect(
                    max(0, (cx - rx).toInt()),
                    max(0, (cy - ry).toInt()),
                    min(input.width, (cx + rx).toInt()),
                    min(input.height, (cy + ry).toInt())
                )
                if (region.width() < 3 || region.height() < 3) continue

                val source = IntArray(region.width() * region.height())
                val destination = IntArray(source.size)
                input.getPixels(source, 0, region.width(), region.left, region.top, region.width(), region.height())
                input.getPixels(destination, 0, region.width(), region.left, region.top, region.width(), region.height())

                for (y in 1 until region.height() - 1) {
                    for (x in 1 until region.width() - 1) {
                        val px = region.left + x
                        val py = region.top + y
                        val dx = (px - cx) / rx
                        val dy = (py - cy) / ry
                        val distance = dx * dx + dy * dy
                        if (distance >= 1f) continue

                        val i = y * region.width() + x
                        val n0 = source[i - region.width() - 1]
                        val n1 = source[i - region.width()]
                        val n2 = source[i - region.width() + 1]
                        val n3 = source[i - 1]
                        val original = source[i]
                        val n5 = source[i + 1]
                        val n6 = source[i + region.width() - 1]
                        val n7 = source[i + region.width()]
                        val n8 = source[i + region.width() + 1]
                        var red = 0
                        var green = 0
                        var blue = 0
                        var neighborLum = 0
                        val neighbors = intArrayOf(n0, n1, n2, n3, n5, n6, n7, n8)
                        for (sample in neighbors) {
                            red += (sample shr 16) and 255
                            green += (sample shr 8) and 255
                            blue += sample and 255
                            neighborLum += ((((sample shr 16) and 255) * 3) +
                                (((sample shr 8) and 255) * 6) + (sample and 255)) / 10
                        }
                        val blurred = Color.rgb((red + ((original shr 16) and 255)) / 9,
                            (green + ((original shr 8) and 255)) / 9,
                            (blue + (original and 255)) / 9)
                        // Preserve high-contrast facial details without allocating per-pixel collections.
                        val centerLum = (((original shr 16) and 255) * 3 +
                            ((original shr 8) and 255) * 6 + (original and 255)) / 10
                        val edgeLum = neighborLum / 8
                        val edgePreserve = (1f - kotlin.math.abs(centerLum - edgeLum) / 72f).coerceIn(0.18f, 1f)
                        val feather = ((1f - distance) / 0.22f).coerceIn(0f, 1f)
                        val alpha = amount * edgePreserve * feather
                        val inv = 1f - alpha
                        val r = ((((blurred shr 16) and 255) * alpha) + (((original shr 16) and 255) * inv)).toInt()
                        val g = ((((blurred shr 8) and 255) * alpha) + (((original shr 8) and 255) * inv)).toInt()
                        val b = (((blurred and 255) * alpha) + ((original and 255) * inv)).toInt()
                        destination[i] = Color.rgb(r, g, b)
                    }
                }
                output.setPixels(destination, 0, region.width(), region.left, region.top, region.width(), region.height())
            }
            output
        } catch (error: Exception) {
            output.recycle()
            throw error
        }
    }

    override fun close() = detector.close()
}
