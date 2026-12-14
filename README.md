# AI Photo Studio Pro

Android Kotlin photo enhancer with on-device Real-ESRGAN x4 super-resolution.

## Current features
- AMOLED dark interface
- Select a photo from the device
- Download the Real-ESRGAN x4+ ONNX model on first use (about 68.6 MB)
- Verify the model with SHA-256 before loading it
- Run tiled ONNX inference locally on the Android device
- Before/after preview
- Save enhanced JPEGs to Pictures/AI Photo Studio Pro

## Privacy and cost
After the model is downloaded, photo inference runs on-device. Photos are not uploaded to a hosted AI service. There is no subscription or paid hosting requirement. The first model download requires an internet connection and about 69 MB of data.

The current model is a general 4x super-resolution model. It is not a dedicated face restoration model.

## Model attribution
Real-ESRGAN model weights are provided by the PixelClarity Android model release and are based on Real-ESRGAN. The model is distributed under the license terms indicated by its upstream project (BSD 3-Clause). See:
- https://github.com/Parasaran-Python/pixelclarity-android
- https://github.com/xinntao/Real-ESRGAN

## Build
GitHub Actions builds debug and signed release APKs. Signed releases require the repository Actions secrets:
- ANDROID_KEYSTORE_BASE64
- ANDROID_KEYSTORE_PASSWORD
- ANDROID_KEY_ALIAS
- ANDROID_KEY_PASSWORD
