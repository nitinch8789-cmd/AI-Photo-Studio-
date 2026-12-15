package com.aiphotostudio.pro

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceLandmark
import com.google.mlkit.vision.face.FaceDetectorOptions
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max
import kotlin.math.min

class FaceRestorationEngine(context: Context, private val model: ModelArchitecture = ModelArchitecture.GFPGAN_V1_4) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val session: OrtSession
    private val detector = FaceDetection.getClient(
        FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .build()
    )

    init {
        val options = OrtSession.SessionOptions().apply {
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            setIntraOpNumThreads(max(2, min(4, Runtime.getRuntime().availableProcessors())))
        }
        session = env.createSession(ModelManager.modelFile(context, model).absolutePath, options)
        require(session.inputNames.isNotEmpty() && session.outputNames.isNotEmpty()) { "Invalid ${model.title} model tensors" }
        if (model == ModelArchitecture.RESTORE_FORMER_PLUS_PLUS) {
            require("input" in session.inputNames && "2359" in session.outputNames) {
                "RestoreFormer++ ONNX tensor names do not match the supported model export."
            }
        }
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
                    val alignment = createLandmarkAlignedInput(crop, face, left, top)
                    val aligned = alignment?.first ?: Bitmap.createScaledBitmap(crop, 512, 512, true)
                    crop.recycle()
                    val restored = try { infer(aligned) } finally { aligned.recycle() }
                    val mappedBack = try {
                        alignment?.second?.let { inverse ->
                            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { patch ->
                                Canvas(patch).drawBitmap(restored, inverse, Paint(Paint.FILTER_BITMAP_FLAG))
                            }
                        } ?: Bitmap.createScaledBitmap(restored, w, h, true)
                    } finally { restored.recycle() }
                    try { blend(output, mappedBack, left, top, w, h, box) } finally { mappedBack.recycle() }
                }
                onProgress(((index + 1) * 100) / faces.size)
            }
            output
        } catch (e: Exception) {
            output.recycle()
            throw e
        }
    }

    // Use both eyes and the nose base to apply a stable affine alignment.
    // Three anchors correct rotation, scale, translation and mild shear before
    // GFPGAN inference. Missing/out-of-crop landmarks use the square fallback.
    private fun createLandmarkAlignedInput(
        crop: Bitmap,
        face: com.google.mlkit.vision.face.Face,
        cropLeft: Int,
        cropTop: Int
    ): Pair<Bitmap, Matrix>? {
        val leftEye = face.getLandmark(FaceLandmark.LEFT_EYE)?.position ?: return null
        val rightEye = face.getLandmark(FaceLandmark.RIGHT_EYE)?.position ?: return null
        val nose = face.getLandmark(FaceLandmark.NOSE_BASE)?.position ?: return null

        val source = floatArrayOf(
            leftEye.x - cropLeft, leftEye.y - cropTop,
            rightEye.x - cropLeft, rightEye.y - cropTop,
            nose.x - cropLeft, nose.y - cropTop
        )
        for (i in source.indices step 2) {
            if (source[i] < 0f || source[i] >= crop.width ||
                source[i + 1] < 0f || source[i + 1] >= crop.height
            ) return null
        }
        val eyeDistance = kotlin.math.hypot(
            (source[2] - source[0]).toDouble(),
            (source[3] - source[1]).toDouble()
        )
        if (eyeDistance < 8f) return null

        val destination = floatArrayOf(190f, 210f, 322f, 210f, 256f, 305f)
        val transform = Matrix()
        if (!transform.setPolyToPoly(source, 0, destination, 0, 3)) return null
        val inverse = Matrix()
        if (!transform.invert(inverse)) return null

        val aligned = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        Canvas(aligned).drawBitmap(crop, transform, Paint(Paint.FILTER_BITMAP_FLAG))
        return aligned to inverse
    }

    private fun infer(bitmap: Bitmap): Bitmap {
        val px = IntArray(512 * 512)
        bitmap.getPixels(px, 0, 512, 0, 0, 512, 512)
        val plane = px.size
        val fb = ByteBuffer.allocateDirect(plane * 3 * Float.SIZE_BYTES).order(ByteOrder.nativeOrder()).asFloatBuffer()
        for (i in px.indices) {
            val c = px[i]
            fb.put(i, (((c shr 16) and 255) / 127.5f) - 1f)
            fb.put(plane + i, (((c shr 8) and 255) / 127.5f) - 1f)
            fb.put(2 * plane + i, ((c and 255) / 127.5f) - 1f)
        }
        fb.rewind()
        val tensor = OnnxTensor.createTensor(env, fb, longArrayOf(1, 3, 512, 512))
        tensor.use {
            val outputs = if (model == ModelArchitecture.RESTORE_FORMER_PLUS_PLUS) {
                setOf("2359")
            } else {
                null
            }
            val runResult = if (outputs == null) {
                session.run(mapOf(session.inputNames.first() to it))
            } else {
                session.run(mapOf("input" to it), outputs)
            }
            runResult.use { result ->
                val outTensor = result[0] as? OnnxTensor
                    ?: throw IllegalStateException("Unsupported ${model.title} output type: ${result[0].javaClass.simpleName}")
                val expectedShape = longArrayOf(1, 3, 512, 512)
                val actualShape = outTensor.info.shape
                check(actualShape.contentEquals(expectedShape)) {
                    "${model.title} output shape mismatch: expected ${expectedShape.contentToString()}, got ${actualShape.contentToString()}"
                }
                val out = outTensor.floatBuffer
                check(out.remaining() >= plane * 3) {
                    "${model.title} output buffer is incomplete: expected ${plane * 3} floats, got ${out.remaining()}"
                }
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
        val feather = 0.24f
        // Stronger central restoration, feathered only at the oval boundary.

        for (y in 0 until h) {
            val dy = (y - centerY) / radiusY
            for (x in 0 until w) {
                val dx = (x - centerX) / radiusX
                val distance = kotlin.math.sqrt(dx * dx + dy * dy)
                val alpha = ((1f - distance) / feather).coerceIn(0f, 1f) * 0.92f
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
