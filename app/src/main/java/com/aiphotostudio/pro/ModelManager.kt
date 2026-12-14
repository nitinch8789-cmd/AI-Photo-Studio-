package com.aiphotostudio.pro

import android.content.Context
import kotlinx.coroutines.Dispatchers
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
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(model.downloadUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20000
                readTimeout = 60000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "AI-Photo-Studio-Pro")
            }
            if (connection.responseCode !in 200..299) {
                throw IOException("Model download failed: HTTP ${connection.responseCode}")
            }
            val total = connection.contentLengthLong.takeIf { it > 0 } ?: model.fileSizeBytes
            val digest = MessageDigest.getInstance("SHA-256")
            var received = 0L
            connection.inputStream.use { input ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        digest.update(buffer, 0, count)
                        received += count
                        onProgress(((received * 100) / total).toInt().coerceIn(0, 100))
                    }
                }
            }
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            if (received != model.fileSizeBytes || !hash.equals(model.sha256, true)) {
                throw IOException("Model integrity check failed. Please download again.")
            }
            if (target.exists()) target.delete()
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
            target
        } catch (e: Exception) {
            temp.delete()
            throw e
        } finally {
            connection?.disconnect()
        }
    }
}
