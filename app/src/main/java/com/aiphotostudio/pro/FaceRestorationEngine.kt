package com.aiphotostudio.pro

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext
import java.nio.FloatBuffer
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max
import kotlin.math.min

class FaceRestorationEngine(context: Context) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val session: OrtSession
    private val detector = FaceDetection.getClient(
        FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
            .build()
    )

    init {
        val options = OrtSession.SessionOptions().apply {
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            setIntraOpNumThreads(max(2, min(4, Runtime.getRuntime().availableProcessors())))
        }
        session = env.createSession(ModelManager.modelFile(context, ModelArchitecture.GFPGAN_V1_4).absolutePath, options)
        require(session.inputNames.isNotEmpty() && session.outputNames.isNotEmpty()) { "Invalid GFPGAN model tensors" }
    }

    suspend fun restore(input: Bitmap, onProgress: (Int) -> Unit): Bitmap = withContext(Dispatchers.Default) {
        val faces = suspendCancellableCoroutine { c ->
            detector.process(InputImage.fromBitmap(input, 0))
                .addOnSuccessListener { if (c.isActive) c.resume(it) }
                .addOnFailureListener { if (c.isActive) c.resumeWithException(it) }
        }
        if (faces.isEmpty()) throw IllegalStateException("इस फोटो में कोई चेहरा नहीं मिला।")
        val output = input.copy(Bitmap.Config.ARGB_8888, true)
        try {
            faces.forEachIndexed { index, face ->
                coroutineContext.ensureActive()
                val box = face.boundingBox
                // Keep the model input square even when a face is close to an
                // image edge. The previous clipped crop could become rectangular
                // and then stretch the face when resized to 512x512.
                val side = (max(box.width(), box.height()) * 1.45f)
                    .toInt()
                    .coerceAtLeast(64)
                    .coerceAtMost(min(input.width, input.height))
                val left = (box.centerX() - side / 2).coerceIn(0, input.width - side)
                val top = (box.centerY() - side / 2).coerceIn(0, input.height - side)
                val w = side
                val h = side
                if (w >= 32 && h >= 32) {
                    val crop = Bitmap.createBitmap(input, left, top, w, h)
                    val aligned = Bitmap.createScaledBitmap(crop, 512, 512, true)
                    if (aligned !== crop) crop.recycle()
                    val restored = try { infer(aligned) } finally { aligned.recycle() }
                    val scaled = Bitmap.createScaledBitmap(restored, w, h, true)
                    if (scaled !== restored) restored.recycle()
                    try { blend(output, scaled, left, top, w, h, box) } finally { scaled.recycle() }
                }
                onProgress(((index + 1) * 100) / faces.size)
            }
            output
        } catch (e: Exception) {
            output.recycle()
            throw e
        }
    }

    private fun infer(bitmap: Bitmap): Bitmap {
        val px = IntArray(512 * 512)
        bitmap.getPixels(px, 0, 512, 0, 0, 512, 512)
        val plane = px.size
        val fb = FloatBuffer.allocate(plane * 3)
        for (i in px.indices) {
            val c = px[i]
            fb.put(i, (((c shr 16) and 255) / 127.5f) - 1f)
            fb.put(plane + i, (((c shr 8) and 255) / 127.5f) - 1f)
            fb.put(2 * plane + i, ((c and 255) / 127.5f) - 1f)
        }
        fb.rewind()
        val tensor = OnnxTensor.createTensor(env, fb, longArrayOf(1, 3, 512, 512))
        tensor.use {
            session.run(mapOf(session.inputNames.first() to it)).use { result ->
                val outTensor = result[0] as? OnnxTensor
                    ?: throw IllegalStateException("Unsupported GFPGAN output type: ${result[0].javaClass.simpleName}")
                val out = outTensor.floatBuffer
                val pixels = IntArray(plane)
                for (i in 0 until plane) {
                    val r = ((out.get(i).coerceIn(-1f, 1f) + 1f) * 127.5f).toInt()
                    val g = ((out.get(plane + i).coerceIn(-1f, 1f) + 1f) * 127.5f).toInt()
                    val b = ((out.get(2 * plane + i).coerceIn(-1f, 1f) + 1f) * 127.5f).toInt()
                    pixels[i] = Color.rgb(r, g, b)
                }
                return Bitmap.createBitmap(pixels, 512, 512, Bitmap.Config.ARGB_8888)
            }
        }
    }

    // Blend only the detected face region with a soft elliptical feather.
    // This avoids replacing the surrounding hair, ears and background with a
    // rectangular model crop, producing a more natural transition.
    private fun blend(
        target: Bitmap,
        face: Bitmap,
        left: Int,
        top: Int,
        w: Int,
        h: Int,
        faceBox: android.graphics.Rect
    ) {
        val src = IntArray(w * h)
        val dst = IntArray(w * h)
        face.getPixels(src, 0, w, 0, 0, w, h)
        target.getPixels(dst, 0, w, left, top, w, h)

        val centerX = faceBox.exactCenterX() - left
        val centerY = faceBox.exactCenterY() - top
        val radiusX = max(1f, faceBox.width() * 0.78f)
        val radiusY = max(1f, faceBox.height() * 0.92f)
        val feather = 0.28f
        // Keep some original pixels to retain natural skin texture and identity.

        for (y in 0 until h) {
            val dy = (y - centerY) / radiusY
            for (x in 0 until w) {
                val dx = (x - centerX) / radiusX
                val distance = kotlin.math.sqrt(dx * dx + dy * dy)
                val alpha = ((1f - distance) / feather).coerceIn(0f, 1f) * 0.78f
                if (alpha <= 0f) continue
                val i = y * w + x
                val source = src[i]
                val original = dst[i]
                val inverse = 1f - alpha
                val r = ((((source shr 16) and 255) * alpha) + (((original shr 16) and 255) * inverse)).toInt()
                val g = ((((source shr 8) and 255) * alpha) + (((original shr 8) and 255) * inverse)).toInt()
                val b = (((source and 255) * alpha) + ((original and 255) * inverse)).toInt()
                dst[i] = Color.rgb(r, g, b)
            }
        }
        target.setPixels(dst, 0, w, left, top, w, h)
    }

    override fun close() { detector.close(); session.close() }
}
