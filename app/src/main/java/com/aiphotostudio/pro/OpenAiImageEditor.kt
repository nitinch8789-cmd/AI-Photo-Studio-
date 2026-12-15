package com.aiphotostudio.pro
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

object OpenAiImageEditor {
    private const val ENDPOINT = "https://api.openai.com/v1/images/edits"
    private const val MODEL = "gpt-image-2.5-sunburst"
    fun edit(bitmap: Bitmap, prompt: String, apiKey: String): Bitmap {
        val boundary = "----AIPhotoStudio${UUID.randomUUID()}"
        val connection = (URL(ENDPOINT).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; connectTimeout = 60000; readTimeout = 300000; doOutput = true
            setRequestProperty("Authorization", "Bearer $apiKey")
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            setRequestProperty("Accept", "application/json")
        }
        try {
            DataOutputStream(connection.outputStream).use { out ->
                fun field(name: String, value: String) {
                    out.writeBytes("--$boundary\r\n")
                    out.writeBytes("Content-Disposition: form-data; name=\"$name\"\r\n\r\n")
                    out.write(value.toByteArray(Charsets.UTF_8)); out.writeBytes("\r\n")
                }
                field("model", MODEL); field("prompt", prompt); field("quality", "high"); field("output_format", "png")
                out.writeBytes("--$boundary\r\n")
                out.writeBytes("Content-Disposition: form-data; name=\"image\"; filename=\"photo.jpg\"\r\n")
                out.writeBytes("Content-Type: image/jpeg\r\n\r\n")
                val bytes = ByteArrayOutputStream().use { stream ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 92, stream); stream.toByteArray()
                }
                out.write(bytes); out.writeBytes("\r\n--$boundary--\r\n"); out.flush()
            }
            val code = connection.responseCode
            val response = (if (code in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) {
                val message = try { JSONObject(response).optJSONObject("error")?.optString("message") } catch (_: Exception) { null }
                throw IllegalStateException(message?.takeIf { it.isNotBlank() } ?: "OpenAI request failed (HTTP $code)")
            }
            val encoded = JSONObject(response).getJSONArray("data").getJSONObject(0).getString("b64_json")
            val image = Base64.decode(encoded, Base64.DEFAULT)
            return BitmapFactory.decodeByteArray(image, 0, image.size) ?: throw IllegalStateException("Invalid image returned")
        } finally { connection.disconnect() }
    }
}