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
    private lateinit var skinRetouchButton: Button
    private lateinit var skinStrengthSeek: SeekBar
    private lateinit var skinStrengthLabel: TextView
    private lateinit var exposureSeek: SeekBar
    private lateinit var contrastSeek: SeekBar
    private lateinit var saturationSeek: SeekBar
    private lateinit var warmthSeek: SeekBar
    private lateinit var colorGradeButton: Button
    @Volatile private var skinRetouchEngine: NaturalSkinRetouch? = null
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
            setBackgroundColor(Color.rgb(7, 9, 16))
        }
        val scroll = ScrollView(this).apply { isFillViewport = true }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(24), dp(18), dp(28))
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        val brand = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
        brand.addView(TextView(this).apply {
            text = "AI PHOTO STUDIO"
            textSize = 23f
            typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
            letterSpacing = 0.04f
            setTextColor(Color.WHITE)
        })
        brand.addView(TextView(this).apply {
            text = "PRO  •  PRIVATE ON-DEVICE EDITING"
            textSize = 10f
            letterSpacing = 0.12f
            setTextColor(0xFF9B9DB3.toInt())
            setPadding(0, dp(3), 0, 0)
        })
        header.addView(brand)
        header.addView(TextView(this).apply {
            text = "OFFLINE"
            textSize = 10f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(0xFF8CE2C8.toInt())
            setPadding(dp(10), dp(7), dp(10), dp(7))
            background = rounded(0xFF142B2A.toInt(), 30)
        })
        body.addView(header)
        body.addView(TextView(this).apply {
            text = "Make every photo look its best."
            textSize = 14f
            setTextColor(0xFFB8BACB.toInt())
            setPadding(0, dp(8), 0, dp(18))
        })

        val previewCard = panel()
        preview = ImageView(this).apply {
            adjustViewBounds = true
            minimumHeight = dp(260)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(0xFF10131F.toInt())
            setOnClickListener { showFullscreen() }
        }
        previewCard.addView(preview, LinearLayout.LayoutParams(-1, dp(300)))
        dimensions = TextView(this).apply {
            text = "ORIGINAL  —     OUTPUT  —"
            textSize = 11f
            letterSpacing = 0.04f
            setTextColor(0xFFAEB2C7.toInt())
            setPadding(dp(4), dp(12), dp(4), dp(4))
        }
        previewCard.addView(dimensions)
        previewCard.addView(actionButton("＋   Choose photo") { choosePhoto() }.apply {
            setBackgroundColor(0xFF7457E8.toInt())
        })
        body.addView(previewCard)

        body.addView(sectionHeading("ENHANCE PHOTO", "AI upscaling and detail recovery"))
        val enhanceCard = panel()
        enhanceCard.addView(label("OUTPUT SCALE"))
        upscaleSpinner = spinner(listOf("Quick AI  •  2×", "Maximum AI  •  4×"))
        enhanceCard.addView(upscaleSpinner)
        enhanceCard.addView(label("PROCESSING"))
        processingSpinner = spinner(listOf("AI Upscale", "Basic Denoise + AI Upscale"))
        enhanceCard.addView(processingSpinner)
        downloadButton = actionButton("Download AI model  •  69 MB") { downloadModel() }
        enhanceCard.addView(downloadButton)
        enhanceButton = actionButton("Enhance photo  •  2×") { enhance() }.apply {
            setBackgroundColor(0xFF7457E8.toInt())
        }
        enhanceCard.addView(enhanceButton)
        upscaleSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                enhanceButton.text = if (position == 0) "Enhance photo  •  2×" else "Enhance photo  •  4×"
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        body.addView(enhanceCard)

        body.addView(sectionHeading("FACE RESTORATION", "Repair soft or low-resolution faces on device"))
        val faceCard = panel()
        faceCard.addView(label("RESTORATION MODEL"))
        faceModelSpinner = spinner(listOf("GFPGAN v1.4  •  170 MB", "RestoreFormer++  •  148 MB"))
        faceModelSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                faceEngine?.close()
                faceEngine = null
                refreshFaceModelState()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        faceCard.addView(faceModelSpinner)
        faceDownloadButton = actionButton("Download selected model") { downloadFaceModel() }
        faceCard.addView(faceDownloadButton)
        faceRestoreButton = actionButton("Restore faces") { restoreFaces() }.apply {
            setBackgroundColor(0xFF7457E8.toInt())
            isEnabled = false
        }
        faceCard.addView(faceRestoreButton)
        body.addView(faceCard)

        body.addView(sectionHeading("NATURAL SKIN RETOUCH", "Subtle offline smoothing with face-aware masking"))
        val skinCard = panel()
        skinCard.addView(label("RETOUCH STRENGTH"))
        skinStrengthLabel = TextView(this).apply {
            text = "Strength  •  35%"
            textSize = 12f
            setTextColor(0xFFB8BCD0.toInt())
        }
        skinCard.addView(skinStrengthLabel)
        skinStrengthSeek = SeekBar(this).apply {
            max = 100
            progress = 35
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, value: Int, fromUser: Boolean) {
                    skinStrengthLabel.text = "Strength  •  $value%"
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        skinCard.addView(skinStrengthSeek)
        skinRetouchButton = actionButton("Apply natural skin retouch") { applyNaturalSkinRetouch() }.apply {
            setBackgroundColor(0xFF7457E8.toInt())
            isEnabled = false
        }
        skinCard.addView(skinRetouchButton)
        body.addView(skinCard)

        body.addView(sectionHeading("PRO COLOR LAB", "Lightroom-style tonal and color controls"))
        val colorCard = panel()
        fun addColorSlider(caption: String, initial: Int, onValue: (Int) -> Unit): SeekBar {
            colorCard.addView(label(caption))
            val valueLabel = TextView(this).apply {
                text = "$caption  •  $initial"
                textSize = 11f
                setTextColor(0xFFB8BCD0.toInt())
            }
            colorCard.addView(valueLabel)
            return SeekBar(this).apply {
                max = 200
                progress = initial + 100
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(seekBar: SeekBar?, value: Int, fromUser: Boolean) {
                        val amount = value - 100
                        valueLabel.text = "$caption  •  $amount"
                        onValue(amount)
                    }
                    override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                    override fun onStopTrackingTouch(seekBar: SeekBar?) {}
                })
                colorCard.addView(this)
            }
        }
        exposureSeek = addColorSlider("EXPOSURE", 0) {}
        contrastSeek = addColorSlider("CONTRAST", 0) {}
        saturationSeek = addColorSlider("SATURATION", 0) {}
        warmthSeek = addColorSlider("WARMTH", 0) {}
        colorGradeButton = actionButton("Apply color grade") { applyColorGrade() }.apply {
            setBackgroundColor(0xFF7457E8.toInt())
            isEnabled = false
        }
        colorCard.addView(colorGradeButton)
        colorCard.addView(actionButton("Reset color controls") {
            exposureSeek.progress = 100
            contrastSeek.progress = 100
            saturationSeek.progress = 100
            warmthSeek.progress = 100
        })
        body.addView(colorCard)

        body.addView(sectionHeading("BEFORE  /  AFTER", "Drag the handle to compare your result"))
        val compareCard = panel()
        compareView = CompareView(this).apply { setBackgroundColor(0xFF10131F.toInt()) }
        compareCard.addView(compareView, LinearLayout.LayoutParams(-1, dp(250)))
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
        compareCard.addView(compareSeek)
        compareCard.addView(actionButton("View full screen") { showFullscreen() })
        body.addView(compareCard)

        body.addView(sectionHeading("EXPORT", "Save a high-quality copy or share it"))
        val exportCard = panel()
        saveButton = actionButton("Save result to gallery") { saveResult() }.apply {
            setBackgroundColor(0xFF7457E8.toInt())
            isEnabled = false
        }
        exportCard.addView(saveButton)
        exportCard.addView(label("JPEG QUALITY"))
        qualityLabel = TextView(this).apply {
            text = "Quality  •  96%"
            textSize = 12f
            setTextColor(0xFFB8BCD0.toInt())
        }
        exportCard.addView(qualityLabel)
        qualitySeek = SeekBar(this).apply {
            max = 15
            progress = 11
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, value: Int, fromUser: Boolean) {
                    qualityLabel.text = "Quality  •  ${85 + value}%"
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        exportCard.addView(qualitySeek)
        exportCard.addView(label("FILE FORMAT"))
        formatSpinner = spinner(listOf("JPEG", "PNG"))
        exportCard.addView(formatSpinner)
        shareButton = actionButton("Share result") { shareResult() }.apply { isEnabled = false }
        exportCard.addView(shareButton)
        body.addView(exportCard)

        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            visibility = View.GONE
        }
        body.addView(progress, LinearLayout.LayoutParams(-1, dp(6)))
        status = TextView(this).apply {
            text = "Choose a photo to get started."
            textSize = 12f
            setTextColor(0xFFB8BCD0.toInt())
            setPadding(dp(3), dp(12), dp(3), dp(8))
        }
        body.addView(status)
        scroll.addView(body)
        page.addView(scroll)
        setContentView(page)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, radius: Int = 18): android.graphics.drawable.GradientDrawable =
        android.graphics.drawable.GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
        }

    private fun panel(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(14), dp(14), dp(14), dp(14))
        background = rounded(0xFF151927.toInt(), 20)
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
    }

    private fun label(value: String) = TextView(this).apply {
        text = value
        textSize = 10f
        letterSpacing = 0.10f
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        setTextColor(0xFF9FA4BA.toInt())
        setPadding(dp(2), dp(12), dp(2), dp(4))
    }

    private fun sectionHeading(title: String, subtitle: String): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(2), dp(18), dp(2), dp(9))
            addView(TextView(this@MainActivity).apply {
                text = title
                textSize = 16f
                letterSpacing = 0.06f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
            })
            addView(TextView(this@MainActivity).apply {
                text = subtitle
                textSize = 11f
                setTextColor(0xFF9298AE.toInt())
                setPadding(0, dp(3), 0, 0)
            })
        }

    private fun spinner(items: List<String>) = Spinner(this).apply {
        adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, items)
        setPadding(dp(4), dp(5), dp(4), dp(5))
    }

    private fun actionButton(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 14f
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        setTextColor(Color.WHITE)
        minHeight = dp(50)
        background = rounded(0xFF242A40.toInt(), 14)
        setPadding(dp(12), dp(6), dp(12), dp(6))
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

    private fun applyNaturalSkinRetouch() {
        val input = original ?: run { status.text = "Choose a photo first."; return }
        skinRetouchButton.isEnabled = false
        faceRestoreButton.isEnabled = false
        enhanceButton.isEnabled = false
        saveButton.isEnabled = false
        progress.visibility = View.VISIBLE
        progress.progress = 0
        status.text = "Detecting face and applying natural skin retouch…"
        scope.launch {
            try {
                val engine = synchronized(this@MainActivity) {
                    skinRetouchEngine ?: NaturalSkinRetouch().also { skinRetouchEngine = it }
                }
                val startedAt = android.os.SystemClock.elapsedRealtime()
                val result = engine.apply(input, skinStrengthSeek.progress)
                enhanced?.recycle()
                enhanced = result
                preview.setImageBitmap(result)
                compareView.before = input
                compareView.after = result
                compareSeek.progress = 50
                dimensions.text = "Original: ${input.width} × ${input.height}     Retouched: ${result.width} × ${result.height}"
                saveButton.isEnabled = true
                val elapsed = (android.os.SystemClock.elapsedRealtime() - startedAt) / 1000f
                status.text = "Natural skin retouch complete in ${"%.1f".format(elapsed)} s. This is local smoothing, not generative AI."
            } catch (e: Exception) {
                status.text = "Skin retouch failed: ${e.message}"
            } finally {
                progress.visibility = View.GONE
                skinRetouchButton.isEnabled = original != null
                faceRestoreButton.isEnabled = ModelManager.isDownloaded(this@MainActivity, selectedFaceModel)
                enhanceButton.isEnabled = ModelManager.isDownloaded(this@MainActivity, model)
            }
        }
    }

    private fun applyColorGrade() {
        val input = original ?: run { status.text = "Choose a photo first."; return }
        colorGradeButton.isEnabled = false
        saveButton.isEnabled = false
        progress.visibility = View.VISIBLE
        status.text = "Applying professional color grade on device…"
        val exposure = exposureSeek.progress - 100
        val contrast = contrastSeek.progress - 100
        val saturation = saturationSeek.progress - 100
        val warmth = warmthSeek.progress - 100
        scope.launch {
            var result: Bitmap? = null
            try {
                result = withContext(Dispatchers.Default) {
                    val pixels = IntArray(input.width * input.height)
                    input.getPixels(pixels, 0, input.width, 0, 0, input.width, input.height)
                    val exposureFactor = Math.pow(2.0, exposure / 100.0 * 1.5).toFloat()
                    val contrastFactor = (259f * (contrast + 255f)) / (255f * (259f - contrast))
                    val saturationFactor = 1f + saturation / 100f
                    val warm = warmth * 0.42f
                    for (i in pixels.indices) {
                        val color = pixels[i]
                        val a = (color ushr 24) and 255
                        var r = ((color shr 16) and 255) * exposureFactor
                        var g = ((color shr 8) and 255) * exposureFactor
                        var b = (color and 255) * exposureFactor
                        r = (contrastFactor * (r - 128f) + 128f) + warm
                        g = (contrastFactor * (g - 128f) + 128f) + warm * 0.08f
                        b = (contrastFactor * (b - 128f) + 128f) - warm
                        val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
                        r = luma + (r - luma) * saturationFactor
                        g = luma + (g - luma) * saturationFactor
                        b = luma + (b - luma) * saturationFactor
                        val ri = r.toInt().coerceIn(0, 255)
                        val gi = g.toInt().coerceIn(0, 255)
                        val bi = b.toInt().coerceIn(0, 255)
                        pixels[i] = (a shl 24) or (ri shl 16) or (gi shl 8) or bi
                    }
                    Bitmap.createBitmap(input.width, input.height, Bitmap.Config.ARGB_8888).also {
                        it.setPixels(pixels, 0, input.width, 0, 0, input.width, input.height)
                    }
                }
                enhanced?.recycle()
                enhanced = result
                preview.setImageBitmap(result)
                compareView.before = input
                compareView.after = result
                compareSeek.progress = 50
                dimensions.text = "Original: ${input.width} × ${input.height}     Color graded: ${result.width} × ${result.height}"
                saveButton.isEnabled = true
                status.text = "Color grade applied. Adjust sliders and apply again to compare a new look."
            } catch (e: Exception) {
                result?.recycle()
                status.text = "Color grading failed: ${e.message}"
            } finally {
                progress.visibility = View.GONE
                colorGradeButton.isEnabled = original != null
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
                skinRetouchButton.isEnabled = true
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
                val startedAt = android.os.SystemClock.elapsedRealtime()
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
                val elapsedSeconds = (android.os.SystemClock.elapsedRealtime() - startedAt) / 1000f
                status.text = "Real-ESRGAN ${outputScale}× complete in ${"%.1f".format(elapsedSeconds)} s. Compare and save."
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
            skinRetouchEngine?.close()
            skinRetouchEngine = null
        }
        super.onDestroy()
    }
}
