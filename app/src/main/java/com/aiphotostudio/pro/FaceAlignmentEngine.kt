package com.aiphotostudio.pro

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PointF
import com.google.mlkit.vision.face.FaceLandmark
import kotlin.math.hypot

/**
 * Landmark-based 512x512 face crop preparation.
 * This is alignment/preprocessing only; it does not restore image details.
 */
object FaceAlignmentEngine {
    const val FACE_SIZE = 512

    private val targetLeftEye = PointF(192.98138f, 239.94708f)
    private val targetRightEye = PointF(318.90277f, 240.1936f)
    private val targetMouth = PointF(257.1751f, 371.28027f)

    data class AlignedFace(
        val bitmap: Bitmap,
        /** Transform from original photo coordinates into the aligned crop. */
        val sourceToAligned: Matrix
    )

    fun align(source: Bitmap, face: FaceDetectionEngine.DetectedFace): AlignedFace? {
        val leftEye = face.landmarks[FaceLandmark.LEFT_EYE] ?: return null
        val rightEye = face.landmarks[FaceLandmark.RIGHT_EYE] ?: return null
        val mouthLeft = face.landmarks[FaceLandmark.MOUTH_LEFT] ?: return null
        val mouthRight = face.landmarks[FaceLandmark.MOUTH_RIGHT] ?: return null
        val mouth = PointF(
            (mouthLeft.x + mouthRight.x) * 0.5f,
            (mouthLeft.y + mouthRight.y) * 0.5f
        )

        val eyeDistance = hypot(
            (rightEye.x - leftEye.x).toDouble(),
            (rightEye.y - leftEye.y).toDouble()
        )
        if (eyeDistance < 2.0 || mouth.y <= maxOf(leftEye.y, rightEye.y)) return null

        val src = floatArrayOf(
            leftEye.x, leftEye.y,
            rightEye.x, rightEye.y,
            mouth.x, mouth.y
        )
        val dst = floatArrayOf(
            targetLeftEye.x, targetLeftEye.y,
            targetRightEye.x, targetRightEye.y,
            targetMouth.x, targetMouth.y
        )
        val transform = Matrix()
        if (!transform.setPolyToPoly(src, 0, dst, 0, 3)) return null

        val aligned = Bitmap.createBitmap(FACE_SIZE, FACE_SIZE, Bitmap.Config.ARGB_8888)
        Canvas(aligned).apply {
            drawColor(Color.rgb(135, 133, 132))
            drawBitmap(
                source,
                transform,
                Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            )
        }
        return AlignedFace(aligned, Matrix(transform))
    }
}
