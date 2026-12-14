package com.aiphotostudio.pro

data class UpscaleConfig(
    val model: ModelArchitecture = ModelArchitecture.REAL_ESRGAN_X4PLUS,
    val tileSize: Int = 128,
    val tilePad: Int = 10
)
