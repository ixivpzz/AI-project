package io.github.ixivpzz.aidiary.ui.timeline

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ixivpzz.aidiary.domain.model.DiaryMood
import io.github.ixivpzz.aidiary.domain.model.DiaryStatus
import io.github.ixivpzz.aidiary.domain.model.DiaryWithAssets
import io.github.ixivpzz.aidiary.domain.model.Perspective
import io.github.ixivpzz.aidiary.domain.model.SourceAsset
import io.github.ixivpzz.aidiary.ui.components.MoodChip
import io.github.ixivpzz.aidiary.ui.components.PhotoThumbnail
import io.github.ixivpzz.aidiary.ui.components.StatusBadge

private val ScreenHorizontalPadding = 20.dp
private val ListTopPadding = 12.dp
private val ListBottomFabPadding = 96.dp
private val SectionSpacing = 12.dp
private val CardCornerRadius = 16.dp
private val CardPadding = 16.dp
private val CardBorderWidth = 1.dp
private val ElementSpacing = 10.dp
private val SmallSpacing = 6.dp
private val ThumbnailSize = 68.dp
private val ThumbnailRadius = 10.dp
private val EmptyStateIconBoxSize = 72.dp
private val EmptyStateIconSize = 36.dp
private val EmptyStateHorizontalPadding = 32.dp
private val EmptyStateLargeGap = 24.dp
private const val MAX_PREVIEW_PHOTOS = 3
private const val SUMMARY_MAX_LINES = 3
private const val FULL_WEIGHT = 1f

@Composable
fun TimelineScreen(
    viewModel: TimelineViewModel,
    onWriteToday: () -> Unit,
    onResumeDraft: (String) -> Unit,
    onOpenDetail: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenObservers: () -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    TimelineScreenContent(
        uiState = uiState,
        onWriteToday = onWriteToday,
        onResumeDraft = onResumeDraft,
        onOpenDetail = onOpenDetail,
        onOpenSettings = onOpenSettings,
        onOpenObservers = onOpenObservers
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimelineScreenContent(
    uiState: TimelineUiState,
    onWriteToday: () -> Unit,
    onResumeDraft: (String) -> Unit,
    onOpenDetail: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenObservers: () -> Unit = {}
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "AI 日记本",
                        style = MaterialTheme.typography.titleMedium
                    )
                },
                actions = {
                    IconButton(onClick = onOpenObservers) {
                        Icon(
                            imageVector = Icons.Outlined.Visibility,
                            contentDescription = "观测者"
                        )
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            imageVector = Icons.Outlined.Settings,
                            contentDescription = "设置"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground
                )
            )
        },
        floatingActionButton = {
            if (!uiState.isLoading && !uiState.isEmpty) {
                ExtendedFloatingActionButton(
                    onClick = onWriteToday,
                    icon = {
                        Icon(
                            imageVector = Icons.Outlined.Edit,
                            contentDescription = null
                        )
                    },
                    text = { Text(text = "写今天") },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            }
        }
    ) { innerPadding ->
        TimelineBody(
            uiState = uiState,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            onWriteToday = onWriteToday,
            onResumeDraft = onResumeDraft,
            onOpenDetail = onOpenDetail,
            onOpenSettings = onOpenSettings
        )
    }
}

@Composable
private fun TimelineBody(
    uiState: TimelineUiState,
    modifier: Modifier = Modifier,
    onWriteToday: () -> Unit,
    onResumeDraft: (String) -> Unit,
    onOpenDetail: (String) -> Unit,
    onOpenSettings: () -> Unit
) {
    when {
        uiState.isLoading -> {
            Box(
                modifier = modifier,
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
        }
        uiState.isEmpty -> {
            TimelineEmptyState(
                isApiConfigured = uiState.isApiConfigured,
                onWriteToday = onWriteToday,
                onOpenSettings = onOpenSettings,
                modifier = modifier
            )
        }
        else -> {
            TimelineDiaryList(
                sections = uiState.sections,
                observerNamesById = uiState.observerNamesById,
                isApiConfigured = uiState.isApiConfigured,
                onOpenDetail = onOpenDetail,
                onResumeDraft = onResumeDraft,
                onOpenSettings = onOpenSettings,
                modifier = modifier
            )
        }
    }
}

@Composable
private fun TimelineEmptyState(
    isApiConfigured: Boolean,
    onWriteToday: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(horizontal = EmptyStateHorizontalPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            modifier = Modifier.size(EmptyStateIconBoxSize),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.MenuBook,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(EmptyStateIconSize)
                )
            }
        }
        Spacer(modifier = Modifier.height(EmptyStateLargeGap))
        Text(
            text = "记录只属于你的今天",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(ElementSpacing))
        Text(
            text = "从今天的照片开始，写一篇只存在手机里的日记",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(EmptyStateLargeGap))
        Button(
            onClick = onWriteToday,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(text = "写今天")
        }
        if (!isApiConfigured) {
            Spacer(modifier = Modifier.height(ElementSpacing))
            OutlinedButton(
                onClick = onOpenSettings,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(text = "先去连接 AI")
            }
        }
    }
}

@Composable
private fun TimelineDiaryList(
    sections: List<TimelineDateSection>,
    observerNamesById: Map<String, String>,
    isApiConfigured: Boolean,
    onOpenDetail: (String) -> Unit,
    onResumeDraft: (String) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(
            start = ScreenHorizontalPadding,
            end = ScreenHorizontalPadding,
            top = ListTopPadding,
            bottom = ListBottomFabPadding
        ),
        verticalArrangement = Arrangement.spacedBy(SectionSpacing)
    ) {
        if (!isApiConfigured) {
            item(key = "api_setup_banner") {
                ApiSetupReminderCard(onOpenSettings = onOpenSettings)
            }
        }
        sections.forEach { section ->
            item(key = "header_${section.localDate}") {
                Text(
                    text = section.displayDateZh,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = SmallSpacing)
                )
            }
            items(
                items = section.diaries,
                key = { it.entry.id }
            ) { diary ->
                TimelineDiaryCard(
                    diary = diary,
                    observerName = diary.entry.observerId?.let { observerNamesById[it] },
                    onClick = { onOpenDetail(diary.entry.id) },
                    onResumeDraft = { onResumeDraft(diary.entry.id) }
                )
            }
        }
    }
}

@Composable
private fun ApiSetupReminderCard(onOpenSettings: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(CardCornerRadius),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(CardPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "尚未配置模型接口，设置后即可用照片写日记",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(FULL_WEIGHT)
            )
            Spacer(modifier = Modifier.width(SmallSpacing))
            TextButton(onClick = onOpenSettings) {
                Text(text = "去设置")
            }
        }
    }
}

@Composable
private fun TimelineDiaryCard(
    diary: DiaryWithAssets,
    observerName: String?,
    onClick: () -> Unit,
    onResumeDraft: () -> Unit
) {
    val entry = diary.entry
    val displayTitle = entry.title?.takeIf { it.isNotBlank() } ?: "未命名日记"
    val bodyText = entry.bodyMd.trim()
    val isObserverEntry = entry.perspective != Perspective.FIRST || entry.observerId != null

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(CardCornerRadius),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(CardBorderWidth, MaterialTheme.colorScheme.outline)
    ) {
        Column(
            modifier = Modifier.padding(CardPadding),
            verticalArrangement = Arrangement.spacedBy(ElementSpacing)
        ) {
            DiaryCardHeader(
                title = displayTitle,
                status = entry.status,
                mood = entry.mood
            )
            if (isObserverEntry) {
                ObserverTimelineBadge(observerName = observerName)
            }
            Text(
                text = bodyText.ifEmpty { "尚未生成正文，可点击查看或继续生成" },
                style = MaterialTheme.typography.bodyMedium,
                color = if (bodyText.isNotEmpty()) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = SUMMARY_MAX_LINES,
                overflow = TextOverflow.Ellipsis
            )
            if (diary.assets.isNotEmpty()) {
                DiaryCardThumbnails(assets = diary.assets)
            }
            if (entry.status == DiaryStatus.DRAFT) {
                DiaryCardDraftFooter(onResumeDraft = onResumeDraft)
            }
        }
    }
}

@Composable
private fun ObserverTimelineBadge(observerName: String?) {
    val label = observerName?.takeIf { it.isNotBlank() }?.let { "由 $it 记录" } ?: "由观测者记录"
    Surface(
        shape = RoundedCornerShape(SmallSpacing),
        color = MaterialTheme.colorScheme.secondaryContainer
    ) {
        Row(
            modifier = Modifier.padding(horizontal = ElementSpacing, vertical = SmallSpacing / 2),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(SmallSpacing)
        ) {
            Icon(
                imageVector = Icons.Outlined.Visibility,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(ElementSpacing + SmallSpacing / 2)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }
    }
}

@Composable
private fun DiaryCardHeader(title: String, status: DiaryStatus, mood: DiaryMood?) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(SmallSpacing)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(FULL_WEIGHT)
        )
        if (status == DiaryStatus.DRAFT) {
            StatusBadge(text = "草稿")
        }
        if (mood != null) {
            MoodChip(mood = mood)
        }
    }
}

@Composable
private fun DiaryCardThumbnails(assets: List<SourceAsset>) {
    val previews = assets.take(MAX_PREVIEW_PHOTOS)
    val overflowCount = (assets.size - MAX_PREVIEW_PHOTOS).coerceAtLeast(0)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(SmallSpacing)
    ) {
        previews.forEach { asset ->
            PhotoThumbnail(
                uri = asset.uri,
                contentDescription = "日记照片缩略图",
                cornerRadius = ThumbnailRadius,
                modifier = Modifier.size(ThumbnailSize)
            )
        }
        if (overflowCount > 0) {
            Text(
                text = "共 ${assets.size} 张",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = SmallSpacing)
            )
        }
    }
}

@Composable
private fun DiaryCardDraftFooter(onResumeDraft: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End
    ) {
        TextButton(onClick = onResumeDraft) {
            Icon(
                imageVector = Icons.Outlined.AutoAwesome,
                contentDescription = null,
                modifier = Modifier.size(ElementSpacing + SmallSpacing)
            )
            Spacer(modifier = Modifier.width(SmallSpacing))
            Text(text = "继续生成")
        }
    }
}
