package io.github.ixivpzz.aidiary.ui.observer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Button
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import io.github.ixivpzz.aidiary.domain.model.FactSource
import io.github.ixivpzz.aidiary.domain.model.MemoryScope
import io.github.ixivpzz.aidiary.domain.model.ObserverRelationship
import io.github.ixivpzz.aidiary.domain.model.PlaceScope
import io.github.ixivpzz.aidiary.domain.model.TimeWindow

private val ScreenHorizontalPadding = 20.dp
private val SectionSpacing = 14.dp
private val SmallSpacing = 8.dp
private val TightSpacing = 2.dp
private val BannerRadius = 14.dp
private val BannerPadding = 12.dp
private val BottomSpacer = 28.dp
private const val CHIP_COLUMNS_THREE = 3
private const val CHIP_COLUMNS_FOUR = 4
private const val SAMPLE_MIN_LINES = 3
private const val FULL_WEIGHT = 1f

data class ObserverEditorActions(
    val onNameChange: (String) -> Unit,
    val onIdentityChange: (String) -> Unit,
    val onSelectRelationship: (ObserverRelationship) -> Unit,
    val onAddressUserAsChange: (String) -> Unit,
    val onSelfReferenceChange: (String) -> Unit,
    val onToneChange: (String) -> Unit,
    val onFocusChange: (String) -> Unit,
    val onTabooChange: (String) -> Unit,
    val onSampleTextChange: (String) -> Unit,
    val onToggleFactSource: (FactSource) -> Unit,
    val onSelectTimeWindow: (TimeWindow) -> Unit,
    val onTogglePlaceScope: (PlaceScope) -> Unit,
    val onCanReadTextChange: (Boolean) -> Unit,
    val onCanIdentifyPeopleChange: (Boolean) -> Unit,
    val onSelectMemoryScope: (MemoryScope) -> Unit,
    val onSave: () -> Unit
)

@Composable
fun ObserverEditorScreen(viewModel: ObserverEditorViewModel, onBack: () -> Unit, onSaved: () -> Unit) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is ObserverEditorEvent.Saved -> onSaved()
            }
        }
    }

    val actions = ObserverEditorActions(
        onNameChange = viewModel::updateName,
        onIdentityChange = viewModel::updateIdentity,
        onSelectRelationship = viewModel::selectRelationship,
        onAddressUserAsChange = viewModel::updateAddressUserAs,
        onSelfReferenceChange = viewModel::updateSelfReference,
        onToneChange = viewModel::updateTone,
        onFocusChange = viewModel::updateFocus,
        onTabooChange = viewModel::updateTaboo,
        onSampleTextChange = viewModel::updateSampleText,
        onToggleFactSource = viewModel::toggleFactSource,
        onSelectTimeWindow = viewModel::selectTimeWindow,
        onTogglePlaceScope = viewModel::togglePlaceScope,
        onCanReadTextChange = viewModel::updateCanReadText,
        onCanIdentifyPeopleChange = viewModel::updateCanIdentifyPeople,
        onSelectMemoryScope = viewModel::selectMemoryScope,
        onSave = viewModel::save
    )

    ObserverEditorScreenContent(
        uiState = uiState,
        onBack = onBack,
        actions = actions
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ObserverEditorScreenContent(uiState: ObserverEditorUiState, onBack: () -> Unit, actions: ObserverEditorActions) {
    val canSave = !uiState.isLoading && !uiState.isSaving && !uiState.isMissingSource
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = editorScreenTitle(uiState.mode),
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
                actions = {
                    if (canSave || uiState.isSaving) {
                        TextButton(onClick = actions.onSave, enabled = canSave) {
                            Text(text = if (uiState.isSaving) "保存中" else "保存")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground
                )
            )
        }
    ) { innerPadding ->
        ObserverEditorBody(
            uiState = uiState,
            actions = actions,
            onBack = onBack,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        )
    }
}

@Composable
private fun ObserverEditorBody(
    uiState: ObserverEditorUiState,
    actions: ObserverEditorActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    when {
        uiState.isLoading -> {
            Box(modifier = modifier, contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
        uiState.isMissingSource -> {
            ObserverEditorMissingState(
                message = uiState.errorMessage ?: "未找到对应的观测者",
                onBack = onBack,
                modifier = modifier
            )
        }
        else -> {
            Column(
                modifier = modifier
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = ScreenHorizontalPadding),
                verticalArrangement = Arrangement.spacedBy(SectionSpacing)
            ) {
                if (uiState.mode == ObserverEditorMode.DUPLICATE && !uiState.sourceObserverName.isNullOrBlank()) {
                    DuplicateSourceBanner(sourceName = uiState.sourceObserverName)
                }
                PersonaIdentitySection(uiState = uiState, actions = actions)
                PersonaStyleSection(uiState = uiState, actions = actions)
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                KnowScopeSection(uiState = uiState, actions = actions)
                uiState.errorMessage?.let { message ->
                    Surface(
                        shape = RoundedCornerShape(BannerRadius),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(BannerPadding)
                        )
                    }
                }
                Button(
                    onClick = actions.onSave,
                    enabled = !uiState.isSaving,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(text = if (uiState.isSaving) "保存中…" else "保存观测者")
                }
                Spacer(modifier = Modifier.height(BottomSpacer))
            }
        }
    }
}

@Composable
private fun ObserverEditorMissingState(message: String, onBack: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(ScreenHorizontalPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(modifier = Modifier.height(SectionSpacing))
        OutlinedButton(onClick = onBack) {
            Text(text = "返回列表")
        }
    }
}

@Composable
private fun DuplicateSourceBanner(sourceName: String) {
    Surface(
        shape = RoundedCornerShape(BannerRadius),
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = "正在基于「$sourceName」创建自定义副本，保存后不会修改原预设。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.padding(BannerPadding)
        )
    }
}

@Composable
private fun PersonaIdentitySection(uiState: ObserverEditorUiState, actions: ObserverEditorActions) {
    val nameError = uiState.nameError
    val identityError = uiState.identityError
    Text(
        text = "人设卡",
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary
    )
    OutlinedTextField(
        value = uiState.name,
        onValueChange = actions.onNameChange,
        label = { Text(text = "名字 *") },
        placeholder = { Text(text = "例如：守夜人、阳台上的猫") },
        isError = nameError != null,
        supportingText = if (nameError != null) {
            { Text(text = nameError) }
        } else {
            null
        },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
    OutlinedTextField(
        value = uiState.identity,
        onValueChange = actions.onIdentityChange,
        label = { Text(text = "一句话身份 *") },
        placeholder = { Text(text = "例如：住在一楼的老门卫，见过你很多次") },
        isError = identityError != null,
        supportingText = if (identityError != null) {
            { Text(text = identityError) }
        } else {
            null
        },
        modifier = Modifier.fillMaxWidth()
    )
    ScopeGroupLabel(text = "与你的关系")
    ChipSelectorGrid(
        items = ObserverRelationship.entries,
        columns = CHIP_COLUMNS_FOUR,
        isSelected = { it == uiState.relationship },
        labelOf = { it.displayNameZh },
        onSelect = actions.onSelectRelationship
    )
    OutlinedTextField(
        value = uiState.addressUserAs,
        onValueChange = actions.onAddressUserAsChange,
        label = { Text(text = "怎么称呼你") },
        supportingText = { Text(text = "默认为「你」，留空将自动使用「你」") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
    OutlinedTextField(
        value = uiState.selfReference,
        onValueChange = actions.onSelfReferenceChange,
        label = { Text(text = "怎么称呼自己（可选）") },
        placeholder = { Text(text = "例如：我、本喵") },
        supportingText = { Text(text = "留空则在日记中省略主语") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun PersonaStyleSection(uiState: ObserverEditorUiState, actions: ObserverEditorActions) {
    val toneError = uiState.toneError
    OutlinedTextField(
        value = uiState.tone,
        onValueChange = actions.onToneChange,
        label = { Text(text = "语气三词 *") },
        placeholder = { Text(text = "例如：平静、短句、偶尔温柔") },
        isError = toneError != null,
        supportingText = if (toneError != null) {
            { Text(text = toneError) }
        } else {
            null
        },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
    OutlinedTextField(
        value = uiState.focus,
        onValueChange = actions.onFocusChange,
        label = { Text(text = "关注什么（可选）") },
        placeholder = { Text(text = "例如：天气、回家的时间、手上的东西") },
        modifier = Modifier.fillMaxWidth()
    )
    OutlinedTextField(
        value = uiState.taboo,
        onValueChange = actions.onTabooChange,
        label = { Text(text = "绝不做什么（可选）") },
        placeholder = { Text(text = "例如：不评价、不追问、不用感叹号") },
        modifier = Modifier.fillMaxWidth()
    )
    OutlinedTextField(
        value = uiState.sampleText,
        onValueChange = actions.onSampleTextChange,
        label = { Text(text = "示例文字（可选）") },
        placeholder = { Text(text = "写一段 TA 会说的话") },
        supportingText = { Text(text = "最重要，写一段 TA 会说的话，比形容词更有效") },
        minLines = SAMPLE_MIN_LINES,
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun KnowScopeSection(uiState: ObserverEditorUiState, actions: ObserverEditorActions) {
    val scope = uiState.knowScope
    Text(
        text = "TA 能看到什么",
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary
    )
    Text(
        text = formatKnowScopeSummaryZh(scope),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    ScopeGroupLabel(text = "数据源（可多选，至少保留 1 项）")
    ChipSelectorGrid(
        items = FactSource.entries,
        columns = CHIP_COLUMNS_THREE,
        isSelected = { it in scope.sources },
        labelOf = { it.displayNameZh },
        onSelect = actions.onToggleFactSource
    )
    ScopeGroupLabel(text = "观察时段")
    ChipSelectorGrid(
        items = TimeWindow.entries,
        columns = CHIP_COLUMNS_THREE,
        isSelected = { it == scope.timeWindow },
        labelOf = { it.displayNameZh },
        onSelect = actions.onSelectTimeWindow
    )
    ScopeGroupLabel(text = "观察地点（「全部」与其他具体地点互斥，至少保留 1 项）")
    ChipSelectorGrid(
        items = PlaceScope.entries,
        columns = CHIP_COLUMNS_FOUR,
        isSelected = { it in scope.places },
        labelOf = { it.displayNameZh },
        onSelect = actions.onTogglePlaceScope
    )
    ScopeSwitchRow(
        title = "能读截图/照片里的文字",
        subtitle = "关闭时不会把 OCR 文字发给模型",
        checked = scope.canReadText,
        onCheckedChange = actions.onCanReadTextChange
    )
    ScopeSwitchRow(
        title = "能认出具体的人名",
        subtitle = "关闭时人物只按「某个人」描述",
        checked = scope.canIdentifyPeople,
        onCheckedChange = actions.onCanIdentifyPeopleChange
    )
    ScopeGroupLabel(text = "记忆范围")
    ChipSelectorGrid(
        items = MemoryScope.entries,
        columns = CHIP_COLUMNS_THREE,
        isSelected = { it == scope.memory },
        labelOf = { it.displayNameZh },
        onSelect = actions.onSelectMemoryScope
    )
}

@Composable
private fun ScopeGroupLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun ScopeSwitchRow(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(SmallSpacing)
    ) {
        Column(
            modifier = Modifier.weight(FULL_WEIGHT),
            verticalArrangement = Arrangement.spacedBy(TightSpacing)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun <T> ChipSelectorGrid(
    items: List<T>,
    columns: Int,
    isSelected: (T) -> Boolean,
    labelOf: (T) -> String,
    onSelect: (T) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(SmallSpacing)) {
        items.chunked(columns).forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(SmallSpacing)
            ) {
                rowItems.forEach { item ->
                    FilterChip(
                        selected = isSelected(item),
                        onClick = { onSelect(item) },
                        label = { Text(text = labelOf(item)) },
                        modifier = Modifier.weight(FULL_WEIGHT)
                    )
                }
                repeat(columns - rowItems.size) {
                    Spacer(modifier = Modifier.weight(FULL_WEIGHT))
                }
            }
        }
    }
}

private fun editorScreenTitle(mode: ObserverEditorMode): String = when (mode) {
    ObserverEditorMode.CREATE -> "新建观测者"
    ObserverEditorMode.EDIT -> "编辑观测者"
    ObserverEditorMode.DUPLICATE -> "复制为自定义观测者"
}
