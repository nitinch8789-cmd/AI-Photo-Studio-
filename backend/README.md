# AI Photo Studio Pro AI backend

Deploy this folder as a Hugging Face **Docker Space**. Once running, set the Android app endpoint to:
https://YOUR-SPACE.hf.space/enhance

Health endpoint: /health

The API accepts raw image bytes, Content-Type application/octet-stream, and returns JPEG image bytes. It loads GFPGAN v1.4 with Real-ESRGAN x4 background upscaling on first request. First start can be slow because model weights are downloaded.

Free CPU hardware is limited and can sleep or be slow. This is a prototype: add authentication, rate limits, upload quotas, and privacy controls before public distribution. Do not place secrets in the APK.
