# AI Photo Studio Pro

Android Kotlin application for online AI photo restoration and upscaling.

## Android features
- AMOLED dark interface
- Device photo picker
- Face Restoration / HD Upscale / Denoise mode selection
- HTTPS image upload to an AI backend
- Before/after preview toggle
- Save enhanced JPEG to Pictures/AI Photo Studio Pro

## Build APK
Open the project in Android Studio or use GitHub Actions. The workflow builds a debug APK and uploads it as an artifact.

## Backend API contract
The app sends POST to an HTTPS URL ending in /enhance with raw JPEG bytes and Content-Type: application/octet-stream. It sets X-Enhance-Mode to face, upscale, or denoise. The server must return JPEG or PNG bytes.

The app does not include a hosted AI model. Deploy the backend separately. Free hosting can sleep, have quotas, and process slowly. Do not embed shared API credentials in a public APK.
