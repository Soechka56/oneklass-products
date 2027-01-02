package ru.oneklass.products.feature.picking.impl.presentation.assembly

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.OrderStatus

class AssemblyValidationAndRulesWave4Test {
    @Test
    fun `when another picker claims task concurrently then conflict locks claim scan edit and finish`() {
        val initial = PickingTaskUiState(
            taskId = "t-1",
            orderNumber = "1044",
            status = OrderStatus.Placed,
            fulfillmentType = FulfillmentType.PICKUP,
            claimState = PickingClaimState.AVAILABLE,
            canClaim = true,
            canScan = true,
            lines = listOf(
                PickingLineUi(
                    lineId = "l-1",
                    productName = "Молоко",
                    requiredQty = 2,
                    pickedQty = 0,
                    sku = "SKU-MILK",
                    isEditingAllowed = true
                )
            ),
            finishAction = FinishActionUiState(enabled = true)
        )

        assertEquals(ClaimEvaluation.BlockedByBackend, evaluateTaskClaim(initial, canClaimOnBackend = false))
        assertEquals(ClaimEvaluation.Allowed, evaluateTaskClaim(initial, canClaimOnBackend = true))

        val conflicted = applyClaimConflict(initial, "Конфликт 409: заказ уже взял другой сборщик")
        val evaluation = evaluateTaskClaim(conflicted, canClaimOnBackend = true)

        assertTrue(evaluation is ClaimEvaluation.ConflictWithOtherPicker)
        assertEquals(
            "Конфликт 409: заказ уже взял другой сборщик",
            (evaluation as ClaimEvaluation.ConflictWithOtherPicker).message
        )
        assertEquals(PickingClaimState.CLAIMED_BY_OTHER, conflicted.claimState)
        assertFalse(canClaimTask(conflicted))
        assertFalse(canShowScanner(conflicted))
        assertFalse(canSubmitScan(conflicted))
        assertFalse(canEditTaskLine(conflicted, conflicted.lines.first()))
        assertFalse(canFinishTask(conflicted))
    }

    @Test
    fun `when scanning valid unexpired batch then increments strictly by one pack and rejects expired batch`() {
        val validLine = PickingLineUi(
            lineId = "l-milk",
            productName = "Молоко",
            requiredQty = 2,
            pickedQty = 0,
            sku = "SKU-MILK",
            batchLabel = "B-2027",
            batchExpiryLabel = "2027-01-10",
            batchIsExpired = false
        )
        val todayLine = PickingLineUi(
            lineId = "l-bread",
            productName = "Хлеб",
            requiredQty = 1,
            pickedQty = 0,
            sku = "SKU-BREAD",
            batchLabel = "B-TODAY",
            batchExpiryLabel = "2027-01-02",
            batchIsExpired = false
        )
        val expiredByFlag = PickingLineUi(
            lineId = "l-yogurt",
            productName = "Йогурт",
            requiredQty = 2,
            pickedQty = 1,
            sku = "SKU-YOGURT",
            batchLabel = "B-OLD-FLAG",
            batchExpiryLabel = "2027-01-20",
            batchIsExpired = true
        )
        val expiredByDate = PickingLineUi(
            lineId = "l-kefir",
            productName = "Кефир",
            requiredQty = 2,
            pickedQty = 0,
            sku = "SKU-KEFIR",
            batchLabel = "B-OLD-DATE",
            batchExpiryLabel = "2026-12-31",
            batchIsExpired = false
        )
        val task = PickingTaskUiState(
            taskId = "t-2",
            orderNumber = "1045",
            status = OrderStatus.Picking,
            fulfillmentType = FulfillmentType.PICKUP,
            claimState = PickingClaimState.CLAIMED_BY_CURRENT_EMPLOYEE,
            canScan = true,
            lines = listOf(validLine, todayLine, expiredByFlag, expiredByDate)
        )

        val scan1 = validatePackScan(task, "SKU-MILK", todayIsoDate = "2027-01-02")
        assertTrue(scan1 is PackScanValidationResult.Accepted)
        assertEquals(1, (scan1 as PackScanValidationResult.Accepted).nextPickedQty)
        val updatedLines = applyValidatedPackScan(task.lines, scan1)
        assertEquals(1, updatedLines.first { it.lineId == "l-milk" }.pickedQty)

        val scanToday = validatePackScan(task, "SKU-BREAD", todayIsoDate = "2027-01-02")
        assertTrue(scanToday is PackScanValidationResult.Accepted)

        val scanExpiredFlag = validatePackScan(task, "SKU-YOGURT", todayIsoDate = "2027-01-02")
        assertTrue(scanExpiredFlag is PackScanValidationResult.RejectedExpiredBatch)
        assertEquals(task.lines, applyValidatedPackScan(task.lines, scanExpiredFlag))
        assertEquals(1, applyValidatedPackScan(task.lines, scanExpiredFlag).first { it.lineId == "l-yogurt" }.pickedQty)

        val scanExpiredDate = validatePackScan(task, "SKU-KEFIR", todayIsoDate = "2027-01-02")
        assertTrue(scanExpiredDate is PackScanValidationResult.RejectedExpiredBatch)
        assertEquals(0, applyValidatedPackScan(task.lines, scanExpiredDate).first { it.lineId == "l-kefir" }.pickedQty)
    }

    @Test
    fun `when scanning extra pack wrong item or on Saleor backend then rejected without mutating pickedQty`() {
        val line = PickingLineUi(
            lineId = "l-1",
            productName = "Сыр",
            requiredQty = 2,
            pickedQty = 1,
            sku = "SKU-CHEESE"
        )
        val task = PickingTaskUiState(
            taskId = "t-3",
            orderNumber = "1046",
            status = OrderStatus.Picking,
            fulfillmentType = FulfillmentType.PICKUP,
            claimState = PickingClaimState.CLAIMED_BY_CURRENT_EMPLOYEE,
            canScan = true,
            lines = listOf(line)
        )

        // First scan reaches 2/2 (strictly +1).
        val accepted = validatePackScan(task, "SKU-CHEESE")
        assertEquals(
            PackScanValidationResult.Accepted("l-1", "Сыр", nextPickedQty = 2, requiredQty = 2),
            accepted
        )
        val afterFirst = task.copy(lines = applyValidatedPackScan(task.lines, accepted))
        assertEquals(2, afterFirst.lines.first().pickedQty)

        // Over-pick attempt (3rd pack when required is 2) MUST be rejected and qty stays 2.
        val overpick = validatePackScan(afterFirst, "SKU-CHEESE")
        assertTrue(overpick is PackScanValidationResult.RejectedOverpick)
        assertEquals(2, applyValidatedPackScan(afterFirst.lines, overpick).first().pickedQty)

        // Wrong item MUST be rejected and qty stays unchanged.
        val wrongItem = validatePackScan(task, "SKU-UNKNOWN")
        assertEquals(PackScanValidationResult.RejectedWrongItem("SKU-UNKNOWN"), wrongItem)
        assertEquals(1, applyValidatedPackScan(task.lines, wrongItem).first().pickedQty)

        // On Saleor (canScanOnBackend = false), scan is BLOCKED and never mutates pickedQty.
        val blocked = validatePackScan(task, "SKU-CHEESE", canScanOnBackend = false)
        assertEquals(PackScanValidationResult.RejectedBlockedByBackend, blocked)
        assertEquals(1, applyValidatedPackScan(task.lines, blocked).first().pickedQty)
    }

    @Test
    fun `when recording shortage then blank reason is rejected and NeedsReview locks all picking edits`() {
        assertEquals(
            ShortageDecisionValidation.BlockedByBackend,
            validateShortageDecision(
                pickedQty = 1,
                requiredQty = 2,
                reasonText = "Нет на полке",
                orderStatus = OrderStatus.Picking,
                canRecordOnBackend = false
            )
        )
        assertEquals(
            ShortageDecisionValidation.ReasonRequired,
            validateShortageDecision(
                pickedQty = 1,
                requiredQty = 2,
                reasonText = "   ",
                orderStatus = OrderStatus.Picking,
                canRecordOnBackend = true
            )
        )
        assertEquals(
            ShortageDecisionValidation.Valid(requiresCustomerReview = true),
            validateShortageDecision(
                pickedQty = 1,
                requiredQty = 2,
                reasonText = "Нет на полке",
                orderStatus = OrderStatus.Picking,
                canRecordOnBackend = true
            )
        )
        assertEquals(
            ShortageDecisionValidation.LockedAwaitingBuyerDecision,
            validateShortageDecision(
                pickedQty = 1,
                requiredQty = 2,
                reasonText = "Нет на полке",
                orderStatus = OrderStatus.NeedsReview,
                canRecordOnBackend = true
            )
        )

        val sheetNoReason = ShortageSheetUiState(
            taskId = "t-4",
            lineId = "l-1",
            productName = "Молоко",
            requiredQty = 2,
            factQty = 1,
            selectedReason = null,
            canEdit = true,
            canSave = true
        )
        assertFalse(canSaveShortage(sheetNoReason))
        assertTrue(canSaveShortage(sheetNoReason.copy(selectedReason = ShortageReason.OUT_OF_STOCK)))
        assertFalse(
            canSaveShortage(
                sheetNoReason.copy(
                    selectedReason = ShortageReason.OUT_OF_STOCK,
                    isAwaitingCustomerReview = true
                )
            )
        )

        val awaitingReviewTask = PickingTaskUiState(
            taskId = "t-4",
            orderNumber = "1047",
            status = OrderStatus.NeedsReview,
            fulfillmentType = FulfillmentType.PICKUP,
            claimState = PickingClaimState.CLAIMED_BY_CURRENT_EMPLOYEE,
            canScan = true,
            lines = listOf(PickingLineUi("l-1", "Молоко", requiredQty = 2, pickedQty = 1, sku = "SKU-MILK")),
            finishAction = FinishActionUiState(enabled = true)
        )
        assertFalse(canEditTaskLine(awaitingReviewTask, awaitingReviewTask.lines.first()))
        assertFalse(canFinishTask(awaitingReviewTask))
        assertFalse(canSubmitScan(awaitingReviewTask.copy(barcodeDraft = "SKU-MILK")))
        assertEquals(
            PackScanValidationResult.RejectedTaskNotEditable,
            validatePackScan(awaitingReviewTask, "SKU-MILK")
        )
    }

    @Test
    fun `when evaluating pickup handover then invalid valid repeated and blocked states follow strict contract`() {
        val readyPickup = PickingTaskUiState(
            taskId = "t-5",
            orderNumber = "1050",
            status = OrderStatus.Ready,
            fulfillmentType = FulfillmentType.PICKUP,
            claimState = PickingClaimState.CLAIMED_BY_CURRENT_EMPLOYEE,
            lines = emptyList(),
            handover = PickingHandoverUiState(canVerifyPickupCode = true)
        )

        // Invalid code formats keep status Ready.
        assertEquals(PickupHandoverValidation.InvalidCodeFormat, evaluatePickupHandover(readyPickup, ""))
        assertEquals(PickupHandoverValidation.InvalidCodeFormat, evaluatePickupHandover(readyPickup, "12345"))
        assertEquals(PickupHandoverValidation.InvalidCodeFormat, evaluatePickupHandover(readyPickup, "12ab56"))

        // Server-rejected mismatch keeps status Ready.
        assertEquals(
            PickupHandoverValidation.ServerCodeMismatch(OrderStatus.Ready),
            evaluatePickupHandover(readyPickup, "654321", serverConfirmedMatch = false)
        )

        // Server-confirmed valid code transitions to Issued.
        assertEquals(
            PickupHandoverValidation.Issued(nextStatus = OrderStatus.Issued, stockWrittenOff = true),
            evaluatePickupHandover(readyPickup, "123456", serverConfirmedMatch = true)
        )

        // Repeated code on already-issued order is idempotent with no double stock write-off.
        val issuedPickup = readyPickup.copy(status = OrderStatus.Issued)
        assertEquals(
            PickupHandoverValidation.AlreadyIssuedIdempotent(
                currentStatus = OrderStatus.Issued,
                stockWrittenOff = false
            ),
            evaluatePickupHandover(issuedPickup, "123456", serverConfirmedMatch = true)
        )

        // Non-ready status rejected.
        assertEquals(
            PickupHandoverValidation.InvalidStatus,
            evaluatePickupHandover(
                readyPickup.copy(status = OrderStatus.Picking),
                "123456",
                serverConfirmedMatch = true
            )
        )

        // Delivery order never uses pickup code.
        assertEquals(
            PickupHandoverValidation.NotPickupOrder,
            evaluatePickupHandover(readyPickup.copy(fulfillmentType = FulfillmentType.DELIVERY), "123456")
        )

        // On Saleor (canVerifyPickupCode = false), pickup handover is BLOCKED.
        assertEquals(
            PickupHandoverValidation.BlockedByBackend,
            evaluatePickupHandover(
                readyPickup.copy(handover = PickingHandoverUiState(canVerifyPickupCode = false)),
                "123456"
            )
        )
    }

    @Test
    fun `security invariant no production class in picking or stock generates a client pickup code`() {
        val forbiddenPatterns = listOf(
            Regex("""\bSecureRandom\b"""),
            Regex("""\bkotlin\.random\.Random\b"""),
            Regex("""\bjava\.util\.Random\b"""),
            Regex("""\bRandom\.nextInt\b"""),
            Regex("""\bgeneratePickupCode\b""", RegexOption.IGNORE_CASE),
            Regex("""\bcreatePickupCode\b""", RegexOption.IGNORE_CASE)
        )
        val projectRoot = File(System.getProperty("user.dir") ?: ".").let { cwd ->
            if (File(cwd, "src/main").isDirectory) cwd.parentFile?.parentFile ?: cwd else cwd
        }
        val mainSourceDirs = listOf(
            File(projectRoot, "picking/api/src/main"),
            File(projectRoot, "picking/impl/src/main"),
            File(projectRoot, "stock/api/src/main"),
            File(projectRoot, "stock/impl/src/main")
        ).filter { it.isDirectory }

        assertTrue("Expected picking and stock main source directories to exist", mainSourceDirs.size >= 2)
        val kotlinFiles = mainSourceDirs.flatMap { dir ->
            dir.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        }
        assertTrue("Expected production Kotlin files to scan", kotlinFiles.isNotEmpty())

        kotlinFiles.forEach { file ->
            val content = file.readText()
            forbiddenPatterns.forEach { pattern ->
                assertFalse(
                    "Security violation: client-side code generation token '${pattern.pattern}' found in ${file.path}",
                    pattern.containsMatchIn(content)
                )
            }
        }
    }
}
