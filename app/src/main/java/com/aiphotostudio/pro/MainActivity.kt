package com.aiphotostudio.pro

import android.app.Activity
import android.os.Bundle
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.provider.MediaStore
import android.content.ContentValues
import android.view.View
import android.widget.*
import kotlinx.coroutines.*
import java.io.IOException

class MainActivity : Activity() {
    private var original: Bitmap? = null
    private var enhanced: Bitmap? = null
    private lateinit var preview: ImageView
    private lateinit var status: TextView
    private lateinit var progress: ProgressBar
    private lateinit var downloadButton: Button
    private lateinit var enhanceButton: Button
    private val model = ModelArchitecture.REAL_ESRGAN_X4PLUS
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        refreshModelState()
    }

    private fun buildUi() {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(22, 28, 22, 20)
            setBackgroundColor(Color.rgb(8, 10, 18))
        }
        val scroll = ScrollView(this)
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(TextView(this).apply {
            text = "AI PHOTO STUDIO PRO"
            textSize = 25f
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, 5)
        })
        body.addView(TextView(this).apply {
            text = "Offline AI • Real-ESRGAN x4 • No subscription"
            textSize = 14f
            setTextColor(0xFFAAA8C5.toInt())
            setPadding(0, 0, 0, 18)
        })
        preview = ImageView(this).apply {
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(0xFF191B2B.toInt())
        }
        body.addView(preview, LinearLayout.LayoutParams(-1, 300))
        body.addView(actionButton("Choose Photo") { choosePhoto() })
        body.addView(TextView(this).apply {
            text = "AI Photo Enhancement • 4× Upscale"
            textSize = 17f
            setTextColor(Color.WHITE)
            setPadding(0, 18, 0, 8)
        })
        body.addView(TextView(this).apply {
            text = "The first-time model download is about 69 MB. After that, enhancement runs locally on your phone without uploading photos."
            textSize = 12f
            setTextColor(0xFFAAA8C5.toInt())
        })
        downloadButton = actionButton("Download AI Model (69 MB)") { downloadModel() }
        body.addView(downloadButton)
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            visibility = View.GONE
        }
        body.addView(progress, LinearLayout.LayoutParams(-1, 10))
        enhanceButton = actionButton("Enhance Photo") { enhance() }.apply {
            setBackgroundColor(0xFF7658E8.toInt())
        }
        body.addView(enhanceButton)
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(actionButton("Before / After") { togglePreview() }, LinearLayout.LayoutParams(0, 54, 1f))
        actions.addView(actionButton("Save Result") { saveResult() }, LinearLayout.LayoutParams(0, 54, 1f))
        body.addView(actions)
        status = TextView(this).apply {
            text = "Choose a photo to begin."
            textSize = 13f
            setTextColor(0xFFB8BCD0.toInt())
            setPadding(0, 14, 0, 8)
        }
        body.addView(status)
        scroll.addView(body)
        page.addView(scroll)
        setContentView(page)
    }

    private fun actionButton(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 16f
        setTextColor(Color.WHITE)
        setBackgroundColor(0xFF20243A.toInt())
        setOnClickListener { action() }
    }

    private fun refreshModelState() {
        val ready = ModelManager.isDownloaded(this, model)
        downloadButton.text = if (ready) "AI Model Ready ✓" else "Download AI Model (69 MB)"
        downloadButton.isEnabled = !ready
        enhanceButton.isEnabled = ready
        if (ready) status.text = "Offline AI model is ready. Choose a photo."
    }

    private fun choosePhoto() {
        startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).apply { type = "image/*" }, 7)
    }

    @Deprecated("Deprecated in Android")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 7 && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            try {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
                var sample = 1
                while (maxSide / sample > 1280) sample *= 2
                val options = BitmapFactory.Options().apply { inSampleSize = sample }
                val loaded = contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, options)
                } ?: throw IOException("Unable to read selected photo")
                original?.recycle()
                enhanced?.recycle()
                original = loaded
                enhanced = null
                preview.setImageBitmap(loaded)
                status.text = "Photo loaded: ${loaded.width} × ${loaded.height}"
            } catch (e: Exception) {
                status.text = "Photo error: ${e.message}"
            }
        }
    }

    private fun downloadModel() {
        downloadButton.isEnabled = false
        progress.visibility = View.VISIBLE
        progress.progress = 0
        status.text = "Downloading verified AI model…"
        scope.launch {
            try {
                ModelManager.download(this@MainActivity, model) { percent ->
                    runOnUiThread { progress.progress = percent; status.text = "Downloading AI model: $percent%" }
                }
                status.text = "AI model downloaded and SHA-256 verified. Ready for offline use."
                downloadButton.text = "AI Model Ready ✓"
                enhanceButton.isEnabled = true
            } catch (e: Exception) {
                status.text = "Model download failed: ${e.message}"
                downloadButton.isEnabled = true
            } finally {
                progress.visibility = View.GONE
            }
        }
    }

    private fun enhance() {
        val input = original ?: run { status.text = "Choose a photo first."; return }
        if (!ModelManager.isDownloaded(this, model)) {
            status.text = "Download the AI model first."
            return
        }
        enhanceButton.isEnabled = false
        status.text = "Running Real-ESRGAN AI on this device…"
        scope.launch {
            try {
                val result = withContext(Dispatchers.Default) {
                    RealESRGANEngine(this@MainActivity).use { engine ->
                        runBlocking { engine.upscale(input) { pct ->
                            runOnUiThread { status.text = "AI enhancement: $pct%" }
                        } }
                    }
                }
                enhanced?.recycle()
                enhanced = result
                preview.setImageBitmap(result)
                status.text = "AI enhancement complete (4×). Save your result."
            } catch (e: Exception) {
                status.text = "AI enhancement failed: ${e.message}"
            } finally {
                enhanceButton.isEnabled = true
            }
        }
    }

    private fun togglePreview() {
        val before = original ?: run { status.text = "Choose a photo first."; return }
        val after = enhanced ?: run { status.text = "Enhance the photo first."; return }
        val showingAfter = preview.tag == "after"
        preview.setImageBitmap(if (showingAfter) before else after)
        preview.tag = if (showingAfter) "before" else "after"
        status.text = if (showingAfter) "Original photo" else "AI enhanced photo"
    }

    private fun saveResult() {
        val bitmap = enhanced ?: run { status.text = "No enhanced result to save."; return }
        try {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "AI_Studio_${System.currentTimeMillis()}.jpg")
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/AI Photo Studio Pro")
            }
            val uri: Uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Gallery save failed")
            contentResolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            status.text = "Saved to Pictures/AI Photo Studio Pro."
        } catch (e: Exception) {
            status.text = "Save failed: ${e.message}"
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
