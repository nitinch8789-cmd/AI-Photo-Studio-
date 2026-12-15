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
    ),
    GFPGAN_V1_4(
        title = "GFPGAN v1.4 Face Restoration",
        fileName = "gfpgan_1.4_w16.onnx",
        downloadUrl = "https://huggingface.co/openpixels-app/browser-models/resolve/e618190d21568175ea4d6d73a85dc599c4e36139/gfpgan_1.4_w16.onnx",
        fileSizeBytes = 170305678L,
        sha256 = "008e67bccdcbdb611273f106dca6f88703cd02884b3ac35dbb8b3785c99a2831"
    ),
    RESTORE_FORMER_PLUS_PLUS(
        title = "RestoreFormer++ Face Restoration",
        fileName = "RestoreFormerPlusPlus.fp16.onnx",
        downloadUrl = "https://github.com/visomaster/visomaster-assets/releases/download/v0.1.0/RestoreFormerPlusPlus.fp16.onnx",
        fileSizeBytes = 147850126L,
        sha256 = "e5df99ed4f501be2009ed8e708f407dd26ac400c55a43a01d8c8c157bc475b3f"
    )
}
