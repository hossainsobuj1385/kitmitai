package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.CodeBorder
import com.example.ui.theme.CodeCanvasBg
import com.example.ui.theme.CodeComment
import com.example.ui.theme.CodeHeaderBg
import com.example.ui.theme.CodeKeyword
import com.example.ui.theme.CodeNumber
import com.example.ui.theme.CodePlain
import com.example.ui.theme.CodeString
import com.example.ui.theme.CodeType
import com.example.ui.theme.JetBrainsMonoFontFamily
import kotlinx.coroutines.delay

sealed interface MarkdownBlock {
    data class Prose(val text: String) : MarkdownBlock
    data class Code(val language: String, val code: String) : MarkdownBlock
}

@Composable
fun MarkdownMessageContent(
    markdown: String,
    textColor: Color,
    modifier: Modifier = Modifier,
    onDownloadCode: ((suggestedFileName: String, code: String) -> Unit)? = null,
    onRunWebApp: ((title: String, html: String) -> Unit)? = null
) {
    val blocks = remember(markdown) { parseMarkdownBlocks(markdown) }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        blocks.forEachIndexed { index, block ->
            when (block) {
                is MarkdownBlock.Code -> {
                    val isRunnable = isRunnableWebCode(block.language, block.code)
                    CodeBlockCard(
                        language = block.language,
                        code = block.code,
                        blockIndex = index,
                        onDownloadCode = onDownloadCode,
                        onRunWebApp = if (isRunnable && onRunWebApp != null) {
                            {
                                val assembled = assembleRunnableHtml(blocks, index)
                                onRunWebApp("KitMit Web Preview", assembled)
                            }
                        } else {
                            null
                        }
                    )
                }

                is MarkdownBlock.Prose -> {
                    ProseBlock(
                        prose = block.text,
                        textColor = textColor
                    )
                }
            }
        }
    }
}

@Composable
private fun CodeBlockCard(
    language: String,
    code: String,
    blockIndex: Int,
    onDownloadCode: ((suggestedFileName: String, code: String) -> Unit)? = null,
    onRunWebApp: (() -> Unit)? = null
) {
    val clipboardManager = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1800)
            copied = false
        }
    }

    val highlighted = remember(code) { highlightSyntax(code) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CodeCanvasBg)
            .border(1.dp, CodeBorder, RoundedCornerShape(14.dp))
    ) {
        DisableSelection {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(CodeHeaderBg)
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = language.ifBlank { "CODE" }.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = CodeComment
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (onRunWebApp != null) {
                        TextButton(
                            onClick = onRunWebApp,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            modifier = Modifier.testTag("run_web_app_button_$blockIndex")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = "Run Web App",
                                tint = Color(0xFF00E5C3),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = "Run",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF00E5C3)
                            )
                        }
                    }
                    if (onDownloadCode != null) {
                        TextButton(
                            onClick = {
                                onDownloadCode(suggestedFileNameForLanguage(language, blockIndex), code)
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            modifier = Modifier.testTag("download_code_button_$blockIndex")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = "Download Code File",
                                tint = CodePlain,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Save",
                                style = MaterialTheme.typography.labelSmall,
                                color = CodePlain
                            )
                        }
                    }
                    TextButton(
                        onClick = {
                            clipboardManager.setText(AnnotatedString(code))
                            copied = true
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("copy_code_button_$blockIndex")
                    ) {
                        Icon(
                            imageVector = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                            contentDescription = "Copy Code",
                            tint = if (copied) Color(0xFF00E5C3) else CodePlain,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = if (copied) "Copied!" else "Copy Code",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (copied) Color(0xFF00E5C3) else CodePlain
                        )
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(14.dp)
        ) {
            Text(
                text = highlighted,
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 12.5.sp,
                lineHeight = 19.sp,
                color = CodePlain
            )
        }
    }
}

@Composable
private fun ProseBlock(
    prose: String,
    textColor: Color
) {
    val lines = remember(prose) { prose.lines() }
    val inlineCodeBg = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f)
    val accentColor = MaterialTheme.colorScheme.primary

    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        lines.forEach { rawLine ->
            val trimmed = rawLine.trimStart()
            when {
                trimmed.isEmpty() -> Spacer(modifier = Modifier.height(2.dp))
                trimmed.startsWith("### ") -> {
                    val formatted = remember(trimmed, textColor, inlineCodeBg) {
                        buildInlineAnnotated(trimmed.removePrefix("### "), textColor, inlineCodeBg)
                    }
                    Text(
                        text = formatted,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = textColor
                    )
                }

                trimmed.startsWith("## ") -> {
                    val formatted = remember(trimmed, textColor, inlineCodeBg) {
                        buildInlineAnnotated(trimmed.removePrefix("## "), textColor, inlineCodeBg)
                    }
                    Text(
                        text = formatted,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = textColor
                    )
                }

                trimmed.startsWith("# ") -> {
                    val formatted = remember(trimmed, textColor, inlineCodeBg) {
                        buildInlineAnnotated(trimmed.removePrefix("# "), textColor, inlineCodeBg)
                    }
                    Text(
                        text = formatted,
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = textColor
                    )
                }

                trimmed.startsWith("> ") -> {
                    val formatted = remember(trimmed, textColor, inlineCodeBg) {
                        buildInlineAnnotated(trimmed.removePrefix("> "), textColor, inlineCodeBg)
                    }
                    Surface(
                        color = accentColor.copy(alpha = 0.08f),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = formatted,
                            style = MaterialTheme.typography.bodyMedium,
                            fontStyle = FontStyle.Italic,
                            color = textColor.copy(alpha = 0.9f),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }

                trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
                    val formatted = remember(trimmed, textColor, inlineCodeBg) {
                        buildInlineAnnotated(trimmed.drop(2), textColor, inlineCodeBg)
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = "•",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Bold,
                            color = accentColor
                        )
                        Text(
                            text = formatted,
                            style = MaterialTheme.typography.bodyLarge,
                            color = textColor
                        )
                    }
                }

                else -> {
                    val formatted = remember(rawLine, textColor, inlineCodeBg) {
                        buildInlineAnnotated(rawLine, textColor, inlineCodeBg)
                    }
                    Text(
                        text = formatted,
                        style = MaterialTheme.typography.bodyLarge,
                        color = textColor
                    )
                }
            }
        }
    }
}

private val INLINE_MARKDOWN_REGEX = Regex("(`[^`]+`|\\*\\*[^*]+\\*\\*|\\*[^*]+\\*)")
private val CODE_BLOCK_FENCE_REGEX = Regex("```([a-zA-Z0-9_+.-]*)\\s*\\n([\\s\\S]*?)```")
private val SYNTAX_TOKEN_REGEX = Regex(
    "(//[^\\n]*|#[^\\n]*|\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*'|\\b\\d+(?:\\.\\d+)?\\b|\\b[A-Z][A-Za-z0-9_]*\\b|\\b[a-zA-Z_][A-Za-z0-9_]*\\b)"
)

private fun buildInlineAnnotated(
    text: String,
    baseColor: Color,
    inlineCodeBg: Color
): AnnotatedString {
    return buildAnnotatedString {
        var cursor = 0
        for (match in INLINE_MARKDOWN_REGEX.findAll(text)) {
            if (match.range.first > cursor) {
                append(text.substring(cursor, match.range.first))
            }
            val token = match.value
            when {
                token.startsWith("`") && token.endsWith("`") -> {
                    withStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp,
                            background = inlineCodeBg,
                            color = baseColor
                        )
                    ) {
                        append(" ${token.drop(1).dropLast(1)} ")
                    }
                }

                token.startsWith("**") && token.endsWith("**") -> {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                        append(token.drop(2).dropLast(2))
                    }
                }

                token.startsWith("*") && token.endsWith("*") -> {
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                        append(token.drop(1).dropLast(1))
                    }
                }

                else -> append(token)
            }
            cursor = match.range.last + 1
        }
        if (cursor < text.length) {
            append(text.substring(cursor))
        }
    }
}

fun suggestedFileNameForLanguage(language: String, blockIndex: Int = 0): String {
    val ext = when (language.trim().lowercase()) {
        "kotlin", "kt", "kts" -> "kt"
        "python", "py" -> "py"
        "javascript", "js" -> "js"
        "typescript", "ts" -> "ts"
        "tsx" -> "tsx"
        "jsx" -> "jsx"
        "dart" -> "dart"
        "java" -> "java"
        "html" -> "html"
        "css" -> "css"
        "json" -> "json"
        "sql" -> "sql"
        "xml" -> "xml"
        "yaml", "yml" -> "yaml"
        "bash", "sh", "shell", "zsh" -> "sh"
        "cpp", "c++", "cc" -> "cpp"
        "c" -> "c"
        "rust", "rs" -> "rs"
        "go", "golang" -> "go"
        "markdown", "md" -> "md"
        else -> "txt"
    }
    return "kitmit_code_${blockIndex + 1}.$ext"
}

fun isRunnableWebCode(language: String, code: String): Boolean {
    val lang = language.trim().lowercase()
    if (lang in setOf("html", "htm", "svg")) return true
    val lower = code.trimStart().lowercase()
    return lower.startsWith("<!doctype html") || lower.startsWith("<html")
}

fun assembleRunnableHtml(blocks: List<MarkdownBlock>, targetIndex: Int): String {
    val target = blocks.getOrNull(targetIndex) as? MarkdownBlock.Code ?: return ""
    val rawHtml = target.code
    val cssChunks = blocks.filterIsInstance<MarkdownBlock.Code>()
        .filter { it.language.trim().lowercase() == "css" }
        .joinToString("\n") { it.code }
    val jsChunks = blocks.filterIsInstance<MarkdownBlock.Code>()
        .filter { it.language.trim().lowercase() in setOf("javascript", "js") }
        .joinToString("\n") { it.code }

    if (rawHtml.contains("<html", ignoreCase = true) || rawHtml.contains("<!doctype", ignoreCase = true)) {
        var combined = rawHtml
        if (cssChunks.isNotBlank() && !combined.contains("<style", ignoreCase = true)) {
            combined = combined.replace("</head>", "<style>\n$cssChunks\n</style>\n</head>", ignoreCase = true)
        }
        if (jsChunks.isNotBlank() && !combined.contains("<script", ignoreCase = true)) {
            combined = combined.replace("</body>", "<script>\n$jsChunks\n</script>\n</body>", ignoreCase = true)
        }
        return combined
    }

    return buildString {
        appendLine("<!DOCTYPE html>")
        appendLine("<html><head><meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">")
        if (cssChunks.isNotBlank()) {
            appendLine("<style>$cssChunks</style>")
        }
        appendLine("</head><body>")
        appendLine(rawHtml)
        if (jsChunks.isNotBlank()) {
            appendLine("<script>$jsChunks</script>")
        }
        appendLine("</body></html>")
    }
}

fun parseMarkdownBlocks(input: String): List<MarkdownBlock> {
    val result = mutableListOf<MarkdownBlock>()
    var lastIndex = 0
    for (match in CODE_BLOCK_FENCE_REGEX.findAll(input)) {
        if (match.range.first > lastIndex) {
            val prose = input.substring(lastIndex, match.range.first).trim()
            if (prose.isNotEmpty()) {
                result.add(MarkdownBlock.Prose(prose))
            }
        }
        val lang = match.groupValues[1].trim()
        val code = match.groupValues[2].trimEnd()
        result.add(MarkdownBlock.Code(language = lang, code = code))
        lastIndex = match.range.last + 1
    }
    if (lastIndex < input.length) {
        val trailing = input.substring(lastIndex).trim()
        if (trailing.isNotEmpty()) {
            result.add(MarkdownBlock.Prose(trailing))
        }
    }
    if (result.isEmpty() && input.isNotBlank()) {
        result.add(MarkdownBlock.Prose(input))
    }
    return result
}

private val KEYWORDS = setOf(
    "fun", "val", "var", "class", "object", "interface", "data", "sealed", "enum",
    "if", "else", "when", "for", "while", "return", "import", "package", "suspend",
    "private", "public", "override", "try", "catch", "finally", "throw", "null", "true", "false",
    "def", "async", "await", "from", "as", "with", "lambda", "yield", "None", "True", "False",
    "SELECT", "FROM", "WHERE", "CREATE", "TABLE", "INSERT", "INTO", "VALUES", "UPDATE", "DELETE",
    "const", "let", "function", "export", "default", "final", "void", "Widget", "build", "State"
)

private fun highlightSyntax(code: String): AnnotatedString {
    return buildAnnotatedString {
        var cursor = 0
        for (match in SYNTAX_TOKEN_REGEX.findAll(code)) {
            if (match.range.first > cursor) {
                append(code.substring(cursor, match.range.first))
            }
            val token = match.value
            val color = when {
                token.startsWith("//") || token.startsWith("#") -> CodeComment
                token.startsWith("\"") || token.startsWith("'") -> CodeString
                token[0].isDigit() -> CodeNumber
                token in KEYWORDS -> CodeKeyword
                token[0].isUpperCase() -> CodeType
                else -> CodePlain
            }
            val weight = if (token in KEYWORDS) FontWeight.SemiBold else FontWeight.Normal
            withStyle(SpanStyle(color = color, fontWeight = weight)) {
                append(token)
            }
            cursor = match.range.last + 1
        }
        if (cursor < code.length) {
            append(code.substring(cursor))
        }
    }
}
