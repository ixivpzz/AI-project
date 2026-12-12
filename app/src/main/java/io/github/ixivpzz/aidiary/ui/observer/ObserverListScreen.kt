package io.github.ixivpzz.aidiary.ui.observer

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ixivpzz.aidiary.domain.model.Observer
import io.github.ixivpzz.aidiary.ui.components.ConfirmActionDialog
import io.github.ixivpzz.aidiary.ui.components.StatusBadge

private val ScreenHorizontalPadding = 20.dp
private val ListTopPadding = 12.dp
private val ListBottomFabPadding = 96.dp
private val SectionSpacing = 12.dp
private val CardCornerRadius = 16.dp
private val CardPadding = 16.dp
private val CardBorderWidth = 1.dp
private val SmallSpacing = 8.dp
private val TightSpacing = 4.dp
private val ActionIconSize = 16.dp
private const val IDENTITY_MAX_LINES = 2
private const val FULL_WEIGHT = 1f

@Composable
fun ObserverListScreen(
    viewModel: ObserverListViewModel,
    onBack: () -> Unit,
    onCreateObserver: () -> Unit,
    onEditObserver: (String) -> Unit,
    onDuplicateObserver: (String) -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    ObserverListScreenContent(
        uiState = uiState,
        onBack = onBack,
        onCreateObserver = onCreateObserver,
        onEditObserver = onEditObserver,
        onDuplicateObserver = onDuplicateObserver,
        onViewPersona = viewModel::viewPersona,
        onDismissPersona = viewModel::dismissPersona,
        onRequestDelete = viewModel::requestDelete,
        onDismissDelete = viewModel::dismissDelete,
        onConfirmDelete = viewModel::confirmDelete
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ObserverListScreenContent(
    uiState: ObserverListUiState,
    onBack: () -> Unit,
    onCreateObserver: () -> Unit,
    onEditObserver: (String) -> Unit,
    onDuplicateObserver: (String) -> Unit,
    onViewPersona: (Observer) -> Unit,
    onDismissPersona: () -> Unit,
    onRequestDelete: (Observer) -> Unit,
    onDismissDelete: () -> Unit,
    onConfirmDelete: () -> Unit
) {
    uiState.viewingPersona?.let { observer ->
        ObserverPersonaDialog(observer = observer, onDismiss = onDismissPersona)
    }

    uiState.pendingDeleteObserver?.let { target ->
        ConfirmActionDialog(
            title = "删除观测者「${target.name}」？",
            message = "删除后，使用该观测者写过的历史日记会完整保留，不会重新生成。",
            confirmLabel = "确认删除",
            onConfirm = onConfirmDelete,
            onDismiss = onDismissDelete
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = { ObserverListTopBar(onBack = onBack) },
        floatingActionButton = {
            if (!uiState.isLoading) {
                ExtendedFloatingActionButton(
                    onClick = onCreateObserver,
                    icon = { Icon(imageVector = Icons.Outlined.Add, contentDescription = null) },
                    text = { Text(text = "新建观测者") },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            }
        }
    ) { innerPadding ->
        ObserverListBody(
            uiState = uiState,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            onViewPersona = onViewPersona,
            onEditObserver = onEditObserver,
            onDuplicateObserver = onDuplicateObserver,
            onRequestDelete = onRequestDelete
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ObserverListTopBar(onBack: () -> Unit) {
    TopAppBar(
        title = {
            Text(
                text = "观测者",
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

@Composable
private fun ObserverListBody(
    uiState: ObserverListUiState,
    modifier: Modifier = Modifier,
    onViewPersona: (Observer) -> Unit,
    onEditObserver: (String) -> Unit,
    onDuplicateObserver: (String) -> Unit,
    onRequestDelete: (Observer) -> Unit
) {
    if (uiState.isLoading) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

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
        uiState.feedbackMessage?.let { message ->
            item(key = "feedback_banner") {
                ObserverFeedbackBanner(message = message, isError = uiState.isFeedbackError)
            }
        }
        item(key = "preset_header") {
            ObserverSectionHeader(
                title = "预设观测者",
                subtitle = "预设不可删除，可复制为自定义后调整"
            )
        }
        items(items = uiState.presetObservers, key = { it.id }) { observer ->
            ObserverItemCard(
                observer = observer,
                onViewPersona = { onViewPersona(observer) },
                onDuplicate = { onDuplicateObserver(observer.id) },
                onEdit = { onEditObserver(observer.id) },
                onRequestDelete = { onRequestDelete(observer) }
            )
        }
        item(key = "custom_header") {
            ObserverSectionHeader(
                title = "自定义观测者",
                subtitle = "点击卡片可查看完整人设",
                modifier = Modifier.padding(top = SmallSpacing)
            )
        }
        if (uiState.customObservers.isEmpty()) {
            item(key = "custom_empty") { EmptyCustomObserversHint() }
        } else {
            items(items = uiState.customObservers, key = { it.id }) { observer ->
                ObserverItemCard(
                    observer = observer,
                    onViewPersona = { onViewPersona(observer) },
                    onDuplicate = { onDuplicateObserver(observer.id) },
                    onEdit = { onEditObserver(observer.id) },
                    onRequestDelete = { onRequestDelete(observer) }
                )
            }
        }
    }
}

@Composable
private fun ObserverSectionHeader(title: String, subtitle: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(TightSpacing)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ObserverFeedbackBanner(message: String, isError: Boolean) {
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
    Surface(
        shape = RoundedCornerShape(CardCornerRadius),
        color = containerColor,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = contentColor,
            modifier = Modifier.padding(CardPadding)
        )
    }
}

@Composable
private fun EmptyCustomObserversHint() {
    Surface(
        shape = RoundedCornerShape(CardCornerRadius),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = "还没有自定义观测者，可点击右下角「新建观测者」或从预设复制一个。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(CardPadding)
        )
    }
}

@Composable
private fun ObserverItemCard(
    observer: Observer,
    onViewPersona: () -> Unit,
    onDuplicate: () -> Unit,
    onEdit: () -> Unit,
    onRequestDelete: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onViewPersona),
        shape = RoundedCornerShape(CardCornerRadius),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(CardBorderWidth, MaterialTheme.colorScheme.outline)
    ) {
        Column(
            modifier = Modifier.padding(CardPadding),
            verticalArrangement = Arrangement.spacedBy(SmallSpacing)
        ) {
            ObserverCardHeader(observer = observer)
            Text(
                text = observer.identity,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = IDENTITY_MAX_LINES,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = formatKnowScopeSummaryZh(observer.knowScope),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            ObserverCardActions(
                isPreset = observer.isPreset,
                onViewPersona = onViewPersona,
                onDuplicate = onDuplicate,
                onEdit = onEdit,
                onRequestDelete = onRequestDelete
            )
        }
    }
}

@Composable
private fun ObserverCardHeader(observer: Observer) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(SmallSpacing)
    ) {
        Text(
            text = observer.name,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(FULL_WEIGHT)
        )
        if (observer.isPreset) {
            StatusBadge(text = "预设")
        }
        ObserverRelationshipChip(relationship = observer.relationship)
    }
}

@Composable
private fun ObserverCardActions(
    isPreset: Boolean,
    onViewPersona: () -> Unit,
    onDuplicate: () -> Unit,
    onEdit: () -> Unit,
    onRequestDelete: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isPreset) {
            TextButton(onClick = onViewPersona) {
                Icon(
                    imageVector = Icons.Outlined.Visibility,
                    contentDescription = null,
                    modifier = Modifier.size(ActionIconSize)
                )
                Spacer(modifier = Modifier.width(TightSpacing))
                Text(text = "查看人设")
            }
            TextButton(onClick = onDuplicate) {
                Icon(
                    imageVector = Icons.Outlined.ContentCopy,
                    contentDescription = null,
                    modifier = Modifier.size(ActionIconSize)
                )
                Spacer(modifier = Modifier.width(TightSpacing))
                Text(text = "复制为自定义")
            }
        } else {
            TextButton(onClick = onEdit) {
                Icon(
                    imageVector = Icons.Outlined.Edit,
                    contentDescription = null,
                    modifier = Modifier.size(ActionIconSize)
                )
                Spacer(modifier = Modifier.width(TightSpacing))
                Text(text = "编辑")
            }
            TextButton(onClick = onRequestDelete) {
                Icon(
                    imageVector = Icons.Outlined.Delete,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(ActionIconSize)
                )
                Spacer(modifier = Modifier.width(TightSpacing))
                Text(
                    text = "删除",
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}
