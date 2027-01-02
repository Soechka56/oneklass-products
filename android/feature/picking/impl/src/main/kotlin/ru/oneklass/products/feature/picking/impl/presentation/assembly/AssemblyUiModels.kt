package ru.oneklass.products.feature.picking.impl.presentation.assembly

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import ru.oneklass.products.core.common.mvi.UiIntent
import ru.oneklass.products.core.common.mvi.UiState
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.OrderStatus
import ru.oneklass.products.feature.picking.api.domain.model.PickingServerCapabilities

@Immutable
internal data class StatusBadgeStyle(
    val label: String,
    val containerColor: Color,
    val contentColor: Color,
    val borderColor: Color,
    val icon: ImageVector
)

enum class PickingQueueFilter {
    ALL,
    NEW,
    IN_PROGRESS,
    WAITING_REVIEW,
    READY,
    COMPLETED
}

enum class PickingClaimState {
    AVAILABLE,
    PENDING,
    CLAIMED_BY_CURRENT_EMPLOYEE,
    CLAIMED_BY_OTHER,
    UNAVAILABLE
}

enum class PickingQueueActionKind {
    CLAIM,
    OPEN_TASK,
    OPEN_HANDOVER,
    OPEN_DETAILS
}

@Immutable
data class PickingQueueActionUi(val kind: PickingQueueActionKind, val enabled: Boolean = true)

@Immutable
data class PickingQueueItemUi(
    val taskId: String,
    val orderNumber: String,
    val status: OrderStatus,
    val fulfillmentType: FulfillmentType,
    val lineCount: Int? = null,
    val claimState: PickingClaimState = PickingClaimState.AVAILABLE,
    val primaryAction: PickingQueueActionUi? = null
)

sealed interface PickingQueueContentState {
    data object Loading : PickingQueueContentState

    @Immutable
    data class Ready(val items: List<PickingQueueItemUi>) : PickingQueueContentState

    data object UnknownStore : PickingQueueContentState

    @Immutable
    data class AccessRevoked(val canRefresh: Boolean = false) : PickingQueueContentState

    @Immutable
    data class ServiceUnavailable(val canRetry: Boolean = true) : PickingQueueContentState
}

@Immutable
data class PickingQueueUiState(
    val storeLabel: String? = null,
    val selectedFilter: PickingQueueFilter = PickingQueueFilter.ALL,
    val content: PickingQueueContentState = PickingQueueContentState.Loading,
    val canSelectStore: Boolean = false,
    val isRefreshing: Boolean = false
) : UiState

sealed interface PickingQueueIntent : UiIntent {
    data class SelectFilter(val filter: PickingQueueFilter) : PickingQueueIntent

    data class ClaimTask(val taskId: String) : PickingQueueIntent

    data class OpenTask(val taskId: String) : PickingQueueIntent

    data class OpenHandover(val taskId: String) : PickingQueueIntent

    data object Retry : PickingQueueIntent

    data object Refresh : PickingQueueIntent

    data object SelectStore : PickingQueueIntent
}

enum class ShortageReason {
    OUT_OF_STOCK,
    DAMAGED,
    EXPIRED_BATCH
}

@Immutable
data class PickingLineUi(
    val lineId: String,
    val productName: String,
    val requiredQty: Int,
    val pickedQty: Int,
    val sku: String? = null,
    val batchLabel: String? = null,
    val batchExpiryLabel: String? = null,
    val batchIsExpired: Boolean = false,
    val availableStockQty: Int? = null,
    val shortageReason: ShortageReason? = null,
    val isEditingAllowed: Boolean = true
)

@Immutable
data class PickingProgressUi(
    val pickedUnits: Int,
    val requiredUnits: Int,
    val resolvedLines: Int,
    val totalLines: Int,
    val uncheckedLines: Int,
    val hasShortage: Boolean
)

enum class WrongBarcodeReason {
    NOT_FOUND,
    NOT_IN_ORDER
}

sealed interface ScanFeedbackUi {
    data object Idle : ScanFeedbackUi

    @Immutable
    data class Submitting(val barcode: String? = null) : ScanFeedbackUi

    @Immutable
    data class PackCounted(
        val productName: String,
        val confirmedPickedQty: Int,
        val requiredQty: Int,
        val barcode: String? = null
    ) : ScanFeedbackUi

    @Immutable
    data class ExtraItem(val productName: String, val confirmedPickedQty: Int, val requiredQty: Int) : ScanFeedbackUi

    @Immutable
    data class WrongBarcode(val reason: WrongBarcodeReason, val barcode: String? = null) : ScanFeedbackUi

    @Immutable
    data class ExpiredBatch(
        val productName: String? = null,
        val batchLabel: String? = null,
        val expiryLabel: String? = null
    ) : ScanFeedbackUi

    @Immutable
    data class Rejected(val message: String) : ScanFeedbackUi
}

enum class FinishActionKind {
    COMPLETE_PICKING,
    SEND_FOR_REVIEW
}

@Immutable
data class FinishActionUiState(
    val kind: FinishActionKind = FinishActionKind.COMPLETE_PICKING,
    val enabled: Boolean = false,
    val disabledReason: String? = null
)

@Immutable
data class PickingHandoverUiState(
    val canVerifyPickupCode: Boolean = false,
    val verificationError: String? = null,
    val pickupBlockedReason: String? = null,
    val partnerClaimId: String? = null,
    val partnerStatusLabel: String? = null,
    val canHandoverToPartner: Boolean = false,
    val partnerBlockedReason: String? = null
)

@Immutable
data class ShortageSheetUiState(
    val taskId: String,
    val lineId: String,
    val productName: String,
    val requiredQty: Int,
    val factQty: Int,
    val sku: String? = null,
    val stockAvailable: Boolean = true,
    val selectedReason: ShortageReason? = null,
    val validationError: String? = null,
    val uncheckedOtherLinesCount: Int = 0,
    val isAwaitingCustomerReview: Boolean = false,
    val isSubmitting: Boolean = false,
    val canEdit: Boolean = true,
    val canSave: Boolean = false
) : UiState

sealed interface ShortageSheetIntent : UiIntent {
    data class ChangeFactQuantity(val lineId: String, val newFactQty: Int) : ShortageSheetIntent

    data class SelectReason(val lineId: String, val reason: ShortageReason) : ShortageSheetIntent

    data class Confirm(val lineId: String) : ShortageSheetIntent

    data object Dismiss : ShortageSheetIntent
}

@Immutable
data class ServerFulfillmentItemUi(
    val fulfillmentId: String,
    val status: String,
    val warehouseId: String? = null,
    val warehouseName: String? = null,
    val trackingNumber: String? = null,
    val createdAtIso: String? = null,
    val canApprove: Boolean = false,
    val canCancel: Boolean = false,
    val canUpdateTracking: Boolean = false
)

@Immutable
data class ServerFulfillmentUiState(
    val fulfillments: List<ServerFulfillmentItemUi> = emptyList(),
    val canFulfillOrder: Boolean = false,
    val fulfillDisabledReason: String? = null,
    val trackingNumberDraft: String = "",
    val actionErrorMessage: String? = null,
    val actionSuccessMessage: String? = null,
    val capabilities: PickingServerCapabilities = PickingServerCapabilities.SALEOR_DEFAULT
)

@Immutable
data class PickingTaskUiState(
    val taskId: String,
    val orderNumber: String,
    val status: OrderStatus,
    val fulfillmentType: FulfillmentType,
    val lines: List<PickingLineUi>,
    val storeLabel: String? = null,
    val claimState: PickingClaimState = PickingClaimState.AVAILABLE,
    val canClaim: Boolean = false,
    val claimErrorMessage: String? = null,
    val barcodeDraft: String = "",
    val scanFeedback: ScanFeedbackUi = ScanFeedbackUi.Idle,
    val canScan: Boolean = false,
    val finishAction: FinishActionUiState = FinishActionUiState(),
    val handover: PickingHandoverUiState = PickingHandoverUiState(),
    val shortageSheet: ShortageSheetUiState? = null,
    val serverFulfillment: ServerFulfillmentUiState = ServerFulfillmentUiState(),
    val blockedActionMessage: String? = null,
    val isSubmitting: Boolean = false
) : UiState

sealed interface PickingTaskIntent : UiIntent {
    data object Back : PickingTaskIntent

    data object Refresh : PickingTaskIntent

    data class ClaimTask(val taskId: String) : PickingTaskIntent

    data class BarcodeDraftChanged(val value: String) : PickingTaskIntent

    data class SubmitBarcode(val taskId: String, val barcode: String) : PickingTaskIntent

    data class OpenShortageSheet(val lineId: String) : PickingTaskIntent

    data class Shortage(val intent: ShortageSheetIntent) : PickingTaskIntent

    data class FinishTask(val taskId: String) : PickingTaskIntent

    data class SubmitPickupCode(val taskId: String, val code: String) : PickingTaskIntent

    data class RequestPartnerHandover(val taskId: String) : PickingTaskIntent

    data class FulfillOrder(val orderId: String) : PickingTaskIntent

    data class ApproveFulfillment(val fulfillmentId: String) : PickingTaskIntent

    data class CancelFulfillment(val fulfillmentId: String, val warehouseId: String) : PickingTaskIntent

    data class TrackingNumberDraftChanged(val value: String) : PickingTaskIntent

    data class SubmitTrackingNumber(val fulfillmentId: String, val trackingNumber: String) : PickingTaskIntent
}
