package io.github.ixivpzz.aidiary.ui.generate

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Today
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ixivpzz.aidiary.core.media.MediaPermissionHelper
import io.github.ixivpzz.aidiary.core.media.PhotoPickerContract
import io.github.ixivpzz.aidiary.core.time.DateUtils
import io.github.ixivpzz.aidiary.domain.model.PlaceScope
import io.github.ixivpzz.aidiary.domain.model.ScannedPhoto
import io.github.ixivpzz.aidiary.domain.repository.ImageEncoder

private val ScreenHorizontalPadding = 20.dp
private val SectionSpacing = 14.dp
private val ButtonSpacing = 10.dp
private val SmallSpacing = 6.dp
private val BottomSpacer = 24.dp
private const val HINT_MAX_LINES = 3
private const val FULL_WEIGHT = 1f

@Composable
fun GenerateScreen(
    viewModel: GenerateViewModel,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenObservers: () -> Unit = {},
    onDiaryGenerated: (String) -> Unit
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is GenerateEvent.NavigateToDetail -> onDiaryGenerated(event.diaryId)
            }
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = PhotoPickerContract()
    ) { uris ->
        if (uris.isNotEmpty()) {
            val persisted = PhotoPickerContract.persistReadPermissions(context, uris)
            viewModel.onPhotosSelected(persisted)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        dispatchTodayPhotoQuery(context = context, viewModel = viewModel)
    }

    val handleReadTodayPhotos: () -> Unit = {
        val currentLevel = MediaPermissionHelper.checkMediaAccessLevel(context)
        if (MediaPermissionHelper.canQueryTodayMediaStore(currentLevel)) {
            dispatchTodayPhotoQuery(context = context, viewModel = viewModel)
        } else {
            permissionLauncher.launch(MediaPermissionHelper.requiredPermissionsForScan())
        }
    }

    GenerateScreenContent(
        uiState = uiState,
        onBack = onBack,
        onOpenSettings = onOpenSettings,
        onOpenObservers = {
            viewModel.dismissObserverPicker()
            onOpenObservers()
        },
        onOpenObserverPicker = viewModel::openObserverPicker,
        onDismissObserverPicker = viewModel::dismissObserverPicker,
        onSelectObserver = viewModel::selectObserver,
        onSelectPlace = viewModel::selectPlace,
        onPickPhotos = { photoPickerLauncher.launch(Unit) },
        onReadTodayPhotos = handleReadTodayPhotos,
        onSelectDate = viewModel::selectDate,
        onRemovePhoto = viewModel::removePhoto,
        onHintChange = viewModel::updateUserHint,
        onGenerate = viewModel::generateDiary,
        onFallbackTitleChange = viewModel::updateFallbackTitle,
        onFallbackBodyChange = viewModel::updateFallbackBody,
        onSaveFallback = viewModel::saveFallbackDraft
    )
}

private fun dispatchTodayPhotoQuery(context: Context, viewModel: GenerateViewModel) {
    val level = MediaPermissionHelper.checkMediaAccessLevel(context)
    val today = DateUtils.todayLocalDate()
    val uris = if (MediaPermissionHelper.canQueryTodayMediaStore(level)) {
        MediaPermissionHelper.queryTodayPhotoUris(context, today)
    } else {
        emptyList()
    }
    viewModel.onMediaPermissionResult(level, uris)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GenerateScreenContent(
    uiState: GenerateUiState,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenObservers: () -> Unit = {},
    onOpenObserverPicker: () -> Unit = {},
    onDismissObserverPicker: () -> Unit = {},
    onSelectObserver: (String?) -> Unit = {},
    onSelectPlace: (PlaceScope?) -> Unit = {},
    onPickPhotos: () -> Unit,
    onReadTodayPhotos: () -> Unit,
    onSelectDate: (String) -> Unit,
    onRemovePhoto: (String, String) -> Unit,
    onHintChange: (String) -> Unit,
    onGenerate: () -> Unit,
    onFallbackTitleChange: (String) -> Unit,
    onFallbackBodyChange: (String) -> Unit,
    onSaveFallback: () -> Unit
) {
    if (uiState.showObserverPicker) {
        ObserverPickerDialog(
            observers = uiState.availableObservers,
            selectedObserverId = uiState.selectedObserverId,
            onSelectObserver = onSelectObserver,
            onManageObservers = onOpenObservers,
            onDismiss = onDismissObserverPicker
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "写日记",
                        style = MaterialTheme.typography.titleMedium
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "返回"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground
                )
            )
        }
    ) { innerPadding ->
        GenerateBody(
            uiState = uiState,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = ScreenHorizontalPadding),
            onOpenSettings = onOpenSettings,
            onOpenObserverPicker = onOpenObserverPicker,
            onSelectObserver = onSelectObserver,
            onSelectPlace = onSelectPlace,
            onPickPhotos = onPickPhotos,
            onReadTodayPhotos = onReadTodayPhotos,
            onSelectDate = onSelectDate,
            onRemovePhoto = onRemovePhoto,
            onHintChange = onHintChange,
            onGenerate = onGenerate,
            onFallbackTitleChange = onFallbackTitleChange,
            onFallbackBodyChange = onFallbackBodyChange,
            onSaveFallback = onSaveFallback
        )
    }
}

@Composable
private fun GenerateBody(
    uiState: GenerateUiState,
    modifier: Modifier = Modifier,
    onOpenSettings: () -> Unit,
    onOpenObserverPicker: () -> Unit,
    onSelectObserver: (String?) -> Unit,
    onSelectPlace: (PlaceScope?) -> Unit,
    onPickPhotos: () -> Unit,
    onReadTodayPhotos: () -> Unit,
    onSelectDate: (String) -> Unit,
    onRemovePhoto: (String, String) -> Unit,
    onHintChange: (String) -> Unit,
    onGenerate: () -> Unit,
    onFallbackTitleChange: (String) -> Unit,
    onFallbackBodyChange: (String) -> Unit,
    onSaveFallback: () -> Unit
) {
    val selectedPhotos = uiState.currentDatePhotos
    val canGenerate = !uiState.isGenerating &&
        !uiState.isScanningPhotos &&
        (selectedPhotos.isNotEmpty() || uiState.userHint.isNotBlank() || !uiState.isApiConfigured)

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(SectionSpacing)
    ) {
        ObserverSelectorChipBar(
            selectedObserver = uiState.selectedObserver,
            enabled = !uiState.isGenerating,
            onClick = onOpenObserverPicker
        )
        val activeObserver = uiState.selectedObserver
        if (activeObserver != null && PlaceScope.ALL !in activeObserver.knowScope.places) {
            CoarsePlaceSelectorRow(
                selectedPlace = uiState.selectedPlace,
                enabled = !uiState.isGenerating,
                onSelectPlace = onSelectPlace
            )
        }
        if (!uiState.isApiConfigured) {
            ApiNotConfiguredBanner(onOpenSettings = onOpenSettings)
        }
        PhotoPickerActionRow(
            enabled = !uiState.isGenerating && !uiState.isScanningPhotos,
            onPickPhotos = onPickPhotos,
            onReadTodayPhotos = onReadTodayPhotos
        )
        uiState.mediaNoticeMessage?.let { notice ->
            MediaNoticeBanner(message = notice, onPickPhotos = onPickPhotos)
        }
        if (uiState.deduplicatedCount > 0) {
            DeduplicationNoticeBanner(deduplicatedCount = uiState.deduplicatedCount)
        }
        if (uiState.groupedPhotos.isNotEmpty()) {
            DateChipSelector(
                groupedPhotos = uiState.groupedPhotos,
                selectedDate = uiState.selectedDate,
                onSelectDate = onSelectDate
            )
        }
        PhotoAssetsSection(
            photos = selectedPhotos,
            enabled = !uiState.isGenerating,
            onRemovePhoto = { photoId -> onRemovePhoto(uiState.selectedDate, photoId) }
        )
        OutlinedTextField(
            value = uiState.userHint,
            onValueChange = onHintChange,
            enabled = !uiState.isGenerating,
            label = { Text(text = "今天想补充的一句话（可选）") },
            maxLines = HINT_MAX_LINES,
            modifier = Modifier.fillMaxWidth()
        )
        GeneratePhaseSection(
            phase = uiState.phase,
            onRetry = onGenerate,
            onOpenSettings = onOpenSettings,
            onSwitchObserver = onOpenObserverPicker,
            onUseFirstPerson = { onSelectObserver(null) },
            onFallbackTitleChange = onFallbackTitleChange,
            onFallbackBodyChange = onFallbackBodyChange,
            onSaveFallback = onSaveFallback
        )
        GeneratePrimaryButton(
            isGenerating = uiState.isGenerating,
            enabled = canGenerate,
            onGenerate = onGenerate
        )
        Spacer(modifier = Modifier.height(BottomSpacer))
    }
}

@Composable
private fun PhotoAssetsSection(photos: List<ScannedPhoto>, enabled: Boolean, onRemovePhoto: (String) -> Unit) {
    PhotoAssetsGrid(
        photos = photos,
        enabled = enabled,
        onRemovePhoto = onRemovePhoto
    )
    if (photos.size > ImageEncoder.DEFAULT_MAX_COUNT) {
        Text(
            text = "当前日期共 ${photos.size} 张，单次生成最多上传 ${ImageEncoder.DEFAULT_MAX_COUNT} 张代表照片",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun PhotoPickerActionRow(enabled: Boolean, onPickPhotos: () -> Unit, onReadTodayPhotos: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ButtonSpacing)
    ) {
        Button(
            onClick = onPickPhotos,
            enabled = enabled,
            modifier = Modifier.weight(FULL_WEIGHT)
        ) {
            Icon(imageVector = Icons.Outlined.AddPhotoAlternate, contentDescription = null)
            Spacer(modifier = Modifier.width(SmallSpacing))
            Text(text = "从相册选图")
        }
        OutlinedButton(
            onClick = onReadTodayPhotos,
            enabled = enabled,
            modifier = Modifier.weight(FULL_WEIGHT)
        ) {
            Icon(imageVector = Icons.Outlined.Today, contentDescription = null)
            Spacer(modifier = Modifier.width(SmallSpacing))
            Text(text = "读取今天照片")
        }
    }
}

@Composable
private fun GeneratePhaseSection(
    phase: GeneratePhase,
    onRetry: () -> Unit,
    onOpenSettings: () -> Unit,
    onSwitchObserver: () -> Unit,
    onUseFirstPerson: () -> Unit,
    onFallbackTitleChange: (String) -> Unit,
    onFallbackBodyChange: (String) -> Unit,
    onSaveFallback: () -> Unit
) {
    when (phase) {
        GeneratePhase.Generating -> GenerateLoadingCard()
        is GeneratePhase.EmptyFacts -> EmptyFactsGuidanceCard(
            observerName = phase.observerName,
            message = phase.message,
            onSwitchObserver = onSwitchObserver,
            onUseFirstPerson = onUseFirstPerson
        )
        is GeneratePhase.ParseFallback -> ParseFallbackCard(
            fallback = phase,
            onTitleChange = onFallbackTitleChange,
            onBodyChange = onFallbackBodyChange,
            onSaveFallback = onSaveFallback,
            onRetry = onRetry
        )
        is GeneratePhase.Error -> GenerateErrorCard(
            errorState = phase,
            onRetry = onRetry,
            onOpenSettings = onOpenSettings
        )
        GeneratePhase.Idle,
        is GeneratePhase.Success
        -> Unit
    }
}

@Composable
private fun GeneratePrimaryButton(isGenerating: Boolean, enabled: Boolean, onGenerate: () -> Unit) {
    Button(
        onClick = onGenerate,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(imageVector = Icons.Outlined.AutoAwesome, contentDescription = null)
        Spacer(modifier = Modifier.width(SmallSpacing))
        Text(text = if (isGenerating) "生成中…" else "一键生成日记")
    }
}
