package io.github.ixivpzz.aidiary.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp

private val BlockSpacing = 10.dp
private val ListBulletIndent = 8.dp
private val QuoteBarWidth = 3.dp
private val QuoteStartPadding = 12.dp
private const val HEADING_H1_PREFIX = "# "
private const val HEADING_H2_PREFIX = "## "
private const val HEADING_H3_PREFIX = "### "
private const val QUOTE_PREFIX = "> "
private const val BOLD_DELIMITER = "**"
private const val FULL_WEIGHT = 1f
private val orderedListRegex = Regex("""^(\d+\.)\s+(.*)$""")
private val bulletListRegex = Regex("^[-*•]\\s+(.*)$")

private sealed interface MarkdownBlock {
    data class Heading(val level: Int, val text: String) : MarkdownBlock

    data class BulletItem(val marker: String, val text: String) : MarkdownBlock

    data class Quote(val text: String) : MarkdownBlock

    data class Paragraph(val text: String) : MarkdownBlock
}

@Composable
fun MarkdownDiaryBody(markdown: String, modifier: Modifier = Modifier) {
    val blocks = remember(markdown) { parseMarkdownBlocks(markdown) }
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(BlockSpacing)
    ) {
        blocks.forEach { block ->
            MarkdownBlockItem(block)
        }
    }
}

@Composable
private fun MarkdownBlockItem(block: MarkdownBlock) {
    when (block) {
        is MarkdownBlock.Heading -> HeadingBlock(block)
        is MarkdownBlock.BulletItem -> BulletBlock(block)
        is MarkdownBlock.Quote -> QuoteBlock(block)
        is MarkdownBlock.Paragraph -> Text(
            text = formatInlineBold(block.text),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onBackground
        )
    }
}

@Composable
private fun HeadingBlock(block: MarkdownBlock.Heading) {
    val style = when (block.level) {
        1 -> MaterialTheme.typography.titleLarge
        2 -> MaterialTheme.typography.titleMedium
        else -> MaterialTheme.typography.titleSmall
    }
    Text(
        text = formatInlineBold(block.text),
        style = style.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.onBackground,
        modifier = Modifier.padding(top = ListBulletIndent)
    )
}

@Composable
private fun BulletBlock(block: MarkdownBlock.BulletItem) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = ListBulletIndent),
        horizontalArrangement = Arrangement.spacedBy(ListBulletIndent)
    ) {
        Text(
            text = block.marker,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.primary
        )
        Text(
            text = formatInlineBold(block.text),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.weight(FULL_WEIGHT)
        )
    }
}

@Composable
private fun QuoteBlock(block: MarkdownBlock.Quote) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
    ) {
        Box(
            modifier = Modifier
                .width(QuoteBarWidth)
                .fillMaxHeight()
                .background(MaterialTheme.colorScheme.primaryContainer)
        )
        Spacer(modifier = Modifier.width(QuoteStartPadding))
        Text(
            text = formatInlineBold(block.text),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(FULL_WEIGHT)
        )
    }
}

private fun parseMarkdownBlocks(markdown: String): List<MarkdownBlock> {
    val blocks = mutableListOf<MarkdownBlock>()
    val paragraphBuffer = mutableListOf<String>()

    fun flushParagraph() {
        if (paragraphBuffer.isNotEmpty()) {
            blocks += MarkdownBlock.Paragraph(paragraphBuffer.joinToString("\n"))
            paragraphBuffer.clear()
        }
    }

    markdown.lineSequence().forEach { rawLine ->
        val trimmed = rawLine.trim()
        when {
            trimmed.isEmpty() -> flushParagraph()
            trimmed.startsWith(HEADING_H3_PREFIX) -> {
                flushParagraph()
                blocks += MarkdownBlock.Heading(3, trimmed.removePrefix(HEADING_H3_PREFIX).trim())
            }
            trimmed.startsWith(HEADING_H2_PREFIX) -> {
                flushParagraph()
                blocks += MarkdownBlock.Heading(2, trimmed.removePrefix(HEADING_H2_PREFIX).trim())
            }
            trimmed.startsWith(HEADING_H1_PREFIX) -> {
                flushParagraph()
                blocks += MarkdownBlock.Heading(1, trimmed.removePrefix(HEADING_H1_PREFIX).trim())
            }
            trimmed.startsWith(QUOTE_PREFIX) -> {
                flushParagraph()
                blocks += MarkdownBlock.Quote(trimmed.removePrefix(QUOTE_PREFIX).trim())
            }
            else -> appendListOrParagraph(trimmed, blocks, paragraphBuffer, ::flushParagraph)
        }
    }
    flushParagraph()
    return blocks
}

private fun appendListOrParagraph(
    trimmed: String,
    blocks: MutableList<MarkdownBlock>,
    paragraphBuffer: MutableList<String>,
    flushParagraph: () -> Unit
) {
    val bulletMatch = bulletListRegex.matchEntire(trimmed)
    val orderedMatch = orderedListRegex.matchEntire(trimmed)
    when {
        bulletMatch != null -> {
            flushParagraph()
            blocks += MarkdownBlock.BulletItem("•", bulletMatch.groupValues[1].trim())
        }
        orderedMatch != null -> {
            flushParagraph()
            blocks += MarkdownBlock.BulletItem(
                orderedMatch.groupValues[1],
                orderedMatch.groupValues[2].trim()
            )
        }
        else -> paragraphBuffer += trimmed
    }
}

private fun formatInlineBold(text: String): AnnotatedString = buildAnnotatedString {
    var cursor = 0
    while (cursor < text.length) {
        val openIndex = text.indexOf(BOLD_DELIMITER, cursor)
        val closeIndex = if (openIndex >= 0) {
            text.indexOf(BOLD_DELIMITER, openIndex + BOLD_DELIMITER.length)
        } else {
            -1
        }
        if (openIndex < 0 || closeIndex < 0) {
            append(text.substring(cursor))
            break
        }
        if (openIndex > cursor) {
            append(text.substring(cursor, openIndex))
        }
        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
            append(text.substring(openIndex + BOLD_DELIMITER.length, closeIndex))
        }
        cursor = closeIndex + BOLD_DELIMITER.length
    }
}
