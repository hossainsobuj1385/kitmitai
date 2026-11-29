package com.example.util

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.text.TextPaint
import androidx.core.content.FileProvider
import com.example.data.model.ChatMessage
import com.example.data.model.ChatSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object PdfExportService {

    private const val PAGE_WIDTH = 595 // A4 width in points
    private const val PAGE_HEIGHT = 842 // A4 height in points
    private const val MARGIN_H = 42f
    private const val MARGIN_TOP = 46f
    private const val MARGIN_BOTTOM = 44f
    private val CONTENT_WIDTH = PAGE_WIDTH - (MARGIN_H * 2)
    private val FILE_NAME_SANITIZE_REGEX = Regex("[^a-z0-9]+")
    private val HEADING_STRIP_REGEX = Regex("^#{1,6}\\s*")
    private val PDF_CODE_FENCE_REGEX = Regex("```[a-zA-Z0-9_+-]*\\n([\\s\\S]*?)```")

    fun cleanupExportCacheSync(
        context: Context,
        maxAgeMillis: Long = 3_600_000L,
        maxFilesToKeep: Int = 2
    ): Int {
        val exportsDir = File(context.cacheDir, "exports")
        if (!exportsDir.exists() || !exportsDir.isDirectory) return 0
        val files = exportsDir.listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() }
            ?: return 0
        val cutoff = System.currentTimeMillis() - maxAgeMillis
        var deleted = 0
        files.forEachIndexed { index, file ->
            if (index >= maxFilesToKeep || file.lastModified() < cutoff) {
                if (file.delete()) deleted++
            }
        }
        return deleted
    }

    suspend fun cleanupExportCache(
        context: Context,
        maxAgeMillis: Long = 3_600_000L,
        maxFilesToKeep: Int = 2
    ): Int = withContext(Dispatchers.IO) {
        cleanupExportCacheSync(context, maxAgeMillis, maxFilesToKeep)
    }

    fun suggestedExportFileName(session: ChatSession?, extension: String): String {
        val rawTitle = session?.title?.trim().orEmpty()
            .lowercase(Locale.US)
            .replace(FILE_NAME_SANITIZE_REGEX, "_")
            .trim('_')
            .take(28)
            .ifBlank { "kitmit_chat" }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        return "${rawTitle}_$stamp.$extension"
    }

    fun formatConversationAsText(
        session: ChatSession?,
        messages: List<ChatMessage>
    ): String {
        val title = session?.title?.ifBlank { "KitMit AI Chat" } ?: "KitMit AI Chat"
        val dateStr = SimpleDateFormat("MMM dd, yyyy • HH:mm", Locale.getDefault()).format(Date())
        return buildString {
            appendLine("========================================")
            appendLine(title)
            appendLine("Exported by KitMit AI • $dateStr")
            appendLine("========================================")
            appendLine()
            messages.forEachIndexed { index, msg ->
                val isUser = msg.role == "user"
                val header = if (isUser) {
                    "YOU"
                } else {
                    val modelLabel = listOf(msg.providerName, msg.modelUsed)
                        .filter { it.isNotBlank() }
                        .joinToString(" • ")
                    if (modelLabel.isNotBlank()) "KITMIT AI ($modelLabel)" else "KITMIT AI"
                }
                appendLine("[$header]")
                appendLine(msg.content.trim())
                if (msg.fallbackNote.isNotBlank()) {
                    appendLine("Note: ${msg.fallbackNote}")
                }
                if (index < messages.lastIndex) {
                    appendLine()
                    appendLine("----------------------------------------")
                    appendLine()
                }
            }
        }
    }

    suspend fun saveChatAsPdfToUri(
        context: Context,
        uri: Uri,
        session: ChatSession?,
        messages: List<ChatMessage>
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            require(messages.isNotEmpty()) { "No messages to export." }
            val title = session?.title?.ifBlank { "KitMit AI Chat" } ?: "KitMit AI Chat"
            context.contentResolver.openOutputStream(uri)?.use { out ->
                writePdfDocument(out, title, messages)
            } ?: error("Could not open destination file for writing.")
            Unit
        }
    }

    suspend fun saveChatAsTextToUri(
        context: Context,
        uri: Uri,
        session: ChatSession?,
        messages: List<ChatMessage>
    ): Result<Unit> {
        if (messages.isEmpty()) {
            return Result.failure(IllegalArgumentException("No messages to export."))
        }
        return saveTextContentToUri(
            context = context,
            uri = uri,
            content = formatConversationAsText(session, messages)
        )
    }

    suspend fun saveTextContentToUri(
        context: Context,
        uri: Uri,
        content: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            require(content.isNotEmpty()) { "Nothing to save." }
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(content.toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: error("Could not open destination file for writing.")
            Unit
        }
    }

    fun exportSingleMessagePdf(
        context: Context,
        message: ChatMessage,
        sessionTitle: String
    ): Result<File> {
        return runCatching {
            val pdfFile = renderPdf(
                context = context,
                fileNamePrefix = "kitmit_response",
                documentTitle = sessionTitle.ifBlank { "KitMit AI Response" },
                messages = listOf(message)
            )
            shareFile(context, pdfFile, "application/pdf", "Share AI Response PDF")
            pdfFile
        }
    }

    fun exportFullSessionPdf(
        context: Context,
        session: ChatSession?,
        messages: List<ChatMessage>
    ): Result<File> {
        return runCatching {
            require(messages.isNotEmpty()) { "No messages to export." }
            val pdfFile = renderPdf(
                context = context,
                fileNamePrefix = "kitmit_chat",
                documentTitle = session?.title?.ifBlank { "KitMit AI Chat" } ?: "KitMit AI Chat",
                messages = messages
            )
            shareFile(context, pdfFile, "application/pdf", "Share Chat Session PDF")
            pdfFile
        }
    }

    fun shareFullSessionText(
        context: Context,
        session: ChatSession?,
        messages: List<ChatMessage>
    ): Result<File> {
        return runCatching {
            require(messages.isNotEmpty()) { "No messages to export." }
            val exportsDir = File(context.cacheDir, "exports").apply { mkdirs() }
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val outFile = File(exportsDir, "kitmit_chat_$stamp.txt")
            outFile.writeText(formatConversationAsText(session, messages), Charsets.UTF_8)
            cleanupExportCacheSync(context, maxFilesToKeep = 2)
            shareFile(context, outFile, "text/plain", "Share Chat Session Text")
            outFile
        }
    }

    private fun shareFile(
        context: Context,
        file: File,
        mimeType: String,
        chooserTitle: String
    ) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.nameWithoutExtension)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(shareIntent, chooserTitle).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    private fun renderPdf(
        context: Context,
        fileNamePrefix: String,
        documentTitle: String,
        messages: List<ChatMessage>
    ): File {
        val exportsDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val outFile = File(exportsDir, "${fileNamePrefix}_$stamp.pdf")
        FileOutputStream(outFile).use { fos ->
            writePdfDocument(fos, documentTitle, messages)
        }
        cleanupExportCacheSync(context, maxFilesToKeep = 2)
        return outFile
    }

    private fun writePdfDocument(
        outputStream: OutputStream,
        documentTitle: String,
        messages: List<ChatMessage>
    ) {
        val document = PdfDocument()
        try {
            val dateStr = SimpleDateFormat("MMM dd, yyyy • HH:mm", Locale.getDefault()).format(Date())

            val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#08132F")
                textSize = 18f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val subtitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#475569")
                textSize = 10f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            }
            val rolePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#00796B")
                textSize = 11f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val userRolePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#4F46E5")
                textSize = 11f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#1E293B")
                textSize = 10.5f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            }
            val codePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#E6EDF3")
                textSize = 9.2f
                typeface = Typeface.MONOSPACE
            }
            val codeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#0D1117")
                style = Paint.Style.FILL
            }
            val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#CBD5E1")
                strokeWidth = 0.8f
            }
            val footerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#64748B")
                textSize = 8.5f
            }

            var pageNumber = 1
            var page = document.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create())
            var canvas = page.canvas
            var y = MARGIN_TOP

            fun startNewPage() {
                canvas.drawText("KitMit AI • Page $pageNumber", MARGIN_H, PAGE_HEIGHT - 20f, footerPaint)
                document.finishPage(page)
                pageNumber++
                page = document.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create())
                canvas = page.canvas
                y = MARGIN_TOP
            }

            fun ensureSpace(neededHeight: Float) {
                if (y + neededHeight > PAGE_HEIGHT - MARGIN_BOTTOM) {
                    startNewPage()
                }
            }

            // Document Header
            for (line in wrapText(documentTitle, titlePaint, CONTENT_WIDTH)) {
                ensureSpace(24f)
                canvas.drawText(line, MARGIN_H, y, titlePaint)
                y += 22f
            }
            canvas.drawText("Exported by KitMit AI • $dateStr", MARGIN_H, y, subtitlePaint)
            y += 12f
            canvas.drawLine(MARGIN_H, y, PAGE_WIDTH - MARGIN_H, y, dividerPaint)
            y += 18f

            for (msg in messages) {
                ensureSpace(34f)
                val isUser = msg.role == "user"
                val roleHeader = if (isUser) {
                    "YOU"
                } else {
                    val modelLabel = listOf(msg.providerName, msg.modelUsed)
                        .filter { it.isNotBlank() }
                        .joinToString(" • ")
                    if (modelLabel.isNotBlank()) "KITMIT AI ($modelLabel)" else "KITMIT AI"
                }
                canvas.drawText(roleHeader, MARGIN_H, y, if (isUser) userRolePaint else rolePaint)
                y += 15f

                val segments = splitMarkdownForPdf(msg.content)
                for (segment in segments) {
                    if (segment.isCode) {
                        val codeLines = segment.text.lines().flatMap { rawLine ->
                            if (rawLine.isEmpty()) listOf("") else wrapText(rawLine, codePaint, CONTENT_WIDTH - 20f)
                        }
                        val lineHeight = 13f
                        var idx = 0
                        while (idx < codeLines.size) {
                            val remainingOnPage = ((PAGE_HEIGHT - MARGIN_BOTTOM - y - 16f) / lineHeight).toInt()
                            if (remainingOnPage <= 1) {
                                startNewPage()
                                continue
                            }
                            val chunkCount = minOf(remainingOnPage, codeLines.size - idx)
                            val chunk = codeLines.subList(idx, idx + chunkCount)
                            val boxHeight = (chunk.size * lineHeight) + 14f
                            val rect = RectF(MARGIN_H, y - 4f, PAGE_WIDTH - MARGIN_H, y - 4f + boxHeight)
                            canvas.drawRoundRect(rect, 6f, 6f, codeBgPaint)
                            var codeY = y + 9f
                            for (cl in chunk) {
                                canvas.drawText(cl, MARGIN_H + 10f, codeY, codePaint)
                                codeY += lineHeight
                            }
                            y += boxHeight + 6f
                            idx += chunkCount
                        }
                    } else {
                        val paragraphs = segment.text.lines()
                        for (para in paragraphs) {
                            if (para.isBlank()) {
                                y += 7f
                                continue
                            }
                            val cleanPara = para
                                .replace(HEADING_STRIP_REGEX, "")
                                .replace("**", "")
                                .replace("__", "")
                                .replace("`", "")
                            val wrapped = wrapText(cleanPara, bodyPaint, CONTENT_WIDTH)
                            for (wl in wrapped) {
                                ensureSpace(15f)
                                canvas.drawText(wl, MARGIN_H, y, bodyPaint)
                                y += 14.5f
                            }
                        }
                    }
                }

                if (msg.fallbackNote.isNotBlank()) {
                    ensureSpace(14f)
                    canvas.drawText(msg.fallbackNote, MARGIN_H, y, subtitlePaint)
                    y += 14f
                }

                y += 8f
                ensureSpace(14f)
                canvas.drawLine(MARGIN_H, y, PAGE_WIDTH - MARGIN_H, y, dividerPaint)
                y += 16f
            }

            canvas.drawText("KitMit AI • Page $pageNumber", MARGIN_H, PAGE_HEIGHT - 20f, footerPaint)
            document.finishPage(page)
            document.writeTo(outputStream)
            outputStream.flush()
        } finally {
            document.close()
        }
    }

    private data class PdfSegment(val text: String, val isCode: Boolean)

    private fun splitMarkdownForPdf(markdown: String): List<PdfSegment> {
        val result = mutableListOf<PdfSegment>()
        var lastIndex = 0
        for (match in PDF_CODE_FENCE_REGEX.findAll(markdown)) {
            if (match.range.first > lastIndex) {
                result.add(PdfSegment(markdown.substring(lastIndex, match.range.first), isCode = false))
            }
            result.add(PdfSegment(match.groupValues[1].trimEnd(), isCode = true))
            lastIndex = match.range.last + 1
        }
        if (lastIndex < markdown.length) {
            result.add(PdfSegment(markdown.substring(lastIndex), isCode = false))
        }
        return result
    }

    private fun wrapText(text: String, paint: TextPaint, maxWidth: Float): List<String> {
        if (text.isEmpty()) return listOf("")
        val lines = mutableListOf<String>()
        var start = 0
        while (start < text.length) {
            val count = paint.breakText(text, start, text.length, true, maxWidth, null)
            if (count <= 0) break
            var end = start + count
            if (end < text.length) {
                val lastSpace = text.lastIndexOf(' ', end - 1)
                if (lastSpace > start) {
                    end = lastSpace + 1
                }
            }
            lines.add(text.substring(start, end).trimEnd())
            start = end
        }
        return lines
    }
}
