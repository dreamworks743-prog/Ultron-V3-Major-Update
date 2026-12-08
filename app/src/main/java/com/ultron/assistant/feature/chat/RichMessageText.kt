package com.ultron.assistant.feature.chat

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

private sealed interface MessageSegment {
    data class Prose(val text: String) : MessageSegment
    data class Code(val language: String?, val text: String) : MessageSegment
}

@Composable
fun RichMessageText(content: String) {
    val segments = remember(content) { parseSegments(content) }

    SelectionContainer {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            segments.forEach { segment ->
                when (segment) {
                    is MessageSegment.Prose -> MarkdownProse(segment.text)
                    is MessageSegment.Code -> CodeBlock(
                        language = segment.language,
                        code = segment.text
                    )
                }
            }
        }
    }
}

@Composable
private fun MarkdownProse(raw: String) {
    val inlineCodeBg = MaterialTheme.colorScheme.surfaceContainerHigh
    val inlineCodeFg = MaterialTheme.colorScheme.onSurface
    val quoteBarColor = MaterialTheme.colorScheme.outline
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant

    val blocks = remember(raw) { raw.lines() }
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        blocks.forEach { line ->
            val trimmed = line.trim()
            when {
                trimmed.isEmpty() -> Box(modifier = Modifier.height(2.dp))
                trimmed == "---" || trimmed == "***" -> {
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 4.dp),
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                }
                trimmed.startsWith("### ") -> {
                    Text(
                        text = remember(trimmed) {
                            formatInline(trimmed.removePrefix("### "), inlineCodeBg, inlineCodeFg)
                        },
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                trimmed.startsWith("## ") -> {
                    Text(
                        text = remember(trimmed) {
                            formatInline(trimmed.removePrefix("## "), inlineCodeBg, inlineCodeFg)
                        },
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 18.sp),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                trimmed.startsWith("# ") -> {
                    Text(
                        text = remember(trimmed) {
                            formatInline(trimmed.removePrefix("# "), inlineCodeBg, inlineCodeFg)
                        },
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                trimmed.startsWith("> ") -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(top = 3.dp)
                                .size(width = 3.dp, height = 18.dp)
                                .background(quoteBarColor, MaterialTheme.shapes.extraSmall)
                        )
                        Text(
                            text = remember(trimmed) {
                                formatInline(trimmed.removePrefix("> "), inlineCodeBg, inlineCodeFg)
                            },
                            style = MaterialTheme.typography.bodyLarge.copy(fontStyle = FontStyle.Italic),
                            color = mutedColor
                        )
                    }
                }
                trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "•",
                            style = MaterialTheme.typography.bodyLarge,
                            color = mutedColor,
                            modifier = Modifier.padding(start = 4.dp)
                        )
                        Text(
                            text = remember(trimmed) {
                                formatInline(trimmed.drop(2), inlineCodeBg, inlineCodeFg)
                            },
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                }
                NUMBERED_LIST_REGEX.matches(trimmed) -> {
                    val match = NUMBERED_LIST_REGEX.find(trimmed)
                    val num = match?.groupValues?.get(1).orEmpty()
                    val body = match?.groupValues?.get(2).orEmpty()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "$num.",
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                            color = mutedColor,
                            modifier = Modifier.padding(start = 2.dp)
                        )
                        Text(
                            text = remember(trimmed) { formatInline(body, inlineCodeBg, inlineCodeFg) },
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                }
                else -> {
                    Text(
                        text = remember(line) { formatInline(line, inlineCodeBg, inlineCodeFg) },
                        style = MaterialTheme.typography.bodyLarge
                    )
                }
            }
        }
    }
}

private fun formatInline(
    text: String,
    codeBg: Color,
    codeFg: Color
): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < text.length) {
        when {
            text.startsWith("**", i) -> {
                val end = text.indexOf("**", i + 2)
                if (end > i + 2) {
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                        append(text.substring(i + 2, end))
                    }
                    i = end + 2
                } else {
                    append("**")
                    i += 2
                }
            }
            text[i] == '`' -> {
                val end = text.indexOf('`', i + 1)
                if (end > i + 1) {
                    withStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.5.sp,
                            background = codeBg,
                            color = codeFg
                        )
                    ) {
                        append(" ${text.substring(i + 1, end)} ")
                    }
                    i = end + 1
                } else {
                    append('`')
                    i++
                }
            }
            text[i] == '*' && (i + 1 < text.length && text[i + 1] != ' ') -> {
                val end = text.indexOf('*', i + 1)
                if (end > i + 1) {
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                        append(text.substring(i + 1, end))
                    }
                    i = end + 1
                } else {
                    append('*')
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

@Composable
private fun CodeBlock(
    language: String?,
    code: String
) {
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1_800)
            copied = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.inverseSurface)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f), MaterialTheme.shapes.medium)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.White.copy(alpha = 0.05f))
                .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = language?.ifBlank { "code" } ?: "code",
                color = MaterialTheme.colorScheme.inverseOnSurface.copy(alpha = 0.78f),
                style = MaterialTheme.typography.labelMedium
            )

            IconButton(
                onClick = {
                    val clipboard = context.getSystemService(
                        Context.CLIPBOARD_SERVICE
                    ) as? ClipboardManager
                    clipboard?.setPrimaryClip(ClipData.newPlainText("Ultron code", code))
                    copied = true
                }
            ) {
                Icon(
                    imageVector = if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                    contentDescription = if (copied) "Copied" else "Copy code",
                    tint = if (copied) Color(0xFF81C784) else MaterialTheme.colorScheme.inverseOnSurface,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        Text(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(12.dp),
            text = code,
            color = MaterialTheme.colorScheme.inverseOnSurface,
            fontFamily = FontFamily.Monospace,
            fontSize = 13.5.sp,
            lineHeight = 20.sp
        )
    }
}

private fun parseSegments(content: String): List<MessageSegment> {
    val result = mutableListOf<MessageSegment>()
    val fence = Regex("```([^\\n]*)\\n([\\s\\S]*?)```")
    var position = 0

    fence.findAll(content).forEach { match ->
        if (match.range.first > position) {
            val prose = content.substring(position, match.range.first).trim()
            if (prose.isNotEmpty()) result += MessageSegment.Prose(prose)
        }

        result += MessageSegment.Code(
            language = match.groupValues[1].trim().ifBlank { null },
            text = match.groupValues[2].trimEnd()
        )

        position = match.range.last + 1
    }

    if (position < content.length) {
        val prose = content.substring(position).trim()
        if (prose.isNotEmpty()) result += MessageSegment.Prose(prose)
    }

    if (result.isEmpty() && content.isNotBlank()) {
        result += MessageSegment.Prose(content)
    }

    return result
}

private val NUMBERED_LIST_REGEX = Regex("^(\\d{1,3})\\.\\s+(.*)$")
