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
        val output = Bitmap.createBitmap(inferenceInput.width * scale, inferenceInput.height * scale, Bitmap.Config.ARGB_8888)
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
                            val outputValue = result[0].value
                            val ow = w * scale
                            val cropW = (ex - sx) * scale
                            val cropH = (ey - sy) * scale
                            val ox = (sx - px) * scale
                            val oy = (sy - py) * scale
                            val crop = IntArray(cropW * cropH)
                            val outPlane = ow * h * scale
                            when (outputValue) {
                                is OnnxTensor -> {
                                    val buf = outputValue.floatBuffer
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
                                }
                                is Array<*> -> {
                                    @Suppress("UNCHECKED_CAST")
                                    val arr = outputValue as Array<Array<Array<FloatArray>>>
                                    val red = arr[0][0]
                                    val green = arr[0][1]
                                    val blue = arr[0][2]
                                    for (row in 0 until cropH) {
                                        for (col in 0 until cropW) {
                                            val yy = oy + row
                                            val xx = ox + col
                                            val rr = (red[yy][xx].coerceIn(0f, 1f) * 255).roundToInt()
                                            val gg = (green[yy][xx].coerceIn(0f, 1f) * 255).roundToInt()
                                            val bb = (blue[yy][xx].coerceIn(0f, 1f) * 255).roundToInt()
                                            crop[row * cropW + col] = Color.rgb(rr, gg, bb)
                                        }
                                    }
                                }
                                else -> throw IllegalStateException("Unsupported AI model output: ${outputValue?.javaClass}")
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
        } catch (e: Exception) {
            output.recycle()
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
