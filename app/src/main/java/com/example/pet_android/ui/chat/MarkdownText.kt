package com.example.pet_android.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Renders Markdown-formatted text using Compose AnnotatedString.
 * Supports: headers, bold, italic, inline code, code blocks, blockquotes,
 * unordered lists, ordered lists, and basic tables.
 */
@Composable
fun MarkdownText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurface
) {
    val blocks = remember(text) { parseMarkdownBlocks(text) }

    Column(modifier = modifier) {
        blocks.forEach { block ->
            when (block) {
                is MdBlock.CodeBlock -> {
                    CodeBlockView(block.code, block.language)
                }
                is MdBlock.Table -> {
                    TableView(block.rows)
                }
                is MdBlock.Paragraph -> {
                    Text(
                        text = block.annotatedString,
                        style = MaterialTheme.typography.bodyMedium.copy(color = color),
                        modifier = Modifier.padding(vertical = 2.dp)
                    )
                }
                is MdBlock.Header -> {
                    Text(
                        text = block.annotatedString,
                        style = when (block.level) {
                            1 -> MaterialTheme.typography.headlineSmall
                            2 -> MaterialTheme.typography.titleLarge
                            3 -> MaterialTheme.typography.titleMedium
                            else -> MaterialTheme.typography.titleSmall
                        }.copy(color = color, fontWeight = FontWeight.Bold),
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                }
                is MdBlock.Quote -> {
                    Row(
                        modifier = Modifier
                            .padding(vertical = 2.dp)
                            .fillMaxWidth()
                    ) {
                        // Vertical bar for blockquote
                        androidx.compose.foundation.Canvas(
                            modifier = Modifier
                                .padding(end = 8.dp)
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
                                .padding(horizontal = 2.dp)
                        ) {}
                        Text(
                            text = block.annotatedString,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                color = color.copy(alpha = 0.8f),
                                fontStyle = FontStyle.Italic
                            ),
                            modifier = Modifier
                                .background(
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
                                    RoundedCornerShape(4.dp)
                                )
                                .padding(8.dp)
                                .fillMaxWidth()
                        )
                    }
                }
                is MdBlock.ListItem -> {
                    Row(modifier = Modifier.padding(start = 8.dp, top = 1.dp, bottom = 1.dp)) {
                        Text(
                            text = block.bullet,
                            style = MaterialTheme.typography.bodyMedium.copy(color = color),
                            modifier = Modifier.padding(end = 4.dp)
                        )
                        Text(
                            text = block.annotatedString,
                            style = MaterialTheme.typography.bodyMedium.copy(color = color)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CodeBlockView(code: String, language: String?) {
    val scrollState = rememberScrollState()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF1E1E1E))
            .horizontalScroll(scrollState)
            .padding(12.dp)
    ) {
        if (language != null) {
            Text(
                text = language,
                style = MaterialTheme.typography.labelSmall.copy(
                    color = Color(0xFF9E9E9E),
                    fontSize = 10.sp
                ),
                modifier = Modifier.padding(bottom = 4.dp)
            )
        }
        Text(
            text = code,
            style = MaterialTheme.typography.bodySmall.copy(
                fontFamily = FontFamily.Monospace,
                color = Color(0xFFD4D4D4),
                lineHeight = 18.sp
            )
        )
    }
}

@Composable
private fun TableView(rows: List<List<String>>) {
    if (rows.isEmpty()) return
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f))
    ) {
        rows.forEachIndexed { rowIdx, row ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (rowIdx == 0) Modifier.background(
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)
                        ) else Modifier
                    )
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                row.forEach { cell ->
                    Text(
                        text = cell.trim(),
                        style = if (rowIdx == 0) {
                            MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold)
                        } else {
                            MaterialTheme.typography.bodySmall
                        },
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 4.dp)
                    )
                }
            }
        }
    }
}

// --- Markdown Parsing ---

private sealed class MdBlock {
    data class Paragraph(val annotatedString: AnnotatedString) : MdBlock()
    data class Header(val level: Int, val annotatedString: AnnotatedString) : MdBlock()
    data class Quote(val annotatedString: AnnotatedString) : MdBlock()
    data class ListItem(val bullet: String, val annotatedString: AnnotatedString) : MdBlock()
    data class CodeBlock(val code: String, val language: String?) : MdBlock()
    data class Table(val rows: List<List<String>>) : MdBlock()
}

private fun parseMarkdownBlocks(text: String): List<MdBlock> {
    val blocks = mutableListOf<MdBlock>()
    val lines = text.lines()
    var i = 0

    while (i < lines.size) {
        val line = lines[i]

        // Code block: ```
        if (line.trimStart().startsWith("```")) {
            val language = line.trimStart().removePrefix("```").trim().ifEmpty { null }
            val codeLines = mutableListOf<String>()
            i++
            while (i < lines.size && !lines[i].trimStart().startsWith("```")) {
                codeLines.add(lines[i])
                i++
            }
            if (i < lines.size) i++ // Skip closing ```
            blocks.add(MdBlock.CodeBlock(codeLines.joinToString("\n"), language))
            continue
        }

        // Table: starts with |
        if (line.trimStart().startsWith("|") && line.trimEnd().endsWith("|")) {
            val tableRows = mutableListOf<List<String>>()
            while (i < lines.size && lines[i].trimStart().startsWith("|") && lines[i].trimEnd().endsWith("|")) {
                val row = lines[i].trim().removePrefix("|").removeSuffix("|")
                    .split("|").map { it.trim() }
                // Skip separator rows (---|---|---)
                if (!row.all { it.all { c -> c == '-' || c == ':' || c == ' ' } }) {
                    tableRows.add(row)
                }
                i++
            }
            if (tableRows.isNotEmpty()) {
                blocks.add(MdBlock.Table(tableRows))
            }
            continue
        }

        // Header: # ## ### ####
        val headerMatch = Regex("^(#{1,4})\\s+(.*)").matchEntire(line)
        if (headerMatch != null) {
            val level = headerMatch.groupValues[1].length
            val content = headerMatch.groupValues[2]
            blocks.add(MdBlock.Header(level, parseInlineMarkdown(content)))
            i++
            continue
        }

        // Blockquote: > text
        if (line.trimStart().startsWith("> ")) {
            val content = line.trimStart().removePrefix("> ")
            blocks.add(MdBlock.Quote(parseInlineMarkdown(content)))
            i++
            continue
        }

        // Unordered list: - item or * item
        val ulMatch = Regex("^\\s*[-*]\\s+(.*)").matchEntire(line)
        if (ulMatch != null) {
            blocks.add(MdBlock.ListItem("•", parseInlineMarkdown(ulMatch.groupValues[1])))
            i++
            continue
        }

        // Ordered list: 1. item
        val olMatch = Regex("^\\s*(\\d+)\\.\\s+(.*)").matchEntire(line)
        if (olMatch != null) {
            blocks.add(MdBlock.ListItem("${olMatch.groupValues[1]}.", parseInlineMarkdown(olMatch.groupValues[2])))
            i++
            continue
        }

        // Empty line
        if (line.isBlank()) {
            i++
            continue
        }

        // Regular paragraph
        blocks.add(MdBlock.Paragraph(parseInlineMarkdown(line)))
        i++
    }

    return blocks
}

/**
 * Parse inline Markdown formatting: **bold**, *italic*, `code`, ~~strikethrough~~
 */
private fun parseInlineMarkdown(text: String): AnnotatedString {
    return buildAnnotatedString {
        var i = 0
        while (i < text.length) {
            when {
                // Bold: **text**
                text.startsWith("**", i) -> {
                    val end = text.indexOf("**", i + 2)
                    if (end > i) {
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                            append(text.substring(i + 2, end))
                        }
                        i = end + 2
                    } else {
                        append(text[i])
                        i++
                    }
                }
                // Italic: *text*
                text[i] == '*' && (i + 1 < text.length) && text[i + 1] != '*' -> {
                    val end = text.indexOf('*', i + 1)
                    if (end > i) {
                        withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                            append(text.substring(i + 1, end))
                        }
                        i = end + 1
                    } else {
                        append(text[i])
                        i++
                    }
                }
                // Inline code: `text`
                text[i] == '`' -> {
                    val end = text.indexOf('`', i + 1)
                    if (end > i) {
                        withStyle(SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            background = Color(0xFFEEEEEE),
                            fontSize = 13.sp
                        )) {
                            append(text.substring(i + 1, end))
                        }
                        i = end + 1
                    } else {
                        append(text[i])
                        i++
                    }
                }
                // Strikethrough: ~~text~~
                text.startsWith("~~", i) -> {
                    val end = text.indexOf("~~", i + 2)
                    if (end > i) {
                        withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) {
                            append(text.substring(i + 2, end))
                        }
                        i = end + 2
                    } else {
                        append(text[i])
                        i++
                    }
                }
                else -> {
                    append(text[i])
                    i++
                }
            }
        }
    }
}
