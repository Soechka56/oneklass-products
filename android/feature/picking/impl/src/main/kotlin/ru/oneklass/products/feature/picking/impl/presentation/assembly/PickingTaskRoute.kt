package ru.oneklass.products.feature.picking.impl.presentation.assembly

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf
import ru.oneklass.products.core.designsystem.R as DsR
import ru.oneklass.products.core.designsystem.components.GroupTitle
import ru.oneklass.products.core.designsystem.components.Hint
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.feature.picking.impl.R

@Composable
fun PickingTaskRoute(
    storeId: StoreId,
    orderId: String,
    onBack: () -> Unit,
    onActionBlocked: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val viewModel: PickingTaskViewModel = koinViewModel(
        key = "picking_task:${storeId.value}:$orderId",
        parameters = { parametersOf(storeId, orderId) }
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnBack by rememberUpdatedState(onBack)
    val currentOnActionBlocked by rememberUpdatedState(onActionBlocked)
    var hasResumedOnce by remember(viewModel) { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (hasResumedOnce) {
                    viewModel.onIntent(PickingTaskIntent.Refresh)
                } else {
                    hasResumedOnce = true
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(lifecycleOwner, viewModel.effects) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            viewModel.effects.collect { effect ->
                when (effect) {
                    PickingTaskEffect.NavigateBack -> currentOnBack()
                    is PickingTaskEffect.ActionBlocked -> currentOnActionBlocked(effect.message)
                }
            }
        }
    }

    when (val content = state.content) {
        is PickingTaskContentState.Ready -> PickingTaskScreen(
            state = content.task,
            onIntent = viewModel::onIntent,
            modifier = modifier
        )
        PickingTaskContentState.Loading,
        is PickingTaskContentState.AccessRevoked,
        is PickingTaskContentState.ServiceUnavailable
        -> PickingTaskFallbackScaffold(
            state = state,
            onBack = { viewModel.onIntent(PickingTaskIntent.Back) },
            onRetry = { viewModel.onIntent(PickingTaskIntent.Refresh) },
            modifier = modifier
        )
    }
}

@Composable
private fun PickingTaskFallbackScaffold(
    state: PickingTaskHostUiState,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    val screenPadding = dimensionResource(DsR.dimen.ds_screen_padding)
    val lineWidth = dimensionResource(DsR.dimen.ds_line)
    val touchMin = dimensionResource(DsR.dimen.ds_touch)
    val spaceXs = dimensionResource(DsR.dimen.ds_xs)

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
        contentColor = palette.ink
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Surface(color = palette.surface, contentColor = palette.ink) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spaceXs, vertical = spaceXs),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spaceXs)
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.sizeIn(minWidth = touchMin, minHeight = touchMin)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.assembly_task_back),
                            tint = palette.ink
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        GroupTitle(text = stringResource(R.string.assembly_queue_title))
                        state.storeLabel?.takeIf { it.isNotBlank() }?.let { store ->
                            Hint(text = store)
                        }
                    }
                }
            }
            HorizontalDivider(thickness = lineWidth, color = palette.line)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(screenPadding)
            ) {
                when (val content = state.content) {
                    PickingTaskContentState.Loading -> StateMessageCard(
                        icon = Icons.Outlined.HourglassTop,
                        title = stringResource(R.string.assembly_task_loading_title),
                        body = stringResource(R.string.assembly_task_loading_body)
                    )
                    is PickingTaskContentState.AccessRevoked -> StateMessageCard(
                        icon = Icons.Outlined.Lock,
                        title = stringResource(R.string.assembly_task_access_revoked_title),
                        body = stringResource(R.string.assembly_task_access_revoked_body),
                        iconTint = palette.danger,
                        iconBackground = palette.dangerBg
                    )
                    is PickingTaskContentState.ServiceUnavailable -> StateMessageCard(
                        icon = Icons.Outlined.CloudOff,
                        title = stringResource(R.string.assembly_task_service_unavailable_title),
                        body = stringResource(R.string.assembly_task_service_unavailable_body),
                        iconTint = palette.danger,
                        iconBackground = palette.dangerBg,
                        actionLabel = if (content.canRetry) stringResource(R.string.assembly_queue_retry) else null,
                        onAction = if (content.canRetry) onRetry else null
                    )
                    is PickingTaskContentState.Ready -> Unit
                }
            }
        }
    }
}
