package com.aiphotostudio.pro

enum class ModelArchitecture(
    val title: String,
    val fileName: String,
    val downloadUrl: String,
    val fileSizeBytes: Long,
    val sha256: String,
    val scaleFactor: Int = 4
) {
    REAL_ESRGAN_X4PLUS(
        title = "Real-ESRGAN x4+ Photo Model",
        fileName = "realesrgan_x4plus.onnx",
        downloadUrl = "https://github.com/Parasaran-Python/pixelclarity-android/releases/download/v1.0.0-models/realesrgan_x4plus.onnx",
        fileSizeBytes = 68622543L,
        sha256 = "f8719e77074a76f7bd152715e936443fe5ef86ceb7933e022a9d08c6a81567f8"
    )
}
