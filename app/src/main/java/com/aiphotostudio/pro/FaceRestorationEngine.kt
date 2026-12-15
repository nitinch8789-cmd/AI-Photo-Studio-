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
                val box = face.boundingBox
                val side = (max(box.width(), box.height()) * 1.45f).toInt().coerceAtLeast(64)
                val left = (box.centerX() - side / 2).coerceIn(0, input.width - 1)
                val top = (box.centerY() - side / 2).coerceIn(0, input.height - 1)
                val w = min(side, input.width - left)
                val h = min(side, input.height - top)
                if (w >= 32 && h >= 32) {
                    val crop = Bitmap.createBitmap(input, left, top, w, h)
                    val aligned = Bitmap.createScaledBitmap(crop, 512, 512, true)
                    if (aligned !== crop) crop.recycle()
                    val restored = try { infer(aligned) } finally { aligned.recycle() }
                    val scaled = Bitmap.createScaledBitmap(restored, w, h, true)
                    if (scaled !== restored) restored.recycle()
                    try { blend(output, scaled, left, top, w, h) } finally { scaled.recycle() }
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

    private fun blend(target: Bitmap, face: Bitmap, left: Int, top: Int, w: Int, h: Int) {
        val src = IntArray(w * h)
        val dst = IntArray(w * h)
        face.getPixels(src, 0, w, 0, 0, w, h)
        target.getPixels(dst, 0, w, left, top, w, h)
        val feather = max(8f, min(w, h) * 0.14f)
        for (y in 0 until h) for (x in 0 until w) {
            val edge = min(min(x.toFloat(), (w - 1 - x).toFloat()), min(y.toFloat(), (h - 1 - y).toFloat()))
            val alpha = (edge / feather).coerceIn(0f, 1f)
            val i = y * w + x
            val s = src[i]; val d = dst[i]
            val r = ((((s shr 16) and 255) * alpha) + (((d shr 16) and 255) * (1f - alpha))).toInt()
            val g = ((((s shr 8) and 255) * alpha) + (((d shr 8) and 255) * (1f - alpha))).toInt()
            val b = (((s and 255) * alpha) + ((d and 255) * (1f - alpha))).toInt()
            dst[i] = Color.rgb(r, g, b)
        }
        target.setPixels(dst, 0, w, left, top, w, h)
    }

    override fun close() { detector.close(); session.close() }
}
