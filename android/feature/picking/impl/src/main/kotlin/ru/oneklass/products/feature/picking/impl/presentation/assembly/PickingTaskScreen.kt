package ru.oneklass.products.feature.picking.impl.presentation.assembly

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import ru.oneklass.products.core.designsystem.R as DsR
import ru.oneklass.products.core.designsystem.components.Action
import ru.oneklass.products.core.designsystem.components.GroupTitle
import ru.oneklass.products.core.designsystem.components.Hint
import ru.oneklass.products.core.designsystem.components.Panel
import ru.oneklass.products.core.designsystem.layout.WindowLayout
import ru.oneklass.products.core.designsystem.layout.windowLayoutFor
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.core.model.OrderStatus
import ru.oneklass.products.feature.picking.impl.R

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PickingTaskScreen(state: PickingTaskUiState, onIntent: (PickingTaskIntent) -> Unit, modifier: Modifier = Modifier) {
    val progress = computePickingProgress(state.lines)
    val sortedLines = sortPickingLines(state.lines)
    val lineWidth = dimensionResource(DsR.dimen.ds_line)
    val screenPadding = dimensionResource(DsR.dimen.ds_screen_padding)

    Surface(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
        color = MaterialTheme.colorScheme.background,
        contentColor = palette.ink
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            TaskTopBar(
                orderNumber = state.orderNumber,
                storeLabel = state.storeLabel,
                onBack = { onIntent(PickingTaskIntent.Back) }
            )
            HorizontalDivider(thickness = lineWidth, color = palette.line)
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                val wide = windowLayoutFor(maxWidth) == WindowLayout.Wide
                if (wide) {
                    TaskWideBody(
                        state = state,
                        progress = progress,
                        sortedLines = sortedLines,
                        padding = screenPadding,
                        onIntent = onIntent
                    )
                } else {
                    TaskCompactBody(
                        state = state,
                        progress = progress,
                        sortedLines = sortedLines,
                        padding = screenPadding,
                        onIntent = onIntent
                    )
                }
            }
            if (
                state.status == OrderStatus.Picking &&
                state.claimState == PickingClaimState.CLAIMED_BY_CURRENT_EMPLOYEE
            ) {
                TaskBottomDock(
                    state = state,
                    progress = progress,
                    onFinish = { onIntent(PickingTaskIntent.FinishTask(state.taskId)) }
                )
            }
        }
    }

    state.shortageSheet?.let { sheetState ->
        TaskShortageModalSheet(
            state = state,
            sheetState = sheetState,
            onIntent = onIntent
        )
    }
}

@Composable
private fun TaskWideBody(
    state: PickingTaskUiState,
    progress: PickingProgressUi,
    sortedLines: List<PickingLineUi>,
    padding: androidx.compose.ui.unit.Dp,
    onIntent: (PickingTaskIntent) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = padding),
        horizontalArrangement = Arrangement.spacedBy(padding)
    ) {
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            contentPadding = PaddingValues(vertical = padding),
            verticalArrangement = Arrangement.spacedBy(padding)
        ) {
            item(key = "task_summary", contentType = "summary") {
                TaskSummarySection(state = state, progress = progress, onIntent = onIntent)
            }
        }
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            contentPadding = PaddingValues(vertical = padding),
            verticalArrangement = Arrangement.spacedBy(padding)
        ) {
            if (sortedLines.isEmpty()) {
                item(key = "empty_lines", contentType = "empty") {
                    Panel {
                        Hint(text = stringResource(R.string.assembly_task_empty_lines))
                    }
                }
            } else {
                items(
                    items = sortedLines,
                    key = { line -> line.lineId },
                    contentType = { "picking_line" }
                ) { line ->
                    PickingLineCard(
                        line = line,
                        editingEnabled = canEditTaskLine(state, line),
                        onEditClick = { onIntent(PickingTaskIntent.OpenShortageSheet(line.lineId)) }
                    )
                }
            }
        }
    }
}

@Composable
private fun TaskCompactBody(
    state: PickingTaskUiState,
    progress: PickingProgressUi,
    sortedLines: List<PickingLineUi>,
    padding: androidx.compose.ui.unit.Dp,
    onIntent: (PickingTaskIntent) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(padding),
        verticalArrangement = Arrangement.spacedBy(padding)
    ) {
        item(key = "task_summary", contentType = "summary") {
            TaskSummarySection(state = state, progress = progress, onIntent = onIntent)
        }
        if (sortedLines.isEmpty()) {
            item(key = "empty_lines", contentType = "empty") {
                Panel {
                    Hint(text = stringResource(R.string.assembly_task_empty_lines))
                }
            }
        } else {
            items(
                items = sortedLines,
                key = { line -> line.lineId },
                contentType = { "picking_line" }
            ) { line ->
                PickingLineCard(
                    line = line,
                    editingEnabled = canEditTaskLine(state, line),
                    onEditClick = { onIntent(PickingTaskIntent.OpenShortageSheet(line.lineId)) }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TaskShortageModalSheet(
    state: PickingTaskUiState,
    sheetState: ShortageSheetUiState,
    onIntent: (PickingTaskIntent) -> Unit
) {
    val lockedByTask = state.status.requiresCustomerReview ||
        state.claimState != PickingClaimState.CLAIMED_BY_CURRENT_EMPLOYEE ||
        state.isSubmitting
    val effectiveSheet = if (lockedByTask) {
        sheetState.copy(
            isAwaitingCustomerReview = sheetState.isAwaitingCustomerReview || state.status.requiresCustomerReview,
            canEdit = false,
            canSave = false
        )
    } else {
        sheetState
    }
    val modalSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = { onIntent(PickingTaskIntent.Shortage(ShortageSheetIntent.Dismiss)) },
        sheetState = modalSheetState,
        dragHandle = null,
        containerColor = palette.surface,
        contentColor = palette.ink,
        scrimColor = palette.scrim
    ) {
        ShortageSheet(
            state = effectiveSheet,
            onIntent = { intent -> onIntent(PickingTaskIntent.Shortage(intent)) }
        )
    }
}

@Composable
private fun TaskTopBar(orderNumber: String, storeLabel: String?, onBack: () -> Unit) {
    val touchMin = dimensionResource(DsR.dimen.ds_touch)
    val spaceXs = dimensionResource(DsR.dimen.ds_xs)
    val itemGap = dimensionResource(DsR.dimen.ds_item_gap)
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
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = itemGap)
            ) {
                GroupTitle(text = stringResource(R.string.assembly_task_title, orderNumber))
                storeLabel?.takeIf { it.isNotBlank() }?.let { store ->
                    Hint(text = store)
                }
            }
        }
    }
}

@Composable
private fun TaskSummarySection(
    state: PickingTaskUiState,
    progress: PickingProgressUi,
    onIntent: (PickingTaskIntent) -> Unit
) {
    val sectionGap = dimensionResource(DsR.dimen.ds_screen_padding)
    Column(verticalArrangement = Arrangement.spacedBy(sectionGap)) {
        Panel {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(dimensionResource(DsR.dimen.ds_item_gap))
            ) {
                FulfillmentTag(
                    type = state.fulfillmentType,
                    modifier = Modifier.weight(1f)
                )
                StatusBadge(style = orderStatusStyle(state.status, state.fulfillmentType))
            }
            state.claimErrorMessage?.takeIf { it.isNotBlank() }?.let { message ->
                NoticeBanner(
                    title = stringResource(R.string.assembly_task_claim_other_title),
                    body = message,
                    containerColor = palette.dangerBg,
                    contentColor = palette.danger,
                    borderColor = palette.danger,
                    icon = Icons.Outlined.ErrorOutline
                )
            }
        }
        TaskStateBanner(
            state = state,
            onClaim = { onIntent(PickingTaskIntent.ClaimTask(state.taskId)) }
        )
        ServerFulfillmentPanel(
            state = state,
            onIntent = onIntent
        )
        if (canShowHandoverCard(state)) {
            HandoverPanel(
                state = state,
                onSubmitPickupCode = { code ->
                    onIntent(PickingTaskIntent.SubmitPickupCode(state.taskId, code))
                },
                onRequestPartnerHandover = {
                    onIntent(PickingTaskIntent.RequestPartnerHandover(state.taskId))
                }
            )
        }
        if (canShowScanner(state)) {
            ScannerPanel(
                barcodeDraft = state.barcodeDraft,
                feedback = state.scanFeedback,
                canSubmit = canSubmitScan(state),
                inputEnabled = state.canScan && !state.isSubmitting && state.scanFeedback !is ScanFeedbackUi.Submitting,
                onDraftChange = { value -> onIntent(PickingTaskIntent.BarcodeDraftChanged(value)) },
                onSubmit = { onIntent(PickingTaskIntent.SubmitBarcode(state.taskId, state.barcodeDraft)) }
            )
        }
        TaskProgressCard(progress = progress)
        ServerCapabilitiesSummaryPanel(capabilities = state.serverFulfillment.capabilities)
    }
}

@Composable
private fun TaskStateBanner(state: PickingTaskUiState, onClaim: () -> Unit) {
    when {
        state.status is OrderStatus.Unknown -> NoticeBanner(
            title = stringResource(R.string.assembly_task_unknown_title),
            body = stringResource(R.string.assembly_task_unknown_body),
            containerColor = palette.dangerBg,
            contentColor = palette.danger,
            borderColor = palette.danger,
            icon = Icons.Outlined.ErrorOutline
        )
        state.status.requiresCustomerReview -> NoticeBanner(
            title = stringResource(R.string.assembly_task_review_waiting_title),
            body = stringResource(R.string.assembly_task_review_waiting_body),
            containerColor = palette.addBg,
            contentColor = palette.addInk,
            borderColor = palette.addBorder,
            icon = Icons.Outlined.HourglassTop
        )
        state.claimState == PickingClaimState.PENDING -> NoticeBanner(
            title = stringResource(R.string.assembly_task_claim_pending_title),
            body = stringResource(R.string.assembly_task_claim_pending_body),
            containerColor = palette.surfaceTint,
            contentColor = palette.ink,
            borderColor = palette.lineStrong,
            icon = Icons.Outlined.Schedule,
            showProgress = true,
            action = {
                Action(
                    title = stringResource(R.string.assembly_task_claim_pending_button),
                    onClick = {},
                    enabled = false,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        )
        state.claimState == PickingClaimState.CLAIMED_BY_OTHER -> NoticeBanner(
            title = stringResource(R.string.assembly_task_claim_other_title),
            body = stringResource(R.string.assembly_task_claim_other_body),
            containerColor = palette.dangerBg,
            contentColor = palette.danger,
            borderColor = palette.danger,
            icon = Icons.Outlined.Lock
        )
        state.claimState == PickingClaimState.UNAVAILABLE -> NoticeBanner(
            title = stringResource(R.string.assembly_task_claim_unavailable_title),
            body = stringResource(R.string.assembly_task_claim_unavailable_body),
            containerColor = palette.surfaceSoft,
            contentColor = palette.ink,
            borderColor = palette.lineStrong,
            icon = Icons.Outlined.Lock
        )
        state.claimState == PickingClaimState.AVAILABLE && state.status == OrderStatus.Placed -> NoticeBanner(
            title = stringResource(R.string.assembly_task_claim_available_title),
            body = stringResource(R.string.assembly_task_claim_available_body),
            containerColor = palette.surfaceTint,
            contentColor = palette.ink,
            borderColor = palette.lineStrong,
            icon = Icons.Outlined.Schedule,
            action = {
                Action(
                    title = stringResource(R.string.assembly_task_claim_action),
                    onClick = onClaim,
                    enabled = canClaimTask(state),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        )
    }
}
