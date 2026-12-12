package io.github.ixivpzz.aidiary.ui.generate

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.ixivpzz.aidiary.domain.model.Observer
import io.github.ixivpzz.aidiary.domain.model.PlaceScope
import io.github.ixivpzz.aidiary.domain.model.PresetObservers
import io.github.ixivpzz.aidiary.ui.observer.ObserverRelationshipChip
import io.github.ixivpzz.aidiary.ui.observer.formatKnowScopeSummaryZh

private val CardCornerRadius = 14.dp
private val PickerItemCornerRadius = 12.dp
private val CardPadding = 14.dp
private val PickerItemPadding = 12.dp
private val SectionSpacing = 10.dp
private val SmallSpacing = 8.dp
private val TightSpacing = 4.dp
private val CardBorderWidth = 1.dp
private val IconSize = 18.dp
private val PickerMaxHeight = 420.dp
private const val IDENTITY_MAX_LINES = 2
private const val FULL_WEIGHT = 1f

private val CoarsePlaceOptions: List<PlaceScope?> = listOf(
    null,
    PlaceScope.HOME,
    PlaceScope.COMMUTE,
    PlaceScope.OFFICE
)

@Composable
fun ObserverSelectorChipBar(
    observers: List<Observer>,
    selectedObserver: Observer?,
    scopePreview: ObserverScopePreview?,
    enabled: Boolean,
    onSelectObserver: (String?) -> Unit,
    onInspectPersona: (Observer) -> Unit,
    onManageObservers: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(SmallSpacing)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "写作视角（点选切换）",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            TextButton(onClick = onManageObservers, enabled = enabled) {
                Text(text = "管理 / 新建")
            }
        }
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(SmallSpacing),
            modifier = Modifier.fillMaxWidth()
        ) {
            item(key = "first_person") {
                FilterChip(
                    selected = selectedObserver == null,
                    enabled = enabled,
                    onClick = { onSelectObserver(null) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.PersonOutline,
                            contentDescription = null,
                            modifier = Modifier.size(IconSize)
                        )
                    },
                    label = { Text(text = "我自己（默认）") }
                )
            }
            items(items = observers, key = { it.id }) { observer ->
                val isSelected = selectedObserver?.id == observer.id
                FilterChip(
                    selected = isSelected,
                    enabled = enabled,
                    onClick = { onSelectObserver(observer.id) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.Visibility,
                            contentDescription = null,
                            modifier = Modifier.size(IconSize)
                        )
                    },
                    label = { Text(text = observer.name) }
                )
            }
        }
        if (selectedObserver != null) {
            ActiveObserverSummaryCard(
                observer = selectedObserver,
                scopePreview = scopePreview,
                onInspectPersona = { onInspectPersona(selectedObserver) }
            )
        }
    }
}

@Composable
private fun ActiveObserverSummaryCard(
    observer: Observer,
    scopePreview: ObserverScopePreview?,
    onInspectPersona: () -> Unit
) {
    Surface(
        onClick = onInspectPersona,
        shape = RoundedCornerShape(CardCornerRadius),
        color = MaterialTheme.colorScheme.secondaryContainer,
        border = BorderStroke(CardBorderWidth, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(CardPadding),
            verticalArrangement = Arrangement.spacedBy(TightSpacing)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(SmallSpacing)
            ) {
                Text(
                    text = "将由「${observer.name}」以第二人称写给你",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.weight(FULL_WEIGHT)
                )
                ObserverRelationshipChip(relationship = observer.relationship)
            }
            Text(
                text = "语气：${observer.tone} · ${observer.identity}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                maxLines = IDENTITY_MAX_LINES,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "可见范围：${formatKnowScopeSummaryZh(observer.knowScope)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            scopePreview?.hintMessage?.let { hint ->
                Text(
                    text = hint,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (scopePreview.visibleCount > 0) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.error
                    }
                )
            }
        }
    }
}

@Composable
fun ObserverPickerDialog(
    observers: List<Observer>,
    selectedObserverId: String?,
    onSelectObserver: (String?) -> Unit,
    onManageObservers: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "选择写作视角",
                style = MaterialTheme.typography.titleMedium
            )
        },
        text = {
            ObserverPickerList(
                observers = observers,
                selectedObserverId = selectedObserverId,
                onSelectObserver = onSelectObserver
            )
        },
        dismissButton = {
            TextButton(onClick = onManageObservers) {
                Text(text = "管理观测者")
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(text = "关闭")
            }
        }
    )
}

@Composable
private fun ObserverPickerList(
    observers: List<Observer>,
    selectedObserverId: String?,
    onSelectObserver: (String?) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = PickerMaxHeight)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(SmallSpacing)
    ) {
        FirstPersonPickerOption(
            selected = selectedObserverId == null,
            onClick = { onSelectObserver(null) }
        )
        observers.forEach { observer ->
            ObserverPickerOption(
                observer = observer,
                selected = observer.id == selectedObserverId,
                onClick = { onSelectObserver(observer.id) }
            )
        }
    }
}

@Composable
private fun PickerOptionCard(selected: Boolean, onClick: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val containerColor = if (selected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surface
    }
    val borderColor = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outline
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(PickerItemCornerRadius),
        color = containerColor,
        border = BorderStroke(CardBorderWidth, borderColor),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(PickerItemPadding),
            verticalArrangement = Arrangement.spacedBy(TightSpacing),
            content = content
        )
    }
}

@Composable
private fun FirstPersonPickerOption(selected: Boolean, onClick: () -> Unit) {
    PickerOptionCard(selected = selected, onClick = onClick) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(SmallSpacing)
        ) {
            Text(
                text = "我自己（第一人称 · 默认）",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(FULL_WEIGHT)
            )
            if (selected) {
                Icon(
                    imageVector = Icons.Outlined.Check,
                    contentDescription = "已选中",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(IconSize)
                )
            }
        }
        Text(
            text = "按自己的视角记录今天，使用全部照片与补充说明",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ObserverPickerOption(observer: Observer, selected: Boolean, onClick: () -> Unit) {
    PickerOptionCard(selected = selected, onClick = onClick) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(SmallSpacing)
        ) {
            Text(
                text = observer.name,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(FULL_WEIGHT)
            )
            ObserverRelationshipChip(relationship = observer.relationship)
            if (selected) {
                Icon(
                    imageVector = Icons.Outlined.Check,
                    contentDescription = "已选中",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(IconSize)
                )
            }
        }
        Text(
            text = observer.identity,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = IDENTITY_MAX_LINES,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = formatKnowScopeSummaryZh(observer.knowScope),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun CoarsePlaceSelectorRow(
    selectedPlace: PlaceScope?,
    enabled: Boolean,
    onSelectPlace: (PlaceScope?) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(TightSpacing)
    ) {
        Text(
            text = "该观测者只看特定地点，可标注今日场景",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(SmallSpacing),
            modifier = Modifier.fillMaxWidth()
        ) {
            items(
                items = CoarsePlaceOptions,
                key = { it?.wireValue ?: "unspecified" }
            ) { place ->
                FilterChip(
                    selected = selectedPlace == place,
                    enabled = enabled,
                    onClick = { onSelectPlace(place) },
                    label = { Text(text = place?.displayNameZh ?: "不指定") }
                )
            }
        }
    }
}

@Composable
fun EmptyFactsGuidanceCard(
    observerName: String,
    message: String,
    selectedObserverId: String?,
    onQuickSwitchObserver: (String) -> Unit,
    onSwitchObserver: () -> Unit,
    onUseFirstPerson: () -> Unit,
    modifier: Modifier = Modifier
) {
    val recommendedId = if (selectedObserverId == PresetObservers.ID_A_CI) {
        PresetObservers.ID_UNIT_07
    } else {
        PresetObservers.ID_A_CI
    }
    val recommendedLabel = if (recommendedId == PresetObservers.ID_A_CI) {
        "换「阿刺」来写"
    } else {
        "换「编号 07」来写"
    }
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(CardCornerRadius),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        border = BorderStroke(CardBorderWidth, MaterialTheme.colorScheme.outline)
    ) {
        Column(
            modifier = Modifier.padding(CardPadding),
            verticalArrangement = Arrangement.spacedBy(SectionSpacing)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(SmallSpacing)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(IconSize)
                )
                Text(
                    text = "「$observerName」暂时没有看见可用素材",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(SectionSpacing)
            ) {
                Button(
                    onClick = { onQuickSwitchObserver(recommendedId) },
                    modifier = Modifier.weight(FULL_WEIGHT)
                ) {
                    Text(text = recommendedLabel)
                }
                OutlinedButton(
                    onClick = onSwitchObserver,
                    modifier = Modifier.weight(FULL_WEIGHT)
                ) {
                    Text(text = "选其他观测者")
                }
            }
            TextButton(
                onClick = onUseFirstPerson,
                modifier = Modifier.align(Alignment.End)
            ) {
                Text(text = "改用第一人称")
            }
        }
    }
}
