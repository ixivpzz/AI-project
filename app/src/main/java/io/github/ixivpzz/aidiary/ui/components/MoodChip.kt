package io.github.ixivpzz.aidiary.ui.components

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.ixivpzz.aidiary.domain.model.DiaryMood

private val ChipCornerRadius = 12.dp
private val ChipHorizontalPadding = 10.dp
private val ChipVerticalPadding = 4.dp

private val CalmContainerColor = Color(0xFFE3EDE3)
private val CalmContentColor = Color(0xFF234227)
private val HappyContainerColor = Color(0xFFF9EBD2)
private val HappyContentColor = Color(0xFF5D4010)
private val TiredContainerColor = Color(0xFFE8E6EE)
private val TiredContentColor = Color(0xFF3E3B4F)
private val SadContainerColor = Color(0xFFE1EAF2)
private val SadContentColor = Color(0xFF28425B)
private val ExcitedContainerColor = Color(0xFFF7E2DB)
private val ExcitedContentColor = Color(0xFF6B2D1B)

@Composable
fun MoodChip(mood: DiaryMood, modifier: Modifier = Modifier) {
    val (containerColor, contentColor) = moodColors(mood)
    Surface(
        modifier = modifier,
        color = containerColor,
        shape = RoundedCornerShape(ChipCornerRadius)
    ) {
        Text(
            text = mood.displayNameZh,
            style = MaterialTheme.typography.labelMedium,
            color = contentColor,
            modifier = Modifier.padding(
                horizontal = ChipHorizontalPadding,
                vertical = ChipVerticalPadding
            )
        )
    }
}

@Composable
fun StatusBadge(
    text: String,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.secondaryContainer,
    contentColor: Color = MaterialTheme.colorScheme.onSecondaryContainer
) {
    Surface(
        modifier = modifier,
        color = containerColor,
        shape = RoundedCornerShape(ChipCornerRadius)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = contentColor,
            modifier = Modifier.padding(
                horizontal = ChipHorizontalPadding,
                vertical = ChipVerticalPadding
            )
        )
    }
}

@Composable
private fun moodColors(mood: DiaryMood): Pair<Color, Color> = when (mood) {
    DiaryMood.CALM -> CalmContainerColor to CalmContentColor
    DiaryMood.HAPPY -> HappyContainerColor to HappyContentColor
    DiaryMood.TIRED -> TiredContainerColor to TiredContentColor
    DiaryMood.SAD -> SadContainerColor to SadContentColor
    DiaryMood.EXCITED -> ExcitedContainerColor to ExcitedContentColor
    DiaryMood.NEUTRAL ->
        MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
}
