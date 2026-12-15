package com.aiphotostudio.pro

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

object ModelManager {
    fun modelFile(context: Context, model: ModelArchitecture) =
        File(File(context.noBackupFilesDir, "models").apply { mkdirs() }, model.fileName)

    fun isDownloaded(context: Context, model: ModelArchitecture) =
        modelFile(context, model).let { it.exists() && it.length() == model.fileSizeBytes }

    suspend fun download(
        context: Context,
        model: ModelArchitecture,
        onProgress: (Int) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val target = modelFile(context, model)
        val temp = File(target.parentFile, "${model.fileName}.download")
        var lastError: Exception? = null

        // Preserve partial bytes and resume with HTTP Range after connection drops.
        for (attempt in 1..5) {
            var connection: HttpURLConnection? = null
            try {
                var offset = if (temp.exists()) temp.length() else 0L
                if (offset >= model.fileSizeBytes) {
                    if (offset > model.fileSizeBytes) temp.delete()
                    offset = if (temp.exists()) temp.length() else 0L
                }

                connection = (URL(model.downloadUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 30000
                    readTimeout = 120000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "AI-Photo-Studio-Pro")
                    setRequestProperty("Accept-Encoding", "identity")
                    if (offset > 0L) setRequestProperty("Range", "bytes=$offset-")
                }
                val code = connection.responseCode
                if (code !in 200..299) throw IOException("Model download failed: HTTP $code")

                // If the host ignores Range and sends a full 200 response, restart
                // the temp file rather than corrupting it by appending duplicate data.
                val append = offset > 0L && code == HttpURLConnection.HTTP_PARTIAL
                if (offset > 0L && !append) offset = 0L

                val digest = MessageDigest.getInstance("SHA-256")
                if (append) {
                    temp.inputStream().use { input ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            digest.update(buffer, 0, n)
                        }
                    }
                }

                var received = offset
                // Stream the response using the correct append/truncate mode.
                connection.inputStream.use { input ->
                    java.io.FileOutputStream(temp, append).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                            digest.update(buffer, 0, count)
                            received += count
                            onProgress(((received * 100) / model.fileSizeBytes).toInt().coerceIn(0, 100))
                        }
                        output.fd.sync()
                    }
                }

                if (received != model.fileSizeBytes) {
                    throw IOException("Download incomplete: $received / ${model.fileSizeBytes} bytes")
                }
                val hash = digest.digest().joinToString("") { "%02x".format(it) }
                if (!hash.equals(model.sha256, true)) {
                    temp.delete()
                    throw IOException("Model integrity check failed. Partial download discarded.")
                }

                if (target.exists()) target.delete()
                if (!temp.renameTo(target)) {
                    temp.copyTo(target, overwrite = true)
                    temp.delete()
                }
                onProgress(100)
                return@withContext target
            } catch (e: Exception) {
                lastError = e
                if (e.message?.contains("integrity check", ignoreCase = true) == true) {
                    temp.delete()
                    throw e
                }
                if (attempt == 5) break
                delay(attempt * 1500L)
            } finally {
                connection?.disconnect()
            }
        }
        throw IOException(
            "Download interrupted after 5 attempts. Tap download again to resume. ${lastError?.message ?: ""}",
            lastError
        )
    }
}
