package com.example.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

data class ChatImageAttachment(
    val localPath: String,
    val jpegBytes: ByteArray,
    val mimeType: String = "image/jpeg",
    val displayName: String = "Gallery Photo"
)

/**
 * Lightweight, Play-Policy compliant image attachment processor.
 * Works with Android Photo Picker (PickVisualMedia) URIs with zero storage permissions,
 * downscales images to <=1024px to save mobile data/RAM, and stores compact previews.
 */
object ImageAttachmentHelper {

    private const val MAX_SEND_DIMENSION = 1024
    private const val MAX_PREVIEW_DIMENSION = 512

    suspend fun prepareFromUri(context: Context, uri: Uri): Result<ChatImageAttachment> =
        withContext(Dispatchers.IO) {
            runCatching {
                val resolver = context.applicationContext.contentResolver

                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                resolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, bounds)
                }
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                    error("Could not read selected image.")
                }

                val sampleSize = calculateInSampleSize(
                    bounds.outWidth,
                    bounds.outHeight,
                    MAX_SEND_DIMENSION
                )
                val decodeOpts = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }

                val decoded = resolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, decodeOpts)
                } ?: error("Failed to decode selected image.")

                val sendBitmap = scaleDownIfNeeded(decoded, MAX_SEND_DIMENSION)
                if (sendBitmap !== decoded) {
                    decoded.recycle()
                }

                val sendStream = ByteArrayOutputStream()
                sendBitmap.compress(Bitmap.CompressFormat.JPEG, 80, sendStream)
                val jpegBytes = sendStream.toByteArray()

                val previewBitmap = scaleDownIfNeeded(sendBitmap, MAX_PREVIEW_DIMENSION)
                val imagesDir = File(context.applicationContext.filesDir, "chat_images").apply {
                    mkdirs()
                }
                val previewFile = File(imagesDir, "img_${UUID.randomUUID()}.jpg")
                previewFile.outputStream().use { out ->
                    previewBitmap.compress(Bitmap.CompressFormat.JPEG, 78, out)
                }

                if (previewBitmap !== sendBitmap) {
                    previewBitmap.recycle()
                }
                sendBitmap.recycle()

                cleanupOldImages(imagesDir, maxFilesToKeep = 35)

                ChatImageAttachment(
                    localPath = previewFile.absolutePath,
                    jpegBytes = jpegBytes,
                    mimeType = "image/jpeg",
                    displayName = "Gallery Photo"
                )
            }
        }

    fun decodePreviewBitmap(localPath: String): Bitmap? {
        if (localPath.isBlank()) return null
        return runCatching {
            val file = File(localPath)
            if (!file.exists()) return null
            BitmapFactory.decodeFile(file.absolutePath)
        }.getOrNull()
    }

    fun deleteImageFile(localPath: String) {
        if (localPath.isBlank()) return
        runCatching {
            val file = File(localPath)
            if (file.exists()) file.delete()
        }
    }

    private fun calculateInSampleSize(width: Int, height: Int, maxDim: Int): Int {
        var inSampleSize = 1
        while (width / inSampleSize > maxDim * 2 || height / inSampleSize > maxDim * 2) {
            inSampleSize *= 2
        }
        return inSampleSize.coerceAtLeast(1)
    }

    private fun scaleDownIfNeeded(source: Bitmap, maxDim: Int): Bitmap {
        val w = source.width
        val h = source.height
        if (w <= maxDim && h <= maxDim) return source
        val ratio = minOf(maxDim.toFloat() / w, maxDim.toFloat() / h)
        val newW = (w * ratio).toInt().coerceAtLeast(1)
        val newH = (h * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, newW, newH, true)
    }

    private fun cleanupOldImages(dir: File, maxFilesToKeep: Int) {
        val files = dir.listFiles()?.sortedByDescending { it.lastModified() } ?: return
        if (files.size > maxFilesToKeep) {
            files.drop(maxFilesToKeep).forEach { runCatching { it.delete() } }
        }
    }
}
