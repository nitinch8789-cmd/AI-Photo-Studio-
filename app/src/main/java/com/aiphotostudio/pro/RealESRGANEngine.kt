package com.aiphotostudio.pro

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class RealESRGANEngine(context: Context) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val session: OrtSession

    init {
        val options = OrtSession.SessionOptions().apply {
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            setIntraOpNumThreads(max(2, min(4, Runtime.getRuntime().availableProcessors())))
            // Keep inference on the optimized CPU execution path. NNAPI can add\n            // fallback and synchronization overhead on devices where this graph\n            // is not fully supported.
        }
        session = env.createSession(ModelManager.modelFile(context, ModelArchitecture.REAL_ESRGAN_X4PLUS).absolutePath, options)
    }

    suspend fun upscale(input: Bitmap, outputScale: Int = 4, onProgress: (Int) -> Unit): Bitmap {
        require(outputScale == 2 || outputScale == 4) { "Output scale must be 2× or 4×" }
        // The bundled network is x4. For 2x output, feed it a half-resolution
        // image to reduce inference pixels to about one quarter.
        val inferenceInput = if (outputScale == 2) {
            Bitmap.createScaledBitmap(input, max(1, input.width / 2), max(1, input.height / 2), true)
        } else input
        val scale = 4
        val outputWidth = inferenceInput.width.toLong() * scale
        val outputHeight = inferenceInput.height.toLong() * scale
        val outputBytes = outputWidth * outputHeight * 4L
        val runtime = Runtime.getRuntime()
        val availableHeap = runtime.maxMemory() - (runtime.totalMemory() - runtime.freeMemory())
        val safetyReserve = 32L * 1024L * 1024L
        if (outputBytes + safetyReserve > availableHeap) {
            throw IllegalStateException(
                "इस फोटो का ${outputWidth}×${outputHeight} आउटपुट बनाने के लिए पर्याप्त मेमोरी नहीं है। Quick AI 2× चुनें या छोटी फोटो इस्तेमाल करें।"
            )
        }
        val output = try {
            Bitmap.createBitmap(outputWidth.toInt(), outputHeight.toInt(), Bitmap.Config.ARGB_8888)
        } catch (e: OutOfMemoryError) {
            throw IllegalStateException("आउटपुट इमेज के लिए मेमोरी उपलब्ध नहीं है। Quick AI 2× चुनें।", e)
        }
        val tileSize = 320
        val pad = 16
        val tilesX = ceil(inferenceInput.width.toDouble() / tileSize).toInt()
        val tilesY = ceil(inferenceInput.height.toDouble() / tileSize).toInt()
        val total = tilesX * tilesY
        var done = 0
        var lastReportedPercent = -1

        try {
            for (ty in 0 until tilesY) {
                for (tx in 0 until tilesX) {
                    coroutineContext.ensureActive()
                    val sx = tx * tileSize
                    val sy = ty * tileSize
                    val ex = min(sx + tileSize, inferenceInput.width)
                    val ey = min(sy + tileSize, inferenceInput.height)
                    val px = max(0, sx - pad)
                    val py = max(0, sy - pad)
                    val qx = min(inferenceInput.width, ex + pad)
                    val qy = min(inferenceInput.height, ey + pad)
                    val w = qx - px
                    val h = qy - py
                    val pixels = IntArray(w * h)
                    inferenceInput.getPixels(pixels, 0, w, px, py, w, h)
                    val plane = w * h
                    val fb = ByteBuffer.allocateDirect(3 * plane * Float.SIZE_BYTES).order(ByteOrder.nativeOrder()).asFloatBuffer()
                    for (i in 0 until plane) {
                        val c = pixels[i]
                        fb.put(i, ((c shr 16) and 255) / 255f)
                        fb.put(plane + i, ((c shr 8) and 255) / 255f)
                        fb.put(2 * plane + i, (c and 255) / 255f)
                    }
                    fb.rewind()
                    val tensor = OnnxTensor.createTensor(env, fb, longArrayOf(1, 3, h.toLong(), w.toLong()))
                    tensor.use {
                        val results = session.run(mapOf("input" to it))
                        results.use { result ->
                            val outputTensor = result[0] as? OnnxTensor
                                ?: throw IllegalStateException("Unsupported AI model output tensor")
                            val expectedShape = longArrayOf(1, 3, (h * scale).toLong(), (w * scale).toLong())
                            val actualShape = outputTensor.info.shape
                            check(actualShape.contentEquals(expectedShape)) {
                                "Real-ESRGAN output shape mismatch: expected ${expectedShape.contentToString()}, got ${actualShape.contentToString()}"
                            }
                            val buf = outputTensor.floatBuffer
                            val requiredFloats = 3 * w * h * scale * scale
                            check(buf.remaining() >= requiredFloats) {
                                "Real-ESRGAN output buffer is incomplete: expected $requiredFloats floats, got ${buf.remaining()}"
                            }
                            val ow = w * scale
                            val cropW = (ex - sx) * scale
                            val cropH = (ey - sy) * scale
                            val ox = (sx - px) * scale
                            val oy = (sy - py) * scale
                            val crop = IntArray(cropW * cropH)
                            val outPlane = ow * h * scale
                            for (row in 0 until cropH) {
                                val srcRow = oy + row
                                for (col in 0 until cropW) {
                                    val idx = srcRow * ow + ox + col
                                    val rr = (buf.get(idx).coerceIn(0f, 1f) * 255).roundToInt()
                                    val gg = (buf.get(outPlane + idx).coerceIn(0f, 1f) * 255).roundToInt()
                                    val bb = (buf.get(2 * outPlane + idx).coerceIn(0f, 1f) * 255).roundToInt()
                                    crop[row * cropW + col] = Color.rgb(rr, gg, bb)
                                }
                            }
                            output.setPixels(crop, 0, cropW, sx * scale, sy * scale, cropW, cropH)
                        }
                    }
                    done++
                    val percent = (done * 100) / total
                    if (percent != lastReportedPercent) {
                        lastReportedPercent = percent
                        onProgress(percent)
                    }
                }
            }
            return output
        } catch (e: OutOfMemoryError) {
            if (!output.isRecycled) output.recycle()
            throw IllegalStateException("AI Upscale के दौरान मेमोरी कम पड़ गई। Quick AI 2× चुनें या छोटी फोटो इस्तेमाल करें।", e)
        } catch (e: Exception) {
            if (!output.isRecycled) output.recycle()
            throw e
        } finally {
            if (inferenceInput !== input && !inferenceInput.isRecycled) inferenceInput.recycle()
        }
    }

    override fun close() {
        session.close()
        // OrtEnvironment is a process-wide singleton; keep it alive for subsequent enhancements.
    }
}
