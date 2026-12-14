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
import android.widget.*
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private var original: Bitmap? = null
    private var enhanced: Bitmap? = null
    private lateinit var preview: ImageView
    private lateinit var status: TextView
    private lateinit var endpoint: EditText
    private lateinit var mode: Spinner

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(22, 28, 22, 20)
            setBackgroundColor(Color.rgb(8, 10, 18))
        }
        val scroll = ScrollView(this)
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(TextView(this).apply {
            text = "AI PHOTO STUDIO PRO"
            textSize = 24f
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, 5)
        })
        body.addView(TextView(this).apply {
            text = "Restore • Enhance • Upscale"
            textSize = 13f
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
        mode = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item,
                listOf("Face Restoration", "HD Upscale", "Denoise"))
        }
        body.addView(mode)
        endpoint = EditText(this).apply {
            hint = "HTTPS AI endpoint ending in /enhance"
            setSingleLine(true)
            setTextColor(Color.WHITE)
            setHintTextColor(0xFF9295A8.toInt())
            setBackgroundColor(0xFF191B2B.toInt())
        }
        body.addView(endpoint)
        body.addView(actionButton("Enhance Photo") { enhance() }.apply {
            setBackgroundColor(0xFF7658E8.toInt())
        })
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(actionButton("Before / After") { togglePreview() },
            LinearLayout.LayoutParams(0, 54, 1f))
        actions.addView(actionButton("Save Result") { saveResult() },
            LinearLayout.LayoutParams(0, 54, 1f))
        body.addView(actions)
        status = TextView(this).apply {
            text = "Choose a photo to begin."
            textSize = 13f
            setTextColor(0xFFB8BCD0.toInt())
            setPadding(0, 14, 0, 8)
        }
        body.addView(status)
        body.addView(TextView(this).apply {
            text = "Online AI requires a compatible HTTPS backend. Free hosting may have usage limits and slow processing."
            textSize = 11f
            setTextColor(0xFF85899E.toInt())
        })
        scroll.addView(body)
        page.addView(scroll)
        setContentView(page)
    }

    private fun actionButton(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setTextColor(Color.WHITE)
        setBackgroundColor(0xFF20243A.toInt())
        setOnClickListener { action() }
    }

    private fun choosePhoto() {
        startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).apply { type = "image/*" }, 7)
    }

    @Deprecated("Deprecated in Android")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 7 && resultCode == RESULT_OK) {
            data?.data?.let { uri ->
                contentResolver.openInputStream(uri)?.use {
                    original = BitmapFactory.decodeStream(it)
                    enhanced = null
                    preview.setImageBitmap(original)
                    status.text = "Photo loaded. Connect your AI backend to enhance."
                }
            }
        }
    }

    private fun enhance() {
        val bitmap = original ?: run { status.text = "Choose a photo first."; return }
        val api = endpoint.text.toString().trim()
        if (!api.startsWith("https://") || !api.endsWith("/enhance")) {
            status.text = "Enter a valid HTTPS backend URL ending in /enhance."
            return
        }
        status.text = "Uploading photo for AI processing…"
        thread {
            try {
                val bytes = java.io.ByteArrayOutputStream().use { out ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
                    out.toByteArray()
                }
                val connection = (URL(api).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = 30000
                    readTimeout = 180000
                    setRequestProperty("Content-Type", "application/octet-stream")
                    setRequestProperty("X-Enhance-Mode", when (mode.selectedItemPosition) {
                        1 -> "upscale"
                        2 -> "denoise"
                        else -> "face"
                    })
                }
                connection.outputStream.use { it.write(bytes) }
                if (connection.responseCode !in 200..299) {
                    val message = connection.errorStream?.bufferedReader()?.readText() ?: "HTTP error"
                    throw IllegalStateException(message.take(200))
                }
                val result = connection.inputStream.use { it.readBytes() }
                val output = BitmapFactory.decodeByteArray(result, 0, result.size)
                    ?: throw IllegalStateException("AI server returned an invalid image")
                runOnUiThread {
                    enhanced = output
                    preview.setImageBitmap(output)
                    status.text = "AI enhancement complete. Save your result."
                }
                connection.disconnect()
            } catch (e: Exception) {
                runOnUiThread { status.text = "AI request failed: ${e.message}" }
            }
        }
    }

    private fun togglePreview() {
        val before = original ?: run { status.text = "Choose a photo first."; return }
        val after = enhanced ?: run { status.text = "Enhance the photo first."; return }
        val showingAfter = preview.tag == "after"
        preview.setImageBitmap(if (showingAfter) before else after)
        preview.tag = if (showingAfter) "before" else "after"
        status.text = if (showingAfter) "Original photo" else "Enhanced photo"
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
            contentResolver.openOutputStream(uri)?.use {
                bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it)
            }
            status.text = "Saved to Pictures/AI Photo Studio Pro."
        } catch (e: Exception) {
            status.text = "Save failed: ${e.message}"
        }
    }
}
