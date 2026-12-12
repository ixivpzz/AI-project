package io.github.ixivpzz.aidiary.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ixivpzz.aidiary.domain.model.ApiProvider
import io.github.ixivpzz.aidiary.domain.model.Observer
import io.github.ixivpzz.aidiary.ui.components.ConfirmActionDialog
import io.github.ixivpzz.aidiary.ui.observer.ObserverRelationshipChip

private val ScreenHorizontalPadding = 20.dp
private val SectionSpacing = 14.dp
private val SmallSpacing = 8.dp
private val CardRadius = 14.dp
private val CardPadding = 14.dp
private val ProgressSize = 18.dp
private val ProgressStrokeWidth = 2.dp
private val BottomSpacer = 28.dp
private const val FULL_WEIGHT = 1f

@Composable
fun SettingsScreen(viewModel: SettingsViewModel, onBack: () -> Unit, onOpenObservers: () -> Unit = {}) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    SettingsScreenContent(
        uiState = uiState,
        onBack = onBack,
        onOpenObservers = onOpenObservers,
        onProviderSelected = viewModel::selectProvider,
        onBaseUrlChange = viewModel::updateBaseUrl,
        onModelChange = viewModel::updateModel,
        onApiKeyChange = viewModel::updateApiKeyInput,
        onToggleKeyVisibility = viewModel::toggleApiKeyVisibility,
        onSaveConfig = viewModel::saveConfig,
        onTestConnection = viewModel::testConnection,
        onToggleObserverTeasingDisabled = viewModel::setObserverTeasingDisabled,
        onRequestDeleteAll = viewModel::requestDeleteAllData,
        onDismissDeleteAll = viewModel::dismissDeleteAllData,
        onConfirmDeleteAll = viewModel::confirmDeleteAllData
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreenContent(
    uiState: SettingsUiState,
    onBack: () -> Unit,
    onOpenObservers: () -> Unit = {},
    onProviderSelected: (ApiProvider) -> Unit,
    onBaseUrlChange: (String) -> Unit,
    onModelChange: (String) -> Unit,
    onApiKeyChange: (String) -> Unit,
    onToggleKeyVisibility: () -> Unit,
    onSaveConfig: () -> Unit,
    onTestConnection: () -> Unit,
    onToggleObserverTeasingDisabled: (String, Boolean) -> Unit = { _, _ -> },
    onRequestDeleteAll: () -> Unit,
    onDismissDeleteAll: () -> Unit,
    onConfirmDeleteAll: () -> Unit
) {
    if (uiState.showDeleteAllDialog) {
        ConfirmActionDialog(
            title = "删除全部本地数据？",
            message = "将永久清除全部日记、关联照片索引、模型配置、加密密钥与缓存文件，不会删除手机相册原图，且无法恢复。",
            confirmLabel = "确认删除",
            onConfirm = onConfirmDeleteAll,
            onDismiss = onDismissDeleteAll
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "模型与隐私设置",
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
        SettingsBody(
            uiState = uiState,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = ScreenHorizontalPadding),
            onProviderSelected = onProviderSelected,
            onBaseUrlChange = onBaseUrlChange,
            onModelChange = onModelChange,
            onApiKeyChange = onApiKeyChange,
            onToggleKeyVisibility = onToggleKeyVisibility,
            onSaveConfig = onSaveConfig,
            onTestConnection = onTestConnection,
            onOpenObservers = onOpenObservers,
            onToggleObserverTeasingDisabled = onToggleObserverTeasingDisabled,
            onRequestDeleteAll = onRequestDeleteAll
        )
    }
}

@Composable
private fun SettingsBody(
    uiState: SettingsUiState,
    modifier: Modifier = Modifier,
    onProviderSelected: (ApiProvider) -> Unit,
    onBaseUrlChange: (String) -> Unit,
    onModelChange: (String) -> Unit,
    onApiKeyChange: (String) -> Unit,
    onToggleKeyVisibility: () -> Unit,
    onSaveConfig: () -> Unit,
    onTestConnection: () -> Unit,
    onOpenObservers: () -> Unit,
    onToggleObserverTeasingDisabled: (String, Boolean) -> Unit,
    onRequestDeleteAll: () -> Unit
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(SectionSpacing)
    ) {
        Text(
            text = "选择服务商（OpenAI 兼容协议）",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary
        )
        ProviderChipRow(
            selectedProvider = uiState.selectedProvider,
            onProviderSelected = onProviderSelected
        )
        ApiConfigFields(
            uiState = uiState,
            onBaseUrlChange = onBaseUrlChange,
            onModelChange = onModelChange,
            onApiKeyChange = onApiKeyChange,
            onToggleKeyVisibility = onToggleKeyVisibility
        )
        uiState.feedbackMessage?.let { message ->
            SettingsFeedbackBanner(
                message = message,
                isError = uiState.isFeedbackError
            )
        }
        SettingsActionButtons(
            isSaving = uiState.isSaving,
            isTesting = uiState.isTestingConnection,
            isDeletingAll = uiState.isDeletingAll,
            onSaveConfig = onSaveConfig,
            onTestConnection = onTestConnection
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        ObserverManagementEntryCard(onOpenObservers = onOpenObservers)
        if (uiState.observers.isNotEmpty()) {
            ObserverToneSafetyCard(
                observers = uiState.observers,
                onToggleTeasingDisabled = onToggleObserverTeasingDisabled
            )
        }
        LocalPrivacyNoticeCard()
        DangerZoneSection(
            isDeleting = uiState.isDeletingAll,
            onRequestDeleteAll = onRequestDeleteAll
        )
        Spacer(modifier = Modifier.height(BottomSpacer))
    }
}

@Composable
private fun ProviderChipRow(selectedProvider: ApiProvider, onProviderSelected: (ApiProvider) -> Unit) {
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(SmallSpacing),
        modifier = Modifier.fillMaxWidth()
    ) {
        items(ApiProvider.entries, key = { it.wireValue }) { provider ->
            FilterChip(
                selected = provider == selectedProvider,
                onClick = { onProviderSelected(provider) },
                label = { Text(text = provider.displayName) }
            )
        }
    }
}

@Composable
private fun ApiConfigFields(
    uiState: SettingsUiState,
    onBaseUrlChange: (String) -> Unit,
    onModelChange: (String) -> Unit,
    onApiKeyChange: (String) -> Unit,
    onToggleKeyVisibility: () -> Unit
) {
    val keyHint = if (uiState.hasStoredKey) {
        "已加密保存于系统密钥库，留空则保留现有密钥"
    } else {
        "密钥仅通过系统密钥库加密存储在本机"
    }

    OutlinedTextField(
        value = uiState.baseUrl,
        onValueChange = onBaseUrlChange,
        label = { Text(text = "API 地址 (base_url)") },
        supportingText = { Text(text = "支持带或不带 /v1，应用仅请求你填写的该地址") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
    OutlinedTextField(
        value = uiState.model,
        onValueChange = onModelChange,
        label = { Text(text = "模型名称 (model)") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
    OutlinedTextField(
        value = uiState.apiKeyInput,
        onValueChange = onApiKeyChange,
        label = { Text(text = "API Key") },
        supportingText = { Text(text = keyHint) },
        singleLine = true,
        visualTransformation = if (uiState.isApiKeyVisible) {
            VisualTransformation.None
        } else {
            PasswordVisualTransformation()
        },
        trailingIcon = {
            IconButton(onClick = onToggleKeyVisibility) {
                Icon(
                    imageVector = if (uiState.isApiKeyVisible) {
                        Icons.Outlined.VisibilityOff
                    } else {
                        Icons.Outlined.Visibility
                    },
                    contentDescription = if (uiState.isApiKeyVisible) "隐藏密钥" else "显示密钥"
                )
            }
        },
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun SettingsFeedbackBanner(message: String, isError: Boolean) {
    val containerColor = if (isError) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.primaryContainer
    }
    val contentColor = if (isError) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onPrimaryContainer
    }
    val icon = if (isError) Icons.Outlined.ErrorOutline else Icons.Outlined.CheckCircle

    Surface(
        shape = RoundedCornerShape(CardRadius),
        color = containerColor,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(CardPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(SmallSpacing)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = contentColor,
                modifier = Modifier.weight(FULL_WEIGHT)
            )
        }
    }
}

@Composable
private fun SettingsActionButtons(
    isSaving: Boolean,
    isTesting: Boolean,
    isDeletingAll: Boolean,
    onSaveConfig: () -> Unit,
    onTestConnection: () -> Unit
) {
    val busy = isSaving || isTesting || isDeletingAll
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(SmallSpacing)
    ) {
        OutlinedButton(
            onClick = onTestConnection,
            enabled = !busy,
            modifier = Modifier.weight(FULL_WEIGHT)
        ) {
            if (isTesting) {
                CircularProgressIndicator(
                    modifier = Modifier.size(ProgressSize),
                    strokeWidth = ProgressStrokeWidth
                )
                Spacer(modifier = Modifier.width(SmallSpacing))
            }
            Text(text = if (isTesting) "测试中…" else "测试连接")
        }
        Button(
            onClick = onSaveConfig,
            enabled = !busy,
            modifier = Modifier.weight(FULL_WEIGHT)
        ) {
            Text(text = if (isSaving) "保存中…" else "保存配置")
        }
    }
}

@Composable
private fun ObserverManagementEntryCard(onOpenObservers: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(CardRadius),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(CardPadding),
            verticalArrangement = Arrangement.spacedBy(SmallSpacing)
        ) {
            Text(
                text = "第二人称「观测者」管理",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "查看内置预设（守夜人、阿刺、编号 07），或创建自定义人设与可见范围。默认写作仍保持第一人称。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedButton(
                onClick = onOpenObservers,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(text = "管理观测者")
            }
        }
    }
}

@Composable
private fun ObserverToneSafetyCard(observers: List<Observer>, onToggleTeasingDisabled: (String, Boolean) -> Unit) {
    Surface(
        shape = RoundedCornerShape(CardRadius),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(CardPadding),
            verticalArrangement = Arrangement.spacedBy(SmallSpacing)
        ) {
            Text(
                text = "语气保护（永久关闭调侃）",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "开启后，对应观测者在生成日记时将自动改为克制、温和的表述，不再吐槽或调侃。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            observers.forEachIndexed { index, observer ->
                if (index > 0) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                }
                ObserverTeasingToggleRow(
                    observer = observer,
                    onCheckedChange = { disabled -> onToggleTeasingDisabled(observer.id, disabled) }
                )
            }
        }
    }
}

@Composable
private fun ObserverTeasingToggleRow(observer: Observer, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(SmallSpacing)
    ) {
        Column(
            modifier = Modifier.weight(FULL_WEIGHT),
            verticalArrangement = Arrangement.spacedBy(SmallSpacing / 2)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(SmallSpacing)
            ) {
                Text(
                    text = observer.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                ObserverRelationshipChip(relationship = observer.relationship)
            }
            Text(
                text = if (observer.teasingDisabled) {
                    "已永久关闭调侃，改用克制温和语气"
                } else {
                    "保留原设定语气"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = observer.teasingDisabled,
            onCheckedChange = onCheckedChange
        )
    }
}

@Composable
private fun LocalPrivacyNoticeCard() {
    Surface(
        shape = RoundedCornerShape(CardRadius),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(CardPadding),
            verticalArrangement = Arrangement.spacedBy(SmallSpacing)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(SmallSpacing)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "纯本地隐私承诺",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Text(
                text = "• 日记与素材索引保存在本机 SQLCipher 加密数据库，不建账号、不云同步。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "• 除你填写的模型接口地址外，不发起任何统计、崩溃上报或外链网络请求。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "• 若希望后台图片文字识别在国产机型上更稳定运行，可在系统省电设置中为本应用开启允许后台运行。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun DangerZoneSection(isDeleting: Boolean, onRequestDeleteAll: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(SmallSpacing)) {
        Text(
            text = "数据管理",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.error
        )
        OutlinedButton(
            onClick = onRequestDeleteAll,
            enabled = !isDeleting,
            colors = ButtonDefaults.outlinedButtonColors(
                contentColor = MaterialTheme.colorScheme.error
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(text = if (isDeleting) "正在清除…" else "删除全部数据")
        }
    }
}
