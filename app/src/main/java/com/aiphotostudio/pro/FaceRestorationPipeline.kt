package com.aiphotostudio.pro

import android.graphics.Bitmap

/**
 * Orchestrates the local face-restoration stages.
 *
 * The caller supplies the actual restoration model function. No GFPGAN model is
 * bundled or invoked by this class yet; passing a model callback is required.
 */
class FaceRestorationPipeline(
    private val detector: FaceDetectionEngine,
    private val restoreAlignedFace: suspend (Bitmap) -> Bitmap
) {
    data class Result(
        val bitmap: Bitmap,
        val detectedFaces: Int,
        val restoredFaces: Int
    )

    suspend fun process(source: Bitmap): Result {
        val faces = detector.detect(source)
        if (faces.isEmpty()) return Result(source.copy(source.config ?: Bitmap.Config.ARGB_8888, true), 0, 0)

        var output = source.copy(source.config ?: Bitmap.Config.ARGB_8888, true)
        var restoredCount = 0

        for (face in faces) {
            val aligned = FaceAlignmentEngine.align(source, face) ?: continue
            var restored: Bitmap? = null
            try {
                restored = restoreAlignedFace(aligned.bitmap)
                val next = FaceBlendingEngine.blend(output, restored, aligned.sourceToAligned)
                output.recycle()
                output = next
                restoredCount++
            } finally {
                aligned.bitmap.recycle()
                if (restored != null && restored !== aligned.bitmap) restored.recycle()
            }
        }

        return Result(output, faces.size, restoredCount)
    }
}
