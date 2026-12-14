import io, os, threading
from fastapi import FastAPI, HTTPException, Request, Header
from fastapi.responses import Response
from PIL import Image
import numpy as np
import cv2

app = FastAPI(title="AI Photo Studio Pro")
_model = None
_lock = threading.Lock()

def load_model():
    global _model
    if _model is not None:
        return _model
    with _lock:
        if _model is None:
            from gfpgan import GFPGANer
            from realesrgan import RealESRGANer
            from basicsr.archs.rrdbnet_arch import RRDBNet
            os.makedirs("/data/models", exist_ok=True)
            gf = "/data/models/GFPGANv1.4.pth"
            sr = "/data/models/RealESRGAN_x4plus.pth"
            import urllib.request
            if not os.path.exists(gf):
                urllib.request.urlretrieve("https://github.com/TencentARC/GFPGAN/releases/download/v1.3.0/GFPGANv1.4.pth", gf)
            if not os.path.exists(sr):
                urllib.request.urlretrieve("https://github.com/xinntao/Real-ESRGAN/releases/download/v0.1.0/RealESRGAN_x4plus.pth", sr)
            net = RRDBNet(num_in_ch=3, num_out_ch=3, num_feat=64, num_block=23, num_grow_ch=32, scale=4)
            upsampler = RealESRGANer(scale=4, model_path=sr, model=net, tile=256, tile_pad=10, pre_pad=0, half=False)
            _model = GFPGANer(model_path=gf, upscale=2, arch="clean", channel_multiplier=2, bg_upsampler=upsampler)
    return _model

@app.get("/health")
def health():
    return {"ok": True, "service": "AI Photo Studio Pro"}

@app.post("/enhance")
async def enhance(request: Request, x_enhance_mode: str = Header(default="face")):
    raw = await request.body()
    if not raw or len(raw) > 15 * 1024 * 1024:
        raise HTTPException(413, "Upload a photo smaller than 15 MB.")
    try:
        img = Image.open(io.BytesIO(raw)).convert("RGB")
        img.thumbnail((2400, 2400))
        bgr = cv2.cvtColor(np.asarray(img), cv2.COLOR_RGB2BGR)
    except Exception:
        raise HTTPException(400, "Invalid image file.")
    try:
        restorer = load_model()
        _, _, restored = restorer.enhance(bgr, has_aligned=False, only_center_face=False, paste_back=True, weight=0.5)
        if restored is None:
            raise RuntimeError("Model returned no image.")
        rgb = cv2.cvtColor(restored, cv2.COLOR_BGR2RGB)
        output = io.BytesIO()
        Image.fromarray(rgb).save(output, format="JPEG", quality=94)
        return Response(output.getvalue(), media_type="image/jpeg")
    except Exception as exc:
        raise HTTPException(503, "Model processing failed: " + str(exc)[:160])
