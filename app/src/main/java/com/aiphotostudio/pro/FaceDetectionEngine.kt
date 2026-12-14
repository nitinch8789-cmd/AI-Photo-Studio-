package com.aiphotostudio.pro

import android.graphics.Bitmap
import android.graphics.PointF
import android.graphics.Rect
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceContour
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.face.FaceLandmark
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Offline face-detection stage for the v1.7 restoration pipeline.
 *
 * This class only detects faces and returns landmarks/contours. It does not
 * claim to restore faces; alignment, GFPGAN inference and seamless blending
 * are separate pipeline stages.
 */
class FaceDetectionEngine : AutoCloseable {
    data class DetectedFace(
        val bounds: Rect,
        val landmarks: Map<Int, PointF>,
        val contours: Map<Int, List<PointF>>
    )

    private val detector: FaceDetector = FaceDetection.getClient(
        FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .setContourMode(FaceDetectorOptions.CONTOUR_MODE_ALL)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_NONE)
            .setMinFaceSize(0.08f)
            .build()
    )

    suspend fun detect(bitmap: Bitmap): List<DetectedFace> {
        val image = InputImage.fromBitmap(bitmap, 0)
        val faces = suspendCancellableCoroutine<List<Face>> { continuation ->
            detector.process(image)
                .addOnSuccessListener { result ->
                    if (continuation.isActive) continuation.resume(result)
                }
                .addOnFailureListener { error ->
                    if (continuation.isActive) continuation.resumeWithException(error)
                }
        }
        return faces.map { face ->
            val landmarks = listOf(
                FaceLandmark.LEFT_EYE,
                FaceLandmark.RIGHT_EYE,
                FaceLandmark.NOSE_BASE,
                FaceLandmark.MOUTH_LEFT,
                FaceLandmark.MOUTH_RIGHT
            ).mapNotNull { type ->
                face.getLandmark(type)?.let { type to PointF(it.position.x, it.position.y) }
            }.toMap()

            val contourTypes = listOf(
                FaceContour.FACE,
                FaceContour.LEFT_EYEBROW_TOP,
                FaceContour.RIGHT_EYEBROW_TOP,
                FaceContour.LEFT_EYE,
                FaceContour.RIGHT_EYE,
                FaceContour.NOSE_BRIDGE,
                FaceContour.NOSE_BOTTOM,
                FaceContour.UPPER_LIP_TOP,
                FaceContour.LOWER_LIP_BOTTOM
            )
            val contours = contourTypes.mapNotNull { type ->
                face.getContour(type)?.points
                    ?.takeIf { it.isNotEmpty() }
                    ?.map { PointF(it.x, it.y) }
                    ?.let { type to it }
            }.toMap()

            DetectedFace(Rect(face.boundingBox), landmarks, contours)
        }
    }

    override fun close() {
        detector.close()
    }
}
