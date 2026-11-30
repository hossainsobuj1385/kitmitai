package com.example.util

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.print.pdf.PrintedPdfDocument
import android.text.TextPaint
import androidx.core.content.FileProvider
import com.example.data.model.ChatMessage
import com.example.data.model.ChatSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object PdfExportService {

    internal const val DEFAULT_PAGE_WIDTH = 595 // A4 width in points (1/72 inch)
    internal const val DEFAULT_PAGE_HEIGHT = 842 // A4 height in points (1/72 inch)
    private const val MARGIN_H = 42f
    private const val MARGIN_TOP = 46f
    private const val MARGIN_BOTTOM = 44f
    private val FILE_NAME_SANITIZE_REGEX = Regex("[^a-z0-9]+")
    private val CODE_FENCE_OPEN_REGEX = Regex("^```([a-zA-Z0-9_+.-]*)\\s*$")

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
                if (msg.localImagePath.isNotBlank()) {
                    appendLine("[Attached Gallery Photo]")
                }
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

    /**
     * Converts the current active chat thread into a structured PDF document using
     * Android's Printing framework ([PrintManager] + [PrintDocumentAdapter] + [PrintedPdfDocument]),
     * allowing native print preview, printing, or "Save as PDF" while preserving all text and code blocks.
     */
    fun printActiveChatPdf(
        context: Context,
        session: ChatSession?,
        messages: List<ChatMessage>
    ): Result<Unit> = runCatching {
        require(messages.isNotEmpty()) { "No messages to print or export as PDF." }
        val hostContext = context.findActivity() ?: context
        val printManager = hostContext.getSystemService(Context.PRINT_SERVICE) as? PrintManager
            ?: error("Android Print service is unavailable on this device.")
        val title = session?.title?.ifBlank { "KitMit AI Chat" } ?: "KitMit AI Chat"
        val jobName = "KitMit AI - ${title.take(36)}"
        val adapter = ChatThreadPrintDocumentAdapter(
            context = hostContext,
            documentTitle = title,
            messages = messages
        )
        val attributes = PrintAttributes.Builder()
            .setMediaSize(PrintAttributes.MediaSize.ISO_A4)
            .setColorMode(PrintAttributes.COLOR_MODE_COLOR)
            .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
            .build()
        printManager.print(jobName, adapter, attributes)
    }.map { }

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

    internal fun writePdfDocument(
        outputStream: OutputStream,
        documentTitle: String,
        messages: List<ChatMessage>,
        pageWidth: Int = DEFAULT_PAGE_WIDTH,
        pageHeight: Int = DEFAULT_PAGE_HEIGHT
    ) {
        val document = PdfDocument()
        try {
            val dateStr = SimpleDateFormat("MMM dd, yyyy • HH:mm", Locale.getDefault()).format(Date())
            val paints = PdfPaintPalette()
            val pages = planPdfPages(
                documentTitle = documentTitle,
                messages = messages,
                pageWidth = pageWidth,
                pageHeight = pageHeight,
                dateStr = dateStr,
                paints = paints
            )
            pages.forEachIndexed { index, plannedPage ->
                val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, index + 1).create()
                val page = document.startPage(pageInfo)
                drawPlannedPage(
                    canvas = page.canvas,
                    plannedPage = plannedPage,
                    pageIndex = index,
                    totalPages = pages.size,
                    pageWidth = pageWidth,
                    pageHeight = pageHeight,
                    paints = paints
                )
                document.finishPage(page)
            }
            document.writeTo(outputStream)
            outputStream.flush()
        } finally {
            document.close()
        }
    }

    internal data class PdfSegment(
        val text: String,
        val isCode: Boolean,
        val language: String = ""
    )

    internal sealed interface PdfDrawCommand {
        data class TextLine(val text: String, val x: Float, val y: Float, val kind: TextKind) : PdfDrawCommand
        data class QuoteBar(val x: Float, val topY: Float, val bottomY: Float) : PdfDrawCommand
        data class CodeBlock(
            val topY: Float,
            val height: Float,
            val headerLabel: String,
            val lines: List<String>,
            val firstLineY: Float,
            val lineHeight: Float
        ) : PdfDrawCommand

        data class Divider(val y: Float) : PdfDrawCommand
        data class PhotoPreview(val imagePath: String, val topY: Float, val width: Float, val height: Float) : PdfDrawCommand
    }

    internal enum class TextKind {
        TITLE,
        SUBTITLE,
        USER_ROLE,
        ASSISTANT_ROLE,
        HEADING_LG,
        HEADING_MD,
        BODY,
        QUOTE,
        NOTE
    }

    internal data class PlannedPdfPage(val commands: List<PdfDrawCommand>)

    internal class PdfPaintPalette {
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
        val assistantRolePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#00796B")
            textSize = 11f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val userRolePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#4F46E5")
            textSize = 11f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val headingLgPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 13.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val headingMdPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 11.8f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1E293B")
            textSize = 10.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val quotePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#334155")
            textSize = 10.2f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.ITALIC)
        }
        val codePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#E6EDF3")
            textSize = 9.0f
            typeface = Typeface.MONOSPACE
        }
        val codeHeaderPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#94A3B8")
            textSize = 8.0f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        val codeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0D1117")
            style = Paint.Style.FILL
        }
        val codeHeaderBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#161B22")
            style = Paint.Style.FILL
        }
        val codeBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#30363D")
            style = Paint.Style.STROKE
            strokeWidth = 0.8f
        }
        val quoteBarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#00796B")
            strokeWidth = 2.2f
        }
        val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CBD5E1")
            strokeWidth = 0.8f
        }
        val footerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#64748B")
            textSize = 8.5f
        }

        fun paintFor(kind: TextKind): TextPaint = when (kind) {
            TextKind.TITLE -> titlePaint
            TextKind.SUBTITLE, TextKind.NOTE -> subtitlePaint
            TextKind.USER_ROLE -> userRolePaint
            TextKind.ASSISTANT_ROLE -> assistantRolePaint
            TextKind.HEADING_LG -> headingLgPaint
            TextKind.HEADING_MD -> headingMdPaint
            TextKind.BODY -> bodyPaint
            TextKind.QUOTE -> quotePaint
        }
    }

    internal fun planPdfPages(
        documentTitle: String,
        messages: List<ChatMessage>,
        pageWidth: Int,
        pageHeight: Int,
        dateStr: String,
        paints: PdfPaintPalette = PdfPaintPalette()
    ): List<PlannedPdfPage> {
        val contentWidth = (pageWidth - (MARGIN_H * 2)).coerceAtLeast(180f)
        val maxY = pageHeight - MARGIN_BOTTOM

        val pages = mutableListOf<PlannedPdfPage>()
        var currentCommands = mutableListOf<PdfDrawCommand>()
        var y = MARGIN_TOP

        fun startNewPage() {
            pages.add(PlannedPdfPage(currentCommands))
            currentCommands = mutableListOf()
            y = MARGIN_TOP
        }

        fun ensureSpace(neededHeight: Float) {
            if (y + neededHeight > maxY) {
                startNewPage()
            }
        }

        // Document Header
        for (line in wrapText(documentTitle, paints.titlePaint, contentWidth)) {
            ensureSpace(24f)
            currentCommands.add(PdfDrawCommand.TextLine(line, MARGIN_H, y, TextKind.TITLE))
            y += 22f
        }
        ensureSpace(18f)
        currentCommands.add(PdfDrawCommand.TextLine("Exported by KitMit AI • $dateStr", MARGIN_H, y, TextKind.SUBTITLE))
        y += 12f
        currentCommands.add(PdfDrawCommand.Divider(y))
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
            currentCommands.add(
                PdfDrawCommand.TextLine(
                    text = roleHeader,
                    x = MARGIN_H,
                    y = y,
                    kind = if (isUser) TextKind.USER_ROLE else TextKind.ASSISTANT_ROLE
                )
            )
            y += 15f

            if (msg.localImagePath.isNotBlank()) {
                val dims = readBoundedImageDimensions(msg.localImagePath, maxWidth = 170f, maxHeight = 110f)
                if (dims != null) {
                    ensureSpace(dims.second + 20f)
                    currentCommands.add(PdfDrawCommand.TextLine("[Attached Gallery Photo]", MARGIN_H, y, TextKind.SUBTITLE))
                    y += 8f
                    currentCommands.add(PdfDrawCommand.PhotoPreview(msg.localImagePath, y, dims.first, dims.second))
                    y += dims.second + 12f
                } else {
                    ensureSpace(15f)
                    currentCommands.add(PdfDrawCommand.TextLine("[Attached Gallery Photo]", MARGIN_H, y, TextKind.SUBTITLE))
                    y += 14f
                }
            }

            val segments = splitMarkdownForPdf(msg.content)
            for (segment in segments) {
                if (segment.isCode) {
                    val codeLines = segment.text.lines().flatMap { rawLine ->
                        if (rawLine.isEmpty()) listOf("") else wrapText(rawLine, paints.codePaint, contentWidth - 20f)
                    }.ifEmpty { listOf("") }
                    val lineHeight = 13f
                    val headerBarHeight = 18f
                    val bottomPad = 8f
                    var idx = 0
                    while (idx < codeLines.size) {
                        val available = maxY - y
                        val remainingLinesOnPage = ((available - headerBarHeight - bottomPad - 8f) / lineHeight).toInt()
                        if (remainingLinesOnPage <= 0) {
                            startNewPage()
                            continue
                        }
                        val chunkCount = minOf(remainingLinesOnPage, codeLines.size - idx)
                        val chunk = codeLines.subList(idx, idx + chunkCount)
                        val boxTop = y - 4f
                        val boxHeight = headerBarHeight + (chunk.size * lineHeight) + bottomPad
                        val baseLang = segment.language.ifBlank { "CODE" }.uppercase(Locale.US)
                        val headerLabel = if (idx == 0) baseLang else "$baseLang (cont.)"
                        currentCommands.add(
                            PdfDrawCommand.CodeBlock(
                                topY = boxTop,
                                height = boxHeight,
                                headerLabel = headerLabel,
                                lines = chunk,
                                firstLineY = boxTop + headerBarHeight + 10f,
                                lineHeight = lineHeight
                            )
                        )
                        y = boxTop + boxHeight + 10f
                        idx += chunkCount
                    }
                } else {
                    val paragraphs = segment.text.lines()
                    for (rawPara in paragraphs) {
                        val trimmed = rawPara.trimStart()
                        if (trimmed.isEmpty()) {
                            y += 7f
                            continue
                        }
                        val (kind, xOffset, textForRender) = when {
                            trimmed.startsWith("# ") -> Triple(
                                TextKind.HEADING_LG,
                                MARGIN_H,
                                cleanInlineMarkdown(trimmed.removePrefix("# "))
                            )

                            trimmed.startsWith("## ") -> Triple(
                                TextKind.HEADING_LG,
                                MARGIN_H,
                                cleanInlineMarkdown(trimmed.removePrefix("## "))
                            )

                            trimmed.startsWith("### ") -> Triple(
                                TextKind.HEADING_MD,
                                MARGIN_H,
                                cleanInlineMarkdown(trimmed.removePrefix("### "))
                            )

                            trimmed.startsWith("> ") -> Triple(
                                TextKind.QUOTE,
                                MARGIN_H + 10f,
                                cleanInlineMarkdown(trimmed.removePrefix("> "))
                            )

                            trimmed.startsWith("- ") || trimmed.startsWith("* ") -> Triple(
                                TextKind.BODY,
                                MARGIN_H + 8f,
                                "• ${cleanInlineMarkdown(trimmed.drop(2))}"
                            )

                            else -> Triple(
                                TextKind.BODY,
                                MARGIN_H,
                                cleanInlineMarkdown(rawPara)
                            )
                        }
                        val paint = paints.paintFor(kind)
                        val availableWidth = (contentWidth - (xOffset - MARGIN_H)).coerceAtLeast(100f)
                        val stepY = when (kind) {
                            TextKind.HEADING_LG -> 18f
                            TextKind.HEADING_MD -> 16f
                            else -> 14.5f
                        }
                        val wrapped = wrapText(textForRender, paint, availableWidth)
                        for (wl in wrapped) {
                            ensureSpace(stepY + 2f)
                            if (kind == TextKind.QUOTE) {
                                currentCommands.add(PdfDrawCommand.QuoteBar(MARGIN_H + 3f, y - 10f, y + 3f))
                            }
                            currentCommands.add(PdfDrawCommand.TextLine(wl, xOffset, y, kind))
                            y += stepY
                        }
                    }
                }
            }

            if (msg.fallbackNote.isNotBlank()) {
                for (noteLine in wrapText(msg.fallbackNote, paints.subtitlePaint, contentWidth)) {
                    ensureSpace(14f)
                    currentCommands.add(PdfDrawCommand.TextLine(noteLine, MARGIN_H, y, TextKind.NOTE))
                    y += 14f
                }
            }

            y += 8f
            ensureSpace(14f)
            currentCommands.add(PdfDrawCommand.Divider(y))
            y += 16f
        }

        pages.add(PlannedPdfPage(currentCommands))
        return pages
    }

    private fun drawPlannedPage(
        canvas: Canvas,
        plannedPage: PlannedPdfPage,
        pageIndex: Int,
        totalPages: Int,
        pageWidth: Int,
        pageHeight: Int,
        paints: PdfPaintPalette
    ) {
        val rightEdge = pageWidth - MARGIN_H
        for (cmd in plannedPage.commands) {
            when (cmd) {
                is PdfDrawCommand.TextLine -> {
                    canvas.drawText(cmd.text, cmd.x, cmd.y, paints.paintFor(cmd.kind))
                }

                is PdfDrawCommand.QuoteBar -> {
                    canvas.drawLine(cmd.x, cmd.topY, cmd.x, cmd.bottomY, paints.quoteBarPaint)
                }

                is PdfDrawCommand.CodeBlock -> {
                    val rect = RectF(MARGIN_H, cmd.topY, rightEdge, cmd.topY + cmd.height)
                    canvas.drawRoundRect(rect, 6f, 6f, paints.codeBgPaint)
                    val headerRect = RectF(MARGIN_H, cmd.topY, rightEdge, cmd.topY + 18f)
                    canvas.drawRoundRect(headerRect, 6f, 6f, paints.codeHeaderBgPaint)
                    canvas.drawText(cmd.headerLabel, MARGIN_H + 10f, cmd.topY + 12f, paints.codeHeaderPaint)
                    canvas.drawRoundRect(rect, 6f, 6f, paints.codeBorderPaint)
                    var codeY = cmd.firstLineY
                    for (cl in cmd.lines) {
                        canvas.drawText(cl, MARGIN_H + 10f, codeY, paints.codePaint)
                        codeY += cmd.lineHeight
                    }
                }

                is PdfDrawCommand.Divider -> {
                    canvas.drawLine(MARGIN_H, cmd.y, rightEdge, cmd.y, paints.dividerPaint)
                }

                is PdfDrawCommand.PhotoPreview -> {
                    val bmp = decodeScaledBitmapForPdf(cmd.imagePath, cmd.width.toInt(), cmd.height.toInt())
                    if (bmp != null) {
                        val dst = RectF(MARGIN_H, cmd.topY, MARGIN_H + cmd.width, cmd.topY + cmd.height)
                        canvas.drawBitmap(bmp, null, dst, null)
                        bmp.recycle()
                    }
                }
            }
        }
        canvas.drawText(
            "KitMit AI • Page ${pageIndex + 1} of $totalPages",
            MARGIN_H,
            pageHeight - 20f,
            paints.footerPaint
        )
    }

    internal fun splitMarkdownForPdf(markdown: String): List<PdfSegment> {
        if (markdown.isEmpty()) return emptyList()
        val result = mutableListOf<PdfSegment>()
        val proseBuffer = StringBuilder()
        val codeBuffer = StringBuilder()
        var inCodeBlock = false
        var currentLang = ""

        fun flushProse() {
            if (proseBuffer.isNotEmpty()) {
                result.add(PdfSegment(text = proseBuffer.toString(), isCode = false))
                proseBuffer.clear()
            }
        }

        fun flushCode() {
            val codeText = codeBuffer.toString().trimEnd('\n', '\r')
            result.add(PdfSegment(text = codeText, isCode = true, language = currentLang))
            codeBuffer.clear()
            currentLang = ""
        }

        val lines = markdown.lines()
        for (line in lines) {
            val trimmed = line.trim()
            if (!inCodeBlock) {
                val openMatch = CODE_FENCE_OPEN_REGEX.matchEntire(trimmed)
                if (openMatch != null) {
                    flushProse()
                    inCodeBlock = true
                    currentLang = openMatch.groupValues[1].trim()
                } else {
                    if (proseBuffer.isNotEmpty()) proseBuffer.append('\n')
                    proseBuffer.append(line)
                }
            } else {
                if (trimmed == "```") {
                    flushCode()
                    inCodeBlock = false
                } else {
                    if (codeBuffer.isNotEmpty()) codeBuffer.append('\n')
                    codeBuffer.append(line)
                }
            }
        }

        if (inCodeBlock) {
            // Preserve unclosed trailing code fence so generated/partial code blocks never get lost
            flushCode()
        } else {
            flushProse()
        }
        return result
    }

    private fun cleanInlineMarkdown(raw: String): String =
        raw.replace("**", "").replace("__", "").replace("`", "")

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

    private fun readBoundedImageDimensions(
        imagePath: String,
        maxWidth: Float,
        maxHeight: Float
    ): Pair<Float, Float>? {
        val file = File(imagePath)
        if (!file.exists()) return null
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opts)
        if (opts.outWidth <= 0 || opts.outHeight <= 0) return null
        val ratio = minOf(maxWidth / opts.outWidth, maxHeight / opts.outHeight, 1f)
        return (opts.outWidth * ratio) to (opts.outHeight * ratio)
    }

    private fun decodeScaledBitmapForPdf(imagePath: String, targetW: Int, targetH: Int): Bitmap? {
        val file = File(imagePath)
        if (!file.exists()) return null
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (bounds.outWidth / sample > targetW * 2 || bounds.outHeight / sample > targetH * 2) {
                sample *= 2
            }
            BitmapFactory.decodeFile(
                file.absolutePath,
                BitmapFactory.Options().apply { inSampleSize = sample.coerceAtLeast(1) }
            )
        }.getOrNull()
    }

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

    /**
     * Android Printing Framework [PrintDocumentAdapter] backed by [PrintedPdfDocument],
     * rendering structured chat threads with preserved prose, headings, and syntax code blocks.
     */
    class ChatThreadPrintDocumentAdapter(
        private val context: Context,
        private val documentTitle: String,
        private val messages: List<ChatMessage>
    ) : PrintDocumentAdapter() {

        private val dateStr = SimpleDateFormat("MMM dd, yyyy • HH:mm", Locale.getDefault()).format(Date())
        private val paints = PdfPaintPalette()
        private var currentAttributes: PrintAttributes? = null
        private var pageWidth: Int = DEFAULT_PAGE_WIDTH
        private var pageHeight: Int = DEFAULT_PAGE_HEIGHT
        private var plannedPages: List<PlannedPdfPage> = emptyList()

        override fun onLayout(
            oldAttributes: PrintAttributes?,
            newAttributes: PrintAttributes,
            cancellationSignal: CancellationSignal?,
            callback: LayoutResultCallback,
            extras: Bundle?
        ) {
            if (cancellationSignal?.isCanceled == true) {
                callback.onLayoutCancelled()
                return
            }

            val (info, layoutChanged) = layoutDocument(newAttributes)
            callback.onLayoutFinished(info, layoutChanged)
        }

        internal fun layoutDocument(newAttributes: PrintAttributes): Pair<PrintDocumentInfo, Boolean> {
            val media = newAttributes.mediaSize
            pageWidth = if (media != null && media.widthMils > 0) {
                (media.widthMils * 72f / 1000f).toInt().coerceAtLeast(300)
            } else {
                DEFAULT_PAGE_WIDTH
            }
            pageHeight = if (media != null && media.heightMils > 0) {
                (media.heightMils * 72f / 1000f).toInt().coerceAtLeast(400)
            } else {
                DEFAULT_PAGE_HEIGHT
            }

            plannedPages = planPdfPages(
                documentTitle = documentTitle,
                messages = messages,
                pageWidth = pageWidth,
                pageHeight = pageHeight,
                dateStr = dateStr,
                paints = paints
            )

            val layoutChanged = currentAttributes != newAttributes
            currentAttributes = newAttributes

            val cleanName = documentTitle.trim()
                .lowercase(Locale.US)
                .replace(FILE_NAME_SANITIZE_REGEX, "_")
                .trim('_')
                .take(32)
                .ifBlank { "kitmit_chat" } + ".pdf"

            val info = PrintDocumentInfo.Builder(cleanName)
                .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                .setPageCount(plannedPages.size.coerceAtLeast(1))
                .build()

            return info to layoutChanged
        }

        override fun onWrite(
            pageRanges: Array<out PageRange>,
            destination: ParcelFileDescriptor,
            cancellationSignal: CancellationSignal?,
            callback: WriteResultCallback
        ) {
            try {
                val writtenRanges = writePagesToDescriptor(pageRanges, destination, cancellationSignal)
                if (writtenRanges == null) {
                    callback.onWriteCancelled()
                } else {
                    callback.onWriteFinished(writtenRanges)
                }
            } catch (e: IOException) {
                callback.onWriteFailed(e.localizedMessage ?: "Failed to write PDF document.")
            } catch (e: Exception) {
                callback.onWriteFailed(e.localizedMessage ?: "Unexpected PDF print error.")
            }
        }

        internal fun writePagesToDescriptor(
            pageRanges: Array<out PageRange>,
            destination: ParcelFileDescriptor,
            cancellationSignal: CancellationSignal? = null
        ): Array<PageRange>? {
            val attrs = currentAttributes ?: PrintAttributes.Builder()
                .setMediaSize(PrintAttributes.MediaSize.ISO_A4)
                .setColorMode(PrintAttributes.COLOR_MODE_COLOR)
                .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
                .build()

            val doc = PrintedPdfDocument(context, attrs)
            val totalPages = plannedPages.size
            val writtenIndices = mutableListOf<Int>()

            try {
                for (i in 0 until totalPages) {
                    if (!containsPage(pageRanges, i)) continue
                    if (cancellationSignal?.isCanceled == true) {
                        return null
                    }
                    val page = doc.startPage(i)
                    drawPlannedPage(
                        canvas = page.canvas,
                        plannedPage = plannedPages[i],
                        pageIndex = i,
                        totalPages = totalPages,
                        pageWidth = pageWidth,
                        pageHeight = pageHeight,
                        paints = paints
                    )
                    doc.finishPage(page)
                    writtenIndices.add(i)
                }

                FileOutputStream(destination.fileDescriptor).use { out ->
                    doc.writeTo(out)
                    out.flush()
                }
                return computeWrittenPageRanges(writtenIndices)
            } finally {
                doc.close()
            }
        }

        override fun onFinish() {
            plannedPages = emptyList()
            super.onFinish()
        }

        private fun containsPage(pageRanges: Array<out PageRange>, pageIndex: Int): Boolean {
            return pageRanges.any { range ->
                pageIndex >= range.start && pageIndex <= range.end
            }
        }

        private fun computeWrittenPageRanges(writtenIndices: List<Int>): Array<PageRange> {
            if (writtenIndices.isEmpty()) return emptyArray()
            val ranges = mutableListOf<PageRange>()
            var rangeStart = writtenIndices.first()
            var rangeEnd = rangeStart
            for (idx in 1 until writtenIndices.size) {
                val current = writtenIndices[idx]
                if (current == rangeEnd + 1) {
                    rangeEnd = current
                } else {
                    ranges.add(PageRange(rangeStart, rangeEnd))
                    rangeStart = current
                    rangeEnd = current
                }
            }
            ranges.add(PageRange(rangeStart, rangeEnd))
            return ranges.toTypedArray()
        }
    }
}
