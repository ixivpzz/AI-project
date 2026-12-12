package io.github.ixivpzz.aidiary.ui.detail

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.ixivpzz.aidiary.domain.model.DiaryWithAssets
import io.github.ixivpzz.aidiary.domain.model.Observer
import io.github.ixivpzz.aidiary.domain.model.Perspective
import io.github.ixivpzz.aidiary.ui.observer.ObserverRelationshipChip

private val CardCornerRadius = 14.dp
private val InnerCornerRadius = 10.dp
private val CardPadding = 14.dp
private val CompactPadding = 12.dp
private val SmallSpacing = 8.dp
private val TightSpacing = 4.dp
private val CardBorderWidth = 1.dp
private val IconSize = 18.dp
private val ProgressSize = 16.dp
private val ProgressStrokeWidth = 2.dp
private const val FULL_WEIGHT = 1f

@Composable
fun ObserverAttributionBanner(
    observer: Observer?,
    isObserverDiary: Boolean,
    onInspectPersona: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (!isObserverDiary) return
    if (observer != null) {
        Surface(
            onClick = onInspectPersona,
            shape = RoundedCornerShape(CardCornerRadius),
            color = MaterialTheme.colorScheme.secondaryContainer,
            modifier = modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(CompactPadding),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(SmallSpacing)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Visibility,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(IconSize)
                )
                Text(
                    text = "由 ${observer.name} 记录 · 点击查看人设卡",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.weight(FULL_WEIGHT)
                )
                ObserverRelationshipChip(relationship = observer.relationship)
            }
        }
    } else {
        Surface(
            shape = RoundedCornerShape(CardCornerRadius),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(CompactPadding),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(SmallSpacing)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(IconSize)
                )
                Text(
                    text = "由已删除的观测者记录",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun DiaryUnknownsCard(unknowns: String, modifier: Modifier = Modifier) {
    val trimmed = unknowns.trim()
    if (trimmed.isEmpty()) return
    Surface(
        shape = RoundedCornerShape(CardCornerRadius),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(CardBorderWidth, MaterialTheme.colorScheme.outline),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(CardPadding),
            verticalArrangement = Arrangement.spacedBy(TightSpacing)
        ) {
            Text(
                text = "TA 没看见的部分",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = trimmed,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
fun DiaryVersionSwitcherRow(
    currentDiaryId: String,
    versions: List<DiaryWithAssets>,
    observerNamesById: Map<String, String>,
    onSelectVersion: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (versions.size <= 1) return
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(TightSpacing)
    ) {
        Text(
            text = "视角版本（${versions.size}）",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(SmallSpacing),
            modifier = Modifier.fillMaxWidth()
        ) {
            items(
                items = versions,
                key = { it.entry.id }
            ) { version ->
                val isCurrent = version.entry.id == currentDiaryId
                FilterChip(
                    selected = isCurrent,
                    onClick = {
                        if (!isCurrent) {
                            onSelectVersion(version.entry.id)
                        }
                    },
                    label = { Text(text = resolveVersionLabel(version, observerNamesById)) }
                )
            }
        }
    }
}

@Composable
fun ObserverRewriteOptionsCard(
    observers: List<Observer>,
    currentObserverId: String?,
    isRewriting: Boolean,
    errorMessage: String?,
    showError: Boolean,
    onRewriteWithObserver: (String) -> Unit,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier
) {
    val candidates = observers.filter { it.id != currentObserverId }
    if (candidates.isEmpty()) return
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(CardCornerRadius),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(CardBorderWidth, MaterialTheme.colorScheme.outline)
    ) {
        Column(
            modifier = Modifier.padding(CardPadding),
            verticalArrangement = Arrangement.spacedBy(SmallSpacing)
        ) {
            Text(
                text = "换一个观测者视角再写一版",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "用同一天的照片尝试不同观测者的口吻，当前版本会完整保留，可在顶部随时切换对比。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (showError && !errorMessage.isNullOrBlank()) {
                RewriteErrorBanner(message = errorMessage, onDismiss = onDismissError)
            }
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(SmallSpacing),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(items = candidates, key = { it.id }) { observer ->
                    FilterChip(
                        selected = false,
                        enabled = !isRewriting,
                        onClick = { onRewriteWithObserver(observer.id) },
                        label = { Text(text = observer.name) }
                    )
                }
            }
        }
    }
}

@Composable
fun RewriteFirstPersonCard(
    isRewriting: Boolean,
    errorMessage: String?,
    onRewriteFirstPerson: () -> Unit,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(CardCornerRadius),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(CardBorderWidth, MaterialTheme.colorScheme.outline)
    ) {
        Column(
            modifier = Modifier.padding(CardPadding),
            verticalArrangement = Arrangement.spacedBy(SmallSpacing)
        ) {
            Text(
                text = "生成第一人称版本，原观测者版本会完整保留，可随时切回",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            errorMessage?.takeIf { it.isNotBlank() }?.let { message ->
                RewriteErrorBanner(message = message, onDismiss = onDismissError)
            }
            OutlinedButton(
                onClick = onRewriteFirstPerson,
                enabled = !isRewriting,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (isRewriting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(ProgressSize),
                        strokeWidth = ProgressStrokeWidth
                    )
                    Spacer(modifier = Modifier.width(SmallSpacing))
                    Text(text = "正在生成第一人称版本…")
                } else {
                    Icon(
                        imageVector = Icons.Outlined.Edit,
                        contentDescription = null,
                        modifier = Modifier.size(IconSize)
                    )
                    Spacer(modifier = Modifier.width(SmallSpacing))
                    Text(text = "用我自己的语气重写")
                }
            }
        }
    }
}

@Composable
fun SensitiveDayNoticeCard(
    isRewriting: Boolean,
    onSwitchToRecordMode: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(CardCornerRadius),
        color = MaterialTheme.colorScheme.secondaryContainer,
        border = BorderStroke(CardBorderWidth, MaterialTheme.colorScheme.outline),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(CardPadding),
            verticalArrangement = Arrangement.spacedBy(SmallSpacing)
        ) {
            Text(
                text = "今天要不要换一种更克制的说法？",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
            Text(
                text = "可以改用不评价、不调侃的记录模式重新整理，原版本仍会保留。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(
                onClick = onSwitchToRecordMode,
                enabled = !isRewriting,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (isRewriting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(ProgressSize),
                        strokeWidth = ProgressStrokeWidth,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(modifier = Modifier.width(SmallSpacing))
                    Text(text = "正在切换为记录模式…")
                } else {
                    Text(text = "换成记录模式（编号 07）")
                }
            }
            TextButton(
                onClick = onDismiss,
                enabled = !isRewriting,
                modifier = Modifier.align(Alignment.End)
            ) {
                Text(text = "保持现在这样")
            }
        }
    }
}

@Composable
private fun RewriteErrorBanner(message: String, onDismiss: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(InnerCornerRadius),
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(start = CompactPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(SmallSpacing)
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier
                    .weight(FULL_WEIGHT)
                    .padding(vertical = SmallSpacing)
            )
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = "关闭提示",
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.size(IconSize)
                )
            }
        }
    }
}

private fun resolveVersionLabel(version: DiaryWithAssets, observerNamesById: Map<String, String>): String {
    val entry = version.entry
    return if (entry.perspective == Perspective.FIRST && entry.observerId == null) {
        "我自己（第一人称）"
    } else {
        entry.observerId?.let { observerNamesById[it] }?.takeIf { it.isNotBlank() } ?: "观测者版本"
    }
}
