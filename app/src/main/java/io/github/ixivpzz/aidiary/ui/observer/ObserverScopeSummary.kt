package io.github.ixivpzz.aidiary.ui.observer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.ixivpzz.aidiary.domain.model.FactSource
import io.github.ixivpzz.aidiary.domain.model.KnowScope
import io.github.ixivpzz.aidiary.domain.model.Observer
import io.github.ixivpzz.aidiary.domain.model.ObserverRelationship
import io.github.ixivpzz.aidiary.domain.model.PlaceScope
import io.github.ixivpzz.aidiary.ui.components.StatusBadge

private val DialogSectionSpacing = 10.dp
private val SmallSpacing = 6.dp
private val QuoteRadius = 12.dp
private val QuotePadding = 12.dp
private const val LABEL_WIDTH_WEIGHT = 0.34f
private const val VALUE_WIDTH_WEIGHT = 0.66f

private val RecordContainerColor = Color(0xFFE1EAF2)
private val RecordContentColor = Color(0xFF28425B)
private val CompanionContainerColor = Color(0xFFE3EDE3)
private val CompanionContentColor = Color(0xFF234227)
private val TeaseContainerColor = Color(0xFFF9EBD2)
private val TeaseContentColor = Color(0xFF5D4010)

internal fun normalizeKnowScope(scope: KnowScope): KnowScope {
    val normalizedSources = scope.sources.ifEmpty { setOf(FactSource.PHOTO) }
    val normalizedPlaces = if (scope.places.isEmpty() || PlaceScope.ALL in scope.places) {
        setOf(PlaceScope.ALL)
    } else {
        scope.places
    }
    return scope.copy(sources = normalizedSources, places = normalizedPlaces)
}

fun formatKnowScopeSummaryZh(scope: KnowScope): String {
    val sourcesText = formatSourcesZh(scope.sources)
    val timeText = scope.timeWindow.displayNameZh
    val placesText = formatPlacesZh(scope.places)
    val textReadLabel = if (scope.canReadText) "可读文字" else "不读文字"
    val peopleLabel = if (scope.canIdentifyPeople) "可认人名" else null
    val memoryText = scope.memory.displayNameZh
    return listOfNotNull(
        sourcesText,
        timeText,
        placesText,
        textReadLabel,
        peopleLabel,
        memoryText
    ).joinToString(" · ")
}

fun formatSourcesZh(sources: Set<FactSource>): String = FactSource.entries
    .filter { it in sources }
    .joinToString("、") { it.displayNameZh }
    .ifEmpty { FactSource.PHOTO.displayNameZh }

fun formatPlacesZh(places: Set<PlaceScope>): String = when {
    places.isEmpty() || PlaceScope.ALL in places -> "全部地点"
    else ->
        PlaceScope.entries
            .filter { it != PlaceScope.ALL && it in places }
            .joinToString("、") { it.displayNameZh }
            .ifEmpty { "全部地点" }
}

@Composable
fun ObserverRelationshipChip(relationship: ObserverRelationship, modifier: Modifier = Modifier) {
    val (containerColor, contentColor) = when (relationship) {
        ObserverRelationship.OBSERVE ->
            MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
        ObserverRelationship.COMPANION -> CompanionContainerColor to CompanionContentColor
        ObserverRelationship.TEASE -> TeaseContainerColor to TeaseContentColor
        ObserverRelationship.RECORD -> RecordContainerColor to RecordContentColor
    }
    StatusBadge(
        text = relationship.displayNameZh,
        modifier = modifier,
        containerColor = containerColor,
        contentColor = contentColor
    )
}

@Composable
fun ObserverPersonaDialog(observer: Observer, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { PersonaDialogTitle(observer = observer) },
        text = { PersonaDialogBody(observer = observer) },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(text = "关闭")
            }
        }
    )
}

@Composable
private fun PersonaDialogTitle(observer: Observer) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(SmallSpacing)
    ) {
        Text(
            text = observer.name,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        if (observer.isPreset) {
            StatusBadge(text = "预设")
        }
        ObserverRelationshipChip(relationship = observer.relationship)
    }
}

@Composable
private fun PersonaDialogBody(observer: Observer) {
    val scope = observer.knowScope
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(DialogSectionSpacing)
    ) {
        PersonaFieldRow(label = "身份", value = observer.identity)
        PersonaFieldRow(label = "称呼你", value = observer.addressUserAs)
        PersonaFieldRow(
            label = "自称",
            value = observer.selfReference?.takeIf { it.isNotBlank() } ?: "省略主语"
        )
        PersonaFieldRow(label = "语气", value = observer.tone)
        observer.focus?.takeIf { it.isNotBlank() }?.let { focus ->
            PersonaFieldRow(label = "关注", value = focus)
        }
        observer.taboo?.takeIf { it.isNotBlank() }?.let { taboo ->
            PersonaFieldRow(label = "绝不", value = taboo)
        }
        if (observer.teasingDisabled) {
            PersonaFieldRow(label = "调侃限制", value = "已关闭调侃语气")
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        Text(
            text = "TA 能看到什么",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary
        )
        PersonaFieldRow(label = "数据源", value = formatSourcesZh(scope.sources))
        PersonaFieldRow(label = "观察时段", value = scope.timeWindow.displayNameZh)
        PersonaFieldRow(label = "观察地点", value = formatPlacesZh(scope.places))
        PersonaFieldRow(label = "读取文字", value = if (scope.canReadText) "可读" else "不读")
        PersonaFieldRow(label = "认出人名", value = if (scope.canIdentifyPeople) "可以" else "不可")
        PersonaFieldRow(label = "记忆范围", value = scope.memory.displayNameZh)
        observer.sampleText?.takeIf { it.isNotBlank() }?.let { sample ->
            PersonaSampleQuote(sampleText = sample)
        }
    }
}

@Composable
private fun PersonaFieldRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(SmallSpacing),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(LABEL_WIDTH_WEIGHT)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(VALUE_WIDTH_WEIGHT)
        )
    }
}

@Composable
private fun PersonaSampleQuote(sampleText: String) {
    Column(verticalArrangement = Arrangement.spacedBy(SmallSpacing)) {
        Text(
            text = "语气示例",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary
        )
        Surface(
            shape = RoundedCornerShape(QuoteRadius),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = sampleText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(QuotePadding)
            )
        }
    }
}
