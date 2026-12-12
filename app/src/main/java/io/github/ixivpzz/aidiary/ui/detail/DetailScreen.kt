package io.github.ixivpzz.aidiary.ui.detail

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ixivpzz.aidiary.core.time.DateUtils
import io.github.ixivpzz.aidiary.domain.model.AssetKind
import io.github.ixivpzz.aidiary.domain.model.DiaryEntry
import io.github.ixivpzz.aidiary.domain.model.DiaryMood
import io.github.ixivpzz.aidiary.domain.model.DiaryStatus
import io.github.ixivpzz.aidiary.domain.model.DiaryWithAssets
import io.github.ixivpzz.aidiary.domain.model.SourceAsset
import io.github.ixivpzz.aidiary.ui.components.ConfirmActionDialog
import io.github.ixivpzz.aidiary.ui.components.MarkdownDiaryBody
import io.github.ixivpzz.aidiary.ui.components.MoodChip
import io.github.ixivpzz.aidiary.ui.components.PhotoThumbnail
import io.github.ixivpzz.aidiary.ui.components.StatusBadge
import io.github.ixivpzz.aidiary.ui.observer.ObserverPersonaDialog

private val ScreenHorizontalPadding = 20.dp
private val SectionSpacing = 14.dp
private val SmallSpacing = 8.dp
private val CardCornerRadius = 14.dp
private val CardPadding = 12.dp
private val CardBorderWidth = 1.dp
private val AssetThumbnailSize = 84.dp
private val AssetThumbnailRadius = 10.dp
private val BottomSpacer = 28.dp
private val IconSizeSmall = 18.dp
private const val MOOD_COLUMNS = 3
private const val EDIT_BODY_MIN_LINES = 10
private const val FULL_WEIGHT = 1f

@Composable
fun DetailScreen(
    viewModel: DetailViewModel,
    onBack: () -> Unit,
    onResumeGenerate: (String) -> Unit,
    onDeleted: () -> Unit,
    onSwitchDiary: (String) -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                DetailEvent.Deleted -> onDeleted()
                is DetailEvent.SwitchDiary -> onSwitchDiary(event.diaryId)
            }
        }
    }

    DetailScreenContent(
        uiState = uiState,
        onBack = onBack,
        onEnterEdit = viewModel::enterEditMode,
        onCancelEdit = viewModel::cancelEdit,
        onSaveEdit = viewModel::saveEdits,
        onTitleChange = viewModel::updateEditTitle,
        onBodyChange = viewModel::updateEditBodyMd,
        onMoodChange = viewModel::updateEditMood,
        onRequestDelete = viewModel::requestDelete,
        onDismissDelete = viewModel::dismissDelete,
        onConfirmDelete = viewModel::confirmDelete,
        onResumeGenerate = onResumeGenerate,
        onInspectPersona = viewModel::openPersonaDialog,
        onDismissPersona = viewModel::dismissPersonaDialog,
        onSelectVersion = onSwitchDiary,
        onRewriteFirstPerson = viewModel::rewriteAsFirstPerson,
        onRewriteRecordMode = viewModel::rewriteAsRecordMode,
        onRewriteWithObserver = viewModel::rewriteWithObserver,
        onDismissSensitiveDay = viewModel::dismissSensitiveDayBanner,
        onDismissRewriteError = viewModel::dismissRewriteError
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreenContent(
    uiState: DetailUiState,
    onBack: () -> Unit,
    onEnterEdit: () -> Unit,
    onCancelEdit: () -> Unit,
    onSaveEdit: () -> Unit,
    onTitleChange: (String) -> Unit,
    onBodyChange: (String) -> Unit,
    onMoodChange: (DiaryMood) -> Unit,
    onRequestDelete: () -> Unit,
    onDismissDelete: () -> Unit,
    onConfirmDelete: () -> Unit,
    onResumeGenerate: (String) -> Unit,
    onInspectPersona: () -> Unit = {},
    onDismissPersona: () -> Unit = {},
    onSelectVersion: (String) -> Unit = {},
    onRewriteFirstPerson: () -> Unit = {},
    onRewriteRecordMode: () -> Unit = {},
    onRewriteWithObserver: (String) -> Unit = {},
    onDismissSensitiveDay: () -> Unit = {},
    onDismissRewriteError: () -> Unit = {}
) {
    if (uiState.showDeleteDialog) {
        ConfirmActionDialog(
            title = "删除这篇日记？",
            message = "删除后将同时清除本篇日记及本地缓存，不会删除手机相册原图",
            confirmLabel = "删除",
            onConfirm = onConfirmDelete,
            onDismiss = onDismissDelete
        )
    }
    if (uiState.showPersonaDialog && uiState.observer != null) {
        ObserverPersonaDialog(
            observer = uiState.observer,
            onDismiss = onDismissPersona
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            DetailTopBar(
                isEditing = uiState.isEditing,
                hasDiary = uiState.diary != null,
                isSaving = uiState.isSaving,
                onBack = onBack,
                onEnterEdit = onEnterEdit,
                onCancelEdit = onCancelEdit,
                onSaveEdit = onSaveEdit,
                onRequestDelete = onRequestDelete
            )
        }
    ) { innerPadding ->
        DetailBody(
            uiState = uiState,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            onBack = onBack,
            onTitleChange = onTitleChange,
            onBodyChange = onBodyChange,
            onMoodChange = onMoodChange,
            onResumeGenerate = onResumeGenerate,
            onInspectPersona = onInspectPersona,
            onSelectVersion = onSelectVersion,
            onRewriteFirstPerson = onRewriteFirstPerson,
            onRewriteRecordMode = onRewriteRecordMode,
            onRewriteWithObserver = onRewriteWithObserver,
            onDismissSensitiveDay = onDismissSensitiveDay,
            onDismissRewriteError = onDismissRewriteError
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DetailTopBar(
    isEditing: Boolean,
    hasDiary: Boolean,
    isSaving: Boolean,
    onBack: () -> Unit,
    onEnterEdit: () -> Unit,
    onCancelEdit: () -> Unit,
    onSaveEdit: () -> Unit,
    onRequestDelete: () -> Unit
) {
    TopAppBar(
        title = {
            Text(
                text = if (isEditing) "编辑日记" else "日记详情",
                style = MaterialTheme.typography.titleMedium
            )
        },
        navigationIcon = {
            if (isEditing) {
                TextButton(onClick = onCancelEdit, enabled = !isSaving) {
                    Text(text = "取消")
                }
            } else {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "返回"
                    )
                }
            }
        },
        actions = {
            if (hasDiary && isEditing) {
                TextButton(onClick = onSaveEdit, enabled = !isSaving) {
                    Text(text = if (isSaving) "保存中" else "保存")
                }
            } else if (hasDiary) {
                IconButton(onClick = onEnterEdit) {
                    Icon(imageVector = Icons.Outlined.Edit, contentDescription = "编辑")
                }
                IconButton(onClick = onRequestDelete) {
                    Icon(imageVector = Icons.Outlined.Delete, contentDescription = "删除")
                }
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background,
            titleContentColor = MaterialTheme.colorScheme.onBackground
        )
    )
}

@Composable
private fun DetailBody(
    uiState: DetailUiState,
    modifier: Modifier = Modifier,
    onBack: () -> Unit,
    onTitleChange: (String) -> Unit,
    onBodyChange: (String) -> Unit,
    onMoodChange: (DiaryMood) -> Unit,
    onResumeGenerate: (String) -> Unit,
    onInspectPersona: () -> Unit,
    onSelectVersion: (String) -> Unit,
    onRewriteFirstPerson: () -> Unit,
    onRewriteRecordMode: () -> Unit,
    onRewriteWithObserver: (String) -> Unit,
    onDismissSensitiveDay: () -> Unit,
    onDismissRewriteError: () -> Unit
) {
    val diary = uiState.diary
    when {
        uiState.isLoading -> {
            Box(modifier = modifier, contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
        diary == null -> {
            DiaryMissingState(onBack = onBack, modifier = modifier)
        }
        uiState.isEditing -> {
            DiaryEditContent(
                uiState = uiState,
                onTitleChange = onTitleChange,
                onBodyChange = onBodyChange,
                onMoodChange = onMoodChange,
                modifier = modifier
            )
        }
        else -> {
            DiaryReadContent(
                uiState = uiState,
                diary = diary,
                onResumeGenerate = { onResumeGenerate(diary.entry.id) },
                onInspectPersona = onInspectPersona,
                onSelectVersion = onSelectVersion,
                onRewriteFirstPerson = onRewriteFirstPerson,
                onRewriteRecordMode = onRewriteRecordMode,
                onRewriteWithObserver = onRewriteWithObserver,
                onDismissSensitiveDay = onDismissSensitiveDay,
                onDismissRewriteError = onDismissRewriteError,
                modifier = modifier
            )
        }
    }
}

@Composable
private fun DiaryMissingState(onBack: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(ScreenHorizontalPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = "未找到这篇日记",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(modifier = Modifier.height(SectionSpacing))
        OutlinedButton(onClick = onBack) {
            Text(text = "返回时间线")
        }
    }
}

@Composable
private fun DiaryReadContent(
    uiState: DetailUiState,
    diary: DiaryWithAssets,
    onResumeGenerate: () -> Unit,
    onInspectPersona: () -> Unit,
    onSelectVersion: (String) -> Unit,
    onRewriteFirstPerson: () -> Unit,
    onRewriteRecordMode: () -> Unit,
    onRewriteWithObserver: (String) -> Unit,
    onDismissSensitiveDay: () -> Unit,
    onDismissRewriteError: () -> Unit,
    modifier: Modifier = Modifier
) {
    val entry = diary.entry
    val title = entry.title?.takeIf { it.isNotBlank() } ?: "未命名日记"
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = ScreenHorizontalPadding),
        verticalArrangement = Arrangement.spacedBy(SectionSpacing)
    ) {
        DiaryObserverHeaderSections(
            uiState = uiState,
            currentDiaryId = entry.id,
            onSelectVersion = onSelectVersion,
            onRewriteRecordMode = onRewriteRecordMode,
            onDismissSensitiveDay = onDismissSensitiveDay,
            onInspectPersona = onInspectPersona
        )
        DetailMetaHeader(localDate = entry.localDate, status = entry.status, mood = entry.mood)
        Text(
            text = title,
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground
        )
        if (!entry.model.isNullOrBlank()) {
            Text(
                text = "由 ${entry.model} 辅助整理",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (entry.bodyMd.isNotBlank()) {
            MarkdownDiaryBody(markdown = entry.bodyMd)
        } else {
            Text(
                text = "这篇草稿暂无正文，可以继续 AI 生成或点击右上角手动编辑。",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        DiaryObserverFooterSections(
            uiState = uiState,
            entry = entry,
            onRewriteFirstPerson = onRewriteFirstPerson,
            onRewriteWithObserver = onRewriteWithObserver,
            onDismissRewriteError = onDismissRewriteError
        )
        if (entry.status == DiaryStatus.DRAFT) {
            Button(onClick = onResumeGenerate, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(IconSizeSmall))
                Spacer(modifier = Modifier.width(SmallSpacing))
                Text(text = "继续 AI 生成")
            }
        }
        if (diary.assets.isNotEmpty()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            DetailAssetsSection(assets = diary.assets)
        }
        Spacer(modifier = Modifier.height(BottomSpacer))
    }
}

@Composable
private fun DiaryObserverFooterSections(
    uiState: DetailUiState,
    entry: DiaryEntry,
    onRewriteFirstPerson: () -> Unit,
    onRewriteWithObserver: (String) -> Unit,
    onDismissRewriteError: () -> Unit
) {
    entry.unknowns?.takeIf { it.isNotBlank() }?.let { unknowns ->
        DiaryUnknownsCard(unknowns = unknowns)
    }
    if (uiState.isObserverDiary) {
        RewriteFirstPersonCard(
            isRewriting = uiState.isRewriting,
            errorMessage = uiState.rewriteErrorMessage,
            onRewriteFirstPerson = onRewriteFirstPerson,
            onDismissError = onDismissRewriteError
        )
    }
    ObserverRewriteOptionsCard(
        observers = uiState.availableObservers,
        currentObserverId = entry.observerId,
        isRewriting = uiState.isRewriting,
        errorMessage = uiState.rewriteErrorMessage,
        showError = !uiState.isObserverDiary,
        onRewriteWithObserver = onRewriteWithObserver,
        onDismissError = onDismissRewriteError
    )
}

@Composable
private fun DiaryObserverHeaderSections(
    uiState: DetailUiState,
    currentDiaryId: String,
    onSelectVersion: (String) -> Unit,
    onRewriteRecordMode: () -> Unit,
    onDismissSensitiveDay: () -> Unit,
    onInspectPersona: () -> Unit
) {
    if (uiState.versionGroup.size > 1) {
        DiaryVersionSwitcherRow(
            currentDiaryId = currentDiaryId,
            versions = uiState.versionGroup,
            observerNamesById = uiState.observerNamesById,
            onSelectVersion = onSelectVersion
        )
    }
    if (uiState.showSensitiveDayNotice) {
        SensitiveDayNoticeCard(
            isRewriting = uiState.isRewriting,
            onSwitchToRecordMode = onRewriteRecordMode,
            onDismiss = onDismissSensitiveDay
        )
    }
    ObserverAttributionBanner(
        observer = uiState.observer,
        isObserverDiary = uiState.isObserverDiary,
        onInspectPersona = onInspectPersona
    )
}

@Composable
private fun DetailMetaHeader(localDate: String, status: DiaryStatus, mood: DiaryMood?) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(SmallSpacing)
    ) {
        Text(
            text = DateUtils.formatDisplayDateZh(localDate),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(FULL_WEIGHT)
        )
        when (status) {
            DiaryStatus.DRAFT -> StatusBadge(text = "草稿")
            DiaryStatus.EDITED -> StatusBadge(text = "已编辑")
            DiaryStatus.GENERATED -> Unit
        }
        if (mood != null) {
            MoodChip(mood = mood)
        }
    }
}

@Composable
private fun DetailAssetsSection(assets: List<SourceAsset>) {
    Column(verticalArrangement = Arrangement.spacedBy(SmallSpacing)) {
        Text(
            text = "记录素材（${assets.size}）",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onBackground
        )
        assets.forEach { asset ->
            DetailAssetItemCard(asset = asset)
        }
    }
}

@Composable
private fun DetailAssetItemCard(asset: SourceAsset) {
    val timeText = asset.takenAt?.let { DateUtils.formatTimeHm(it) } ?: "未知时间"
    Card(
        shape = RoundedCornerShape(CardCornerRadius),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(CardBorderWidth, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(CardPadding),
            horizontalArrangement = Arrangement.spacedBy(CardPadding),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PhotoThumbnail(
                uri = asset.uri,
                contentDescription = "日记来源照片",
                cornerRadius = AssetThumbnailRadius,
                modifier = Modifier.size(AssetThumbnailSize)
            )
            Column(
                modifier = Modifier.weight(FULL_WEIGHT),
                verticalArrangement = Arrangement.spacedBy(SmallSpacing)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(SmallSpacing)
                ) {
                    Text(
                        text = timeText,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (asset.kind == AssetKind.SCREENSHOT) {
                        StatusBadge(text = "截图")
                    }
                }
                val caption = asset.caption?.trim().orEmpty()
                if (caption.isNotEmpty()) {
                    Text(
                        text = "为什么用它：$caption",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
private fun DiaryEditContent(
    uiState: DetailUiState,
    onTitleChange: (String) -> Unit,
    onBodyChange: (String) -> Unit,
    onMoodChange: (DiaryMood) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = ScreenHorizontalPadding),
        verticalArrangement = Arrangement.spacedBy(SectionSpacing)
    ) {
        if (!uiState.errorMessage.isNullOrBlank()) {
            Text(
                text = uiState.errorMessage,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error
            )
        }
        OutlinedTextField(
            value = uiState.editTitle,
            onValueChange = onTitleChange,
            label = { Text(text = "标题") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            text = "心情标签",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        MoodSelectorGrid(
            selectedMood = uiState.editMood,
            onMoodChange = onMoodChange
        )
        OutlinedTextField(
            value = uiState.editBodyMd,
            onValueChange = onBodyChange,
            label = { Text(text = "正文（支持 Markdown）") },
            minLines = EDIT_BODY_MIN_LINES,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(BottomSpacer))
    }
}

@Composable
private fun MoodSelectorGrid(selectedMood: DiaryMood, onMoodChange: (DiaryMood) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(SmallSpacing)) {
        DiaryMood.entries.chunked(MOOD_COLUMNS).forEach { rowMoods ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(SmallSpacing)
            ) {
                rowMoods.forEach { mood ->
                    FilterChip(
                        selected = mood == selectedMood,
                        onClick = { onMoodChange(mood) },
                        label = { Text(text = mood.displayNameZh) },
                        modifier = Modifier.weight(FULL_WEIGHT)
                    )
                }
            }
        }
    }
}
