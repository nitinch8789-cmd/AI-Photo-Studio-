package com.aiphotostudio.pro

import android.app.Activity
import android.app.Dialog
import android.os.Bundle
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import android.net.Uri
import android.provider.MediaStore
import android.content.ContentValues
import android.view.View
import android.view.Window
import android.widget.*
import kotlinx.coroutines.*
import java.io.IOException

class MainActivity : Activity() {
    private var original: Bitmap? = null
    private var enhanced: Bitmap? = null
    private lateinit var preview: ImageView
    private lateinit var status: TextView
    private lateinit var dimensions: TextView
    private lateinit var compareView: CompareView
    private lateinit var compareSeek: SeekBar
    private lateinit var progress: ProgressBar
    private lateinit var downloadButton: Button
    private lateinit var enhanceButton: Button
    private lateinit var saveButton: Button
    private lateinit var shareButton: Button
    private lateinit var qualityLabel: TextView
    private lateinit var qualitySeek: SeekBar
    private lateinit var formatSpinner: Spinner
    private lateinit var processingSpinner: Spinner
    private lateinit var upscaleSpinner: Spinner
    private lateinit var faceDownloadButton: Button
    private lateinit var faceModelSpinner: Spinner
    private val selectedFaceModel: ModelArchitecture
        get() = if (::faceModelSpinner.isInitialized && faceModelSpinner.selectedItemPosition == 1) ModelArchitecture.RESTORE_FORMER_PLUS_PLUS else ModelArchitecture.GFPGAN_V1_4
    private lateinit var faceRestoreButton: Button
    @Volatile private var faceEngine: FaceRestorationEngine? = null
    private var savedResultUri: Uri? = null
    private var savedResultMime: String = "image/jpeg"
    private val model = ModelArchitecture.REAL_ESRGAN_X4PLUS
    @Volatile private var aiEngine: RealESRGANEngine? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        refreshModelState()
    }

    private fun buildUi() {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 26, 20, 20)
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
            setPadding(0, 0, 0, 16)
        })
        preview = ImageView(this).apply {
            adjustViewBounds = true
            minimumHeight = 260
            scaleType = ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(0xFF191B2B.toInt())
            setOnClickListener { showFullscreen() }
        }
        body.addView(preview, LinearLayout.LayoutParams(-1, 300))
        body.addView(actionButton("Choose Photo") { choosePhoto() })
        dimensions = TextView(this).apply {
            text = "Original: —     Enhanced: —"
            textSize = 13f
            setTextColor(0xFFB8BCD0.toInt())
            setPadding(2, 9, 2, 9)
        }
        body.addView(dimensions)
        body.addView(TextView(this).apply {
            text = "AI Photo Enhancement • 2× / 4× Upscale"
            textSize = 17f
            setTextColor(Color.WHITE)
            setPadding(0, 14, 0, 8)
        })
        body.addView(TextView(this).apply {
            text = "First-time model download is about 69 MB. After that, processing runs locally on your phone."
            textSize = 12f
            setTextColor(0xFFAAA8C5.toInt())
        })
        body.addView(TextView(this).apply {
            text = "PROCESSING MODE"
            textSize = 13f
            setTextColor(Color.WHITE)
            setPadding(2, 14, 2, 4)
        })
        upscaleSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                listOf("Quick AI • 2× (recommended)", "Maximum AI • 4×")
            )
            setSelection(0)
        }
        body.addView(TextView(this).apply {
            text = "OUTPUT SCALE"
            textSize = 13f
            setTextColor(Color.WHITE)
            setPadding(2, 12, 2, 4)
        })
        body.addView(upscaleSpinner)
        processingSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                listOf("AI Upscale", "Basic Denoise + AI Upscale (slower)")
            )
        }
        body.addView(processingSpinner)
        downloadButton = actionButton("Download AI Model (69 MB)") { downloadModel() }
        body.addView(downloadButton)
        body.addView(TextView(this).apply {
            text = "FACE RESTORATION • GFPGAN v1.4"
            textSize = 16f
            setTextColor(Color.WHITE)
            setPadding(0, 18, 0, 5)
        })
        body.addView(TextView(this).apply {
            text = "Offline face repair. First-time model download: about 170 MB."
            textSize = 12f
            setTextColor(0xFFAAA8C5.toInt())
        })
        body.addView(TextView(this).apply {
            text = "FACE RESTORATION MODEL"
            textSize = 13f
            setTextColor(Color.WHITE)
            setPadding(2, 10, 2, 4)
        })
        faceModelSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                listOf("GFPGAN v1.4 • 170 MB", "RestoreFormer++ • 148 MB")
            )
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    faceEngine?.close()
                    faceEngine = null
                    refreshFaceModelState()
                }
                override fun onNothingSelected(parent: AdapterView<*>?) {}
            }
        }
        body.addView(faceModelSpinner)
        faceDownloadButton = actionButton("Download Selected Face Model") { downloadFaceModel() }
        body.addView(faceDownloadButton)
        faceRestoreButton = actionButton("Restore Faces") { restoreFaces() }.apply {
            setBackgroundColor(0xFF7658E8.toInt())
            isEnabled = false
        }
        body.addView(faceRestoreButton)
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            visibility = View.GONE
        }
        body.addView(progress, LinearLayout.LayoutParams(-1, 10))
        enhanceButton = actionButton("Enhance Photo • 2×") { enhance() }.apply {
            setBackgroundColor(0xFF7658E8.toInt())
        }
        body.addView(enhanceButton)
        upscaleSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                enhanceButton.text = if (position == 0) "Enhance Photo • 2×" else "Enhance Photo • 4×"
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        body.addView(TextView(this).apply {
            text = "BEFORE / AFTER COMPARISON"
            textSize = 14f
            setTextColor(Color.WHITE)
            setPadding(2, 18, 2, 6)
        })
        compareView = CompareView(this).apply {
            setBackgroundColor(0xFF191B2B.toInt())
        }
        body.addView(compareView, LinearLayout.LayoutParams(-1, 230))
        compareSeek = SeekBar(this).apply {
            max = 100
            progress = 50
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, value: Int, fromUser: Boolean) {
                    compareView.split = value / 100f
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        body.addView(compareSeek)
        val fullButton = actionButton("View Full Screen") { showFullscreen() }
        body.addView(fullButton)
        saveButton = actionButton("Save HD Result to Gallery") { saveResult() }.apply {
            setBackgroundColor(0xFF7658E8.toInt())
            isEnabled = false
        }
        body.addView(saveButton)
        body.addView(TextView(this).apply {
            text = "JPEG SAVE QUALITY"
            textSize = 13f
            setTextColor(Color.WHITE)
            setPadding(2, 16, 2, 4)
        })
        qualityLabel = TextView(this).apply {
            text = "Quality: 96%"
            textSize = 12f
            setTextColor(0xFFB8BCD0.toInt())
        }
        body.addView(qualityLabel)
        qualitySeek = SeekBar(this).apply {
            max = 15
            progress = 11
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, value: Int, fromUser: Boolean) {
                    qualityLabel.text = "Quality: ${85 + value}%"
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        body.addView(qualitySeek)
        body.addView(TextView(this).apply {
            text = "SAVE FORMAT"
            textSize = 13f
            setTextColor(Color.WHITE)
            setPadding(2, 12, 2, 4)
        })
        formatSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                listOf("JPEG", "PNG")
            )
        }
        body.addView(formatSpinner)
        shareButton = actionButton("Share HD Result") { shareResult() }.apply {
            isEnabled = false
        }
        body.addView(shareButton)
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
        textSize = 15f
        setTextColor(Color.WHITE)
        setBackgroundColor(0xFF20243A.toInt())
        setOnClickListener { action() }
    }

    private fun refreshModelState() {
        val ready = ModelManager.isDownloaded(this, model)
        refreshFaceModelState()
        downloadButton.text = if (ready) "AI Model Ready ✓" else "Download AI Model (69 MB)"
        downloadButton.isEnabled = !ready
        enhanceButton.isEnabled = ready
        if (ready) status.text = "AI model ready. Choose a photo."
    }

    private fun refreshFaceModelState() {
        val ready = ModelManager.isDownloaded(this, selectedFaceModel)
        faceDownloadButton.text = if (ready) "Selected Face Model Ready ✓" else "Download Selected Face Model"
        faceDownloadButton.isEnabled = !ready
        faceRestoreButton.isEnabled = ready
    }

    private fun downloadFaceModel() {
        val chosenModel = selectedFaceModel
        faceDownloadButton.isEnabled = false
        progress.visibility = View.VISIBLE
        progress.progress = 0
        status.text = "Downloading GFPGAN face model…"
        scope.launch {
            try {
                ModelManager.download(this@MainActivity, chosenModel) { pct ->
                    runOnUiThread { progress.progress = pct; status.text = "Face model download: $pct%" }
                }
                refreshFaceModelState()
                faceRestoreButton.isEnabled = true
                status.text = "${chosenModel.title} downloaded and SHA-256 verified."
            } catch (e: Exception) {
                status.text = "Face model download failed: ${e.message}"
                refreshFaceModelState()
            } finally { progress.visibility = View.GONE }
        }
    }

    private fun restoreFaces() {
        val input = original ?: run { status.text = "Choose a photo first."; return }
        if (!ModelManager.isDownloaded(this, selectedFaceModel)) {
            status.text = "Download the face model first."; return
        }
        faceRestoreButton.isEnabled = false
        enhanceButton.isEnabled = false
        progress.visibility = View.VISIBLE
        progress.progress = 0
        val modelForRun = selectedFaceModel
        status.text = "Running ${modelForRun.title} on device…"
        scope.launch {
            try {
                val engine = synchronized(this@MainActivity) {
                    faceEngine ?: FaceRestorationEngine(this@MainActivity, selectedFaceModel).also { faceEngine = it }
                }
                val startedAt = android.os.SystemClock.elapsedRealtime()
                val result = engine.restore(input) { pct ->
                    runOnUiThread {
                        progress.progress = pct
                        status.text = "${modelForRun.title}: restoring faces $pct%"
                    }
                }
                val elapsedSeconds = (android.os.SystemClock.elapsedRealtime() - startedAt) / 1000f
                enhanced?.recycle()
                enhanced = result
                preview.setImageBitmap(result)
                compareView.before = input
                compareView.after = result
                compareSeek.progress = 50
                dimensions.text = "Original: ${input.width} × ${input.height}     Face restored: ${result.width} × ${result.height}"
                saveButton.isEnabled = true
                status.text = "${modelForRun.title} complete in ${"%.1f".format(elapsedSeconds)} s. Compare and save."
            } catch (e: Exception) {
                status.text = "Face restoration failed: ${e.message}"
            } finally {
                progress.visibility = View.GONE
                faceRestoreButton.isEnabled = true
                enhanceButton.isEnabled = ModelManager.isDownloaded(this@MainActivity, model)
            }
        }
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
                var loaded = contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, options)
                } ?: throw IOException("Unable to read selected photo")
                val rotation = contentResolver.openInputStream(uri)?.use {
                    ExifInterface(it).rotationDegrees
                } ?: 0
                if (rotation != 0) {
                    val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
                    val oriented = Bitmap.createBitmap(loaded, 0, 0, loaded.width, loaded.height, matrix, true)
                    if (oriented !== loaded) loaded.recycle()
                    loaded = oriented
                }
                original?.recycle()
                enhanced?.recycle()
                original = loaded
                enhanced = null
                preview.setImageBitmap(loaded)
                compareView.before = loaded
                compareView.after = null
                saveButton.isEnabled = false
                shareButton.isEnabled = false
                savedResultUri = null
                dimensions.text = "Original: ${loaded.width} × ${loaded.height}     Enhanced: —"
                status.text = "Photo selected. Tap Enhance Photo."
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
                    runOnUiThread {
                        progress.progress = percent
                        status.text = "Downloading AI model: $percent%"
                    }
                }
                status.text = "AI model downloaded and verified. Ready for offline use."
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
        upscaleSpinner.isEnabled = false
        processingSpinner.isEnabled = false
        saveButton.isEnabled = false
        progress.visibility = View.VISIBLE
        progress.progress = 0
        val useDenoise = processingSpinner.selectedItemPosition == 1
        val outputScale = if (upscaleSpinner.selectedItemPosition == 0) 2 else 4
        status.text = if (useDenoise) "Applying denoise, then running AI " + outputScale + "× upscale…" else "Running Real-ESRGAN AI " + outputScale + "× on this device…"
        scope.launch {
            try {
                val result = withContext(Dispatchers.Default) {
                    val processingInput = if (useDenoise) BasicDenoiser.apply(input) else input
                    try {
                        if (useDenoise) runOnUiThread { status.text = "Applying basic 3×3 median denoise…" }
                        val engine = synchronized(this@MainActivity) {
                            aiEngine ?: RealESRGANEngine(this@MainActivity).also { aiEngine = it }
                        }
                        engine.upscale(processingInput, outputScale) { pct ->
                            runOnUiThread { progress.progress = pct; status.text = "AI upscaling: $pct%" }
                        }
                    } finally {
                        if (processingInput !== input && !processingInput.isRecycled) processingInput.recycle()
                    }
                }
                enhanced?.recycle()
                enhanced = result
                preview.setImageBitmap(result)
                compareView.before = input
                compareView.after = result
                compareSeek.progress = 50
                dimensions.text = "Original: ${input.width} × ${input.height}     Enhanced: ${result.width} × ${result.height}"
                saveButton.isEnabled = true
                progress.progress = 100
                status.text = "AI enhancement complete (" + outputScale + "×). Compare and save your result."
            } catch (e: Exception) {
                status.text = "AI enhancement failed: ${e.message}"
            } finally {
                progress.visibility = View.GONE
                enhanceButton.isEnabled = true
                upscaleSpinner.isEnabled = true
                processingSpinner.isEnabled = true
            }
        }
    }

    private fun showFullscreen() {
        val before = original ?: run { status.text = "Choose a photo first."; return }
        val after = enhanced
        val dialog = Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(12, 24, 12, 12)
            setBackgroundColor(Color.BLACK)
        }
        val image = if (after != null) CompareView(this).apply {
            this.before = before
            this.after = after
            split = compareSeek.progress / 100f
        } else ImageView(this).apply {
            setImageBitmap(before)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        layout.addView(image, LinearLayout.LayoutParams(-1, 0, 1f))
        if (after != null) {
            val slider = SeekBar(this).apply {
                max = 100
                progress = compareSeek.progress
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(seekBar: SeekBar?, value: Int, fromUser: Boolean) {
                        (image as CompareView).split = value / 100f
                        compareSeek.progress = value
                    }
                    override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                    override fun onStopTrackingTouch(seekBar: SeekBar?) {}
                })
            }
            layout.addView(slider)
        }
        layout.addView(actionButton("Close") { dialog.dismiss() })
        dialog.setContentView(layout)
        dialog.show()
        dialog.window?.setLayout(-1, -1)
    }

    private fun saveResult() {
        val bitmap = enhanced ?: run { status.text = "Enhance a photo first."; return }
        try {
            val png = formatSpinner.selectedItemPosition == 1
            val extension = if (png) "png" else "jpg"
            val mime = if (png) "image/png" else "image/jpeg"
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "AI_Studio_${System.currentTimeMillis()}.$extension")
                put(MediaStore.Images.Media.MIME_TYPE, mime)
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/AI Photo Studio Pro")
            }
            val uri: Uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Gallery save failed")
            try {
                val saved = contentResolver.openOutputStream(uri)?.use {
                    bitmap.compress(
                        if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG,
                        if (png) 100 else 85 + qualitySeek.progress,
                        it
                    )
                } ?: false
                if (!saved) throw IOException("Could not write image")
            } catch (e: Exception) {
                contentResolver.delete(uri, null, null)
                throw e
            }
            savedResultUri = uri
            savedResultMime = mime
            shareButton.isEnabled = true
            status.text = "Saved HD $extension photo to Pictures/AI Photo Studio Pro."
        } catch (e: Exception) {
            status.text = "Save failed: ${e.message}"
        }
    }

    private fun shareResult() {
        val uri = savedResultUri ?: run { status.text = "Save the enhanced photo first."; return }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = savedResultMime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(intent, "Share enhanced photo"))
    }

    override fun onDestroy() {
        scope.cancel()
        synchronized(this) {
            aiEngine?.close()
            aiEngine = null
            faceEngine?.close()
            faceEngine = null
        }
        super.onDestroy()
    }
}
