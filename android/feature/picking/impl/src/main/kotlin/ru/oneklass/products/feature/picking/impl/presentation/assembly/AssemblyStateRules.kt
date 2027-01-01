package ru.oneklass.products.feature.picking.impl.presentation.assembly

import ru.oneklass.products.core.model.OrderStatus

internal fun isLineResolved(line: PickingLineUi): Boolean {
    val required = line.requiredQty.coerceAtLeast(0)
    val picked = line.pickedQty.coerceAtLeast(0)
    return picked >= required || line.shortageReason != null
}

internal fun computePickingProgress(lines: List<PickingLineUi>): PickingProgressUi {
    val requiredUnits = lines.sumOf { it.requiredQty.coerceAtLeast(0) }
    val pickedUnits = lines.sumOf { it.pickedQty.coerceAtLeast(0) }
    val resolvedLines = lines.count(::isLineResolved)
    val totalLines = lines.size
    val uncheckedLines = (totalLines - resolvedLines).coerceAtLeast(0)
    val hasShortage = lines.any { it.pickedQty.coerceAtLeast(0) < it.requiredQty.coerceAtLeast(0) }
    return PickingProgressUi(
        pickedUnits = pickedUnits,
        requiredUnits = requiredUnits,
        resolvedLines = resolvedLines,
        totalLines = totalLines,
        uncheckedLines = uncheckedLines,
        hasShortage = hasShortage
    )
}

internal fun progressFraction(progress: PickingProgressUi): Float {
    if (progress.requiredUnits <= 0) return 0f
    return (progress.pickedUnits.toFloat() / progress.requiredUnits.toFloat()).coerceIn(0f, 1f)
}

internal fun sortPickingLines(lines: List<PickingLineUi>): List<PickingLineUi> =
    // Непроверенные позиции поднимаем вверх, сохраняя исходный порядок внутри каждой группы.
    lines.sortedBy { line ->
        when {
            !isLineResolved(line) -> 0
            line.pickedQty.coerceAtLeast(0) < line.requiredQty.coerceAtLeast(0) -> 1
            else -> 2
        }
    }

internal fun canClaimTask(state: PickingTaskUiState): Boolean = state.canClaim &&
    !state.isSubmitting &&
    state.status == OrderStatus.Placed &&
    state.claimState == PickingClaimState.AVAILABLE

internal fun canShowScanner(state: PickingTaskUiState): Boolean =
    state.claimState == PickingClaimState.CLAIMED_BY_CURRENT_EMPLOYEE &&
        state.status == OrderStatus.Picking

internal fun canSubmitScan(state: PickingTaskUiState): Boolean = canShowScanner(state) &&
    state.canScan &&
    !state.isSubmitting &&
    state.scanFeedback !is ScanFeedbackUi.Submitting &&
    state.barcodeDraft.isNotBlank()

internal fun canEditTaskLine(state: PickingTaskUiState, line: PickingLineUi): Boolean =
    state.claimState == PickingClaimState.CLAIMED_BY_CURRENT_EMPLOYEE &&
        state.status == OrderStatus.Picking &&
        !state.status.requiresCustomerReview &&
        !state.isSubmitting &&
        line.isEditingAllowed

internal fun canFinishTask(state: PickingTaskUiState): Boolean = state.finishAction.enabled &&
    state.claimState == PickingClaimState.CLAIMED_BY_CURRENT_EMPLOYEE &&
    state.status == OrderStatus.Picking &&
    !state.status.requiresCustomerReview &&
    !state.isSubmitting
