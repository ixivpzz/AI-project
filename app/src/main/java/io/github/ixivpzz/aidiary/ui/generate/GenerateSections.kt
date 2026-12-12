package io.github.ixivpzz.aidiary.ui.generate

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.ixivpzz.aidiary.core.time.DateUtils
import io.github.ixivpzz.aidiary.domain.model.AssetKind
import io.github.ixivpzz.aidiary.domain.model.ErrorKind
import io.github.ixivpzz.aidiary.domain.model.ScannedPhoto
import io.github.ixivpzz.aidiary.ui.components.PhotoThumbnail
import io.github.ixivpzz.aidiary.ui.components.StatusBadge

private val BannerRadius = 14.dp
private val CardPadding = 14.dp
private val ItemSpacing = 8.dp
private val GridSpacing = 10.dp
private val RemoveButtonSize = 28.dp
private val RemoveIconSize = 16.dp
private val SmallIconSize = 14.dp
private val CardBorderWidth = 1.dp
private val ZeroCornerRadius = 0.dp
private const val GRID_COLUMNS = 2
private const val FALLBACK_BODY_MIN_LINES = 6
private const val PHOTO_ASPECT_RATIO = 1.1f
private const val OVERLAY_SCRIM_ALPHA = 0.72f
private const val FULL_WEIGHT = 1f

@Composable
fun ApiNotConfiguredBanner(onOpenSettings: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(BannerRadius),
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(CardPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "先去设置里连接你的 AI，即可根据照片自动写日记",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.weight(FULL_WEIGHT)
            )
            Spacer(modifier = Modifier.width(ItemSpacing))
            TextButton(onClick = onOpenSettings) {
                Text(text = "去设置")
            }
        }
    }
}

@Composable
fun MediaNoticeBanner(message: String, onPickPhotos: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(BannerRadius),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(CardPadding),
            verticalArrangement = Arrangement.spacedBy(ItemSpacing)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(ItemSpacing)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(FULL_WEIGHT)
                )
            }
            TextButton(
                onClick = onPickPhotos,
                modifier = Modifier.align(Alignment.End)
            ) {
                Text(text = "使用系统选图器")
            }
        }
    }
}

@Composable
fun DeduplicationNoticeBanner(deduplicatedCount: Int) {
    Surface(
        shape = RoundedCornerShape(BannerRadius),
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = "已自动跳过 $deduplicatedCount 张重复照片",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.padding(CardPadding)
        )
    }
}

@Composable
fun DateChipSelector(
    groupedPhotos: Map<String, List<ScannedPhoto>>,
    selectedDate: String,
    onSelectDate: (String) -> Unit
) {
    val dates = groupedPhotos.keys.toList()
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(ItemSpacing),
        modifier = Modifier.fillMaxWidth()
    ) {
        items(dates, key = { it }) { date ->
            val count = groupedPhotos[date]?.size ?: 0
            FilterChip(
                selected = date == selectedDate,
                onClick = { onSelectDate(date) },
                label = {
                    Text(text = "${DateUtils.formatDisplayDateZh(date)} ($count)")
                }
            )
        }
    }
}

@Composable
fun PhotoAssetsGrid(photos: List<ScannedPhoto>, enabled: Boolean, onRemovePhoto: (String) -> Unit) {
    if (photos.isEmpty()) {
        Surface(
            shape = RoundedCornerShape(BannerRadius),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "当前日期还没有照片素材，可以从相册选图或写一句话开始。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(CardPadding)
            )
        }
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(GridSpacing)) {
        photos.chunked(GRID_COLUMNS).forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(GridSpacing)
            ) {
                rowItems.forEach { photo ->
                    PhotoAssetCard(
                        photo = photo,
                        enabled = enabled,
                        onRemove = { onRemovePhoto(photo.id) },
                        modifier = Modifier.weight(FULL_WEIGHT)
                    )
                }
                if (rowItems.size < GRID_COLUMNS) {
                    Spacer(modifier = Modifier.weight(FULL_WEIGHT))
                }
            }
        }
    }
}

@Composable
private fun PhotoAssetCard(photo: ScannedPhoto, enabled: Boolean, onRemove: () -> Unit, modifier: Modifier = Modifier) {
    val timeLabel = photo.takenAt?.let { DateUtils.formatTimeHm(it) } ?: "未知时间"
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(BannerRadius),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(CardBorderWidth, MaterialTheme.colorScheme.outline)
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(PHOTO_ASPECT_RATIO)
            ) {
                PhotoThumbnail(
                    uri = photo.uri,
                    contentDescription = "已选照片",
                    cornerRadius = ZeroCornerRadius,
                    modifier = Modifier.fillMaxSize()
                )
                if (enabled) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surface.copy(alpha = OVERLAY_SCRIM_ALPHA),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(ItemSpacing)
                            .size(RemoveButtonSize)
                    ) {
                        IconButton(onClick = onRemove) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = "移除照片",
                                modifier = Modifier.size(RemoveIconSize)
                            )
                        }
                    }
                }
            }
            PhotoAssetMetaRow(
                timeLabel = timeLabel,
                isScreenshot = photo.kind == AssetKind.SCREENSHOT,
                hasLocation = photo.lat != null && photo.lng != null
            )
        }
    }
}

@Composable
private fun PhotoAssetMetaRow(timeLabel: String, isScreenshot: Boolean, hasLocation: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(ItemSpacing),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ItemSpacing)
    ) {
        Text(
            text = timeLabel,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(FULL_WEIGHT)
        )
        if (hasLocation) {
            Icon(
                imageVector = Icons.Outlined.LocationOn,
                contentDescription = "包含位置信息",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(SmallIconSize)
            )
        }
        if (isScreenshot) {
            StatusBadge(text = "截图")
        }
    }
}

@Composable
fun GenerateLoadingCard() {
    Surface(
        shape = RoundedCornerShape(BannerRadius),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(CardPadding),
            verticalArrangement = Arrangement.spacedBy(ItemSpacing)
        ) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text(
                text = "正在压缩照片并生成日记，请稍候…",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun ParseFallbackCard(
    fallback: GeneratePhase.ParseFallback,
    onTitleChange: (String) -> Unit,
    onBodyChange: (String) -> Unit,
    onSaveFallback: () -> Unit,
    onRetry: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(BannerRadius),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(CardBorderWidth, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(CardPadding),
            verticalArrangement = Arrangement.spacedBy(GridSpacing)
        ) {
            Text(
                text = "${fallback.userMessage}，已保留原文为草稿，你可以手动整理后保存",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error
            )
            OutlinedTextField(
                value = fallback.editableTitle,
                onValueChange = onTitleChange,
                label = { Text(text = "标题") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = fallback.editableBody,
                onValueChange = onBodyChange,
                label = { Text(text = "模型原始输出（可手动整理）") },
                minLines = FALLBACK_BODY_MIN_LINES,
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(GridSpacing)
            ) {
                OutlinedButton(
                    onClick = onRetry,
                    modifier = Modifier.weight(FULL_WEIGHT)
                ) {
                    Text(text = "换提示词重试")
                }
                Button(
                    onClick = onSaveFallback,
                    enabled = fallback.editableBody.isNotBlank(),
                    modifier = Modifier.weight(FULL_WEIGHT)
                ) {
                    Text(text = "保存整理结果")
                }
            }
        }
    }
}

@Composable
fun GenerateErrorCard(errorState: GeneratePhase.Error, onRetry: () -> Unit, onOpenSettings: () -> Unit) {
    val requiresSettings = errorState.error.kind in setOf(
        ErrorKind.NOT_CONFIGURED,
        ErrorKind.AUTH_FAILED,
        ErrorKind.INSUFFICIENT_QUOTA
    )
    Surface(
        shape = RoundedCornerShape(BannerRadius),
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(CardPadding),
            verticalArrangement = Arrangement.spacedBy(ItemSpacing)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(ItemSpacing)
            ) {
                Icon(
                    imageVector = Icons.Outlined.ErrorOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
                Text(
                    text = errorState.error.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.weight(FULL_WEIGHT)
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                if (requiresSettings) {
                    TextButton(onClick = onOpenSettings) {
                        Text(text = "去设置")
                    }
                }
                if (errorState.error.retryable) {
                    TextButton(onClick = onRetry) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(RemoveIconSize)
                        )
                        Spacer(modifier = Modifier.width(SmallIconSize))
                        Text(text = "重试")
                    }
                }
            }
        }
    }
}
