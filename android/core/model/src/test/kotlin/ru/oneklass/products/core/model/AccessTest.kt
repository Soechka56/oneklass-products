package ru.oneklass.products.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessTest {

    @Test
    fun userIdAndStoreIdRejectEmptyAndBlankValues() {
        assertThrows(IllegalArgumentException::class.java) { UserId("") }
        assertThrows(IllegalArgumentException::class.java) { UserId("   ") }
        assertThrows(IllegalArgumentException::class.java) { UserId("\t\n") }

        assertThrows(IllegalArgumentException::class.java) { StoreId("") }
        assertThrows(IllegalArgumentException::class.java) { StoreId("   ") }
        assertThrows(IllegalArgumentException::class.java) { StoreId("\t\n") }

        assertEquals("customer-1", UserId("customer-1").value)
        assertEquals("store-1", StoreId("store-1").value)
    }

    @Test
    fun sessionGenerationValidatesBoundsComparesAndIncrements() {
        assertEquals(SessionGeneration(0L), SessionGeneration.INITIAL)
        assertThrows(IllegalArgumentException::class.java) { SessionGeneration(-1L) }
        assertThrows(IllegalArgumentException::class.java) { SessionGeneration(Long.MIN_VALUE) }

        val first = SessionGeneration.INITIAL.next()
        val second = first.next()
        assertEquals(SessionGeneration(1L), first)
        assertEquals(SessionGeneration(2L), second)
        assertTrue(SessionGeneration.INITIAL < first)
        assertTrue(second > first)
        assertEquals(0, first.compareTo(SessionGeneration(1L)))

        val maxGeneration = SessionGeneration(Long.MAX_VALUE)
        assertThrows(IllegalStateException::class.java) { maxGeneration.next() }
    }

    @Test
    fun employeeCreationRejectsActiveStoreOutsideAllowedStores() {
        val userId = UserId("employee-1")
        val storeA = StoreId("store-a")
        val storeB = StoreId("store-b")

        assertThrows(IllegalArgumentException::class.java) {
            AccessScope(
                userId = userId,
                role = UserRole.EMPLOYEE,
                activeStoreId = storeB,
                allowedStoreIds = setOf(storeA),
                generation = SessionGeneration.INITIAL
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            AccessScope(
                userId = userId,
                role = UserRole.EMPLOYEE,
                activeStoreId = storeA,
                allowedStoreIds = emptySet(),
                generation = SessionGeneration.INITIAL
            )
        }

        val withoutActiveStore = AccessScope(
            userId = userId,
            role = UserRole.EMPLOYEE,
            activeStoreId = null,
            allowedStoreIds = setOf(storeA),
            generation = SessionGeneration.INITIAL
        )
        assertEquals(setOf(storeA), withoutActiveStore.allowedStoreIds)

        val explicitAllowed = AccessScope(
            userId = userId,
            role = UserRole.EMPLOYEE,
            activeStoreId = storeA,
            allowedStoreIds = setOf(storeA),
            generation = SessionGeneration.INITIAL
        )
        assertEquals(setOf(storeA), explicitAllowed.allowedStoreIds)
    }

    @Test
    fun employeeDoesNotReceiveStoreRightsAutomaticallyFromActiveStoreId() {
        val employeeId = UserId("employee-1")
        val storeA = StoreId("store-a")
        val storeB = StoreId("store-b")

        assertThrows(IllegalArgumentException::class.java) {
            AccessScope(
                userId = employeeId,
                role = UserRole.EMPLOYEE,
                activeStoreId = storeA,
                generation = SessionGeneration.INITIAL
            )
        }

        val employeeWithoutActiveStore = AccessScope(
            userId = employeeId,
            role = UserRole.EMPLOYEE,
            activeStoreId = null,
            generation = SessionGeneration.INITIAL
        )
        assertEquals(emptySet<StoreId>(), employeeWithoutActiveStore.allowedStoreIds)
        assertFalse(employeeWithoutActiveStore.canManageStore(storeA))

        val customerScope = AccessScope(
            userId = UserId("customer-1"),
            role = UserRole.CUSTOMER,
            activeStoreId = storeA,
            generation = SessionGeneration.INITIAL
        )
        assertEquals(emptySet<StoreId>(), customerScope.allowedStoreIds)
        assertThrows(IllegalArgumentException::class.java) {
            customerScope.copy(role = UserRole.EMPLOYEE)
        }
        assertThrows(IllegalArgumentException::class.java) {
            customerScope.switchAccount(
                userId = employeeId,
                role = UserRole.EMPLOYEE,
                activeStoreId = storeB
            )
        }

        val switchedWithoutActiveStore = customerScope.switchAccount(
            userId = employeeId,
            role = UserRole.EMPLOYEE,
            activeStoreId = null
        )
        assertEquals(emptySet<StoreId>(), switchedWithoutActiveStore.allowedStoreIds)
        assertFalse(switchedWithoutActiveStore.canManageStore(storeA))
    }

    @Test
    fun allowedStoreIdsAreDefensivelyCopiedAndImmutable() {
        val userId = UserId("employee-1")
        val storeA = StoreId("store-a")
        val storeB = StoreId("store-b")
        val storeC = StoreId("store-c")

        val sourceStores = mutableSetOf(storeA)
        val scope = AccessScope(
            userId = userId,
            role = UserRole.EMPLOYEE,
            activeStoreId = storeA,
            allowedStoreIds = sourceStores,
            generation = SessionGeneration.INITIAL
        )
        sourceStores.add(storeB)
        assertEquals(setOf(storeA), scope.allowedStoreIds)
        assertTrue(scope.canManageStore(storeA))
        assertFalse(scope.canManageStore(storeB))

        sourceStores.clear()
        assertEquals(setOf(storeA), scope.allowedStoreIds)
        assertUnmodifiable(scope.allowedStoreIds, storeC)

        val copySource = mutableSetOf(storeA)
        val copied = scope.copy(allowedStoreIds = copySource)
        copySource.add(storeB)
        assertEquals(setOf(storeA), copied.allowedStoreIds)
        assertFalse(copied.canManageStore(storeB))
        assertUnmodifiable(copied.allowedStoreIds, storeC)

        val switchSource = mutableSetOf(storeB)
        val switched = scope.switchAccount(
            userId = UserId("employee-2"),
            role = UserRole.EMPLOYEE,
            activeStoreId = storeB,
            allowedStoreIds = switchSource
        )
        switchSource.add(storeA)
        assertEquals(setOf(storeB), switched.allowedStoreIds)
        assertFalse(switched.canManageStore(storeA))
        assertUnmodifiable(switched.allowedStoreIds, storeC)

        val customerSource = mutableSetOf(storeA)
        val customerScope = AccessScope(
            userId = UserId("customer-1"),
            role = UserRole.CUSTOMER,
            activeStoreId = storeA,
            allowedStoreIds = customerSource,
            generation = SessionGeneration.INITIAL
        )
        customerSource.add(storeB)
        assertEquals(setOf(storeA), customerScope.allowedStoreIds)
        assertUnmodifiable(customerScope.allowedStoreIds, storeC)

        val equivalent = AccessScope(
            userId = userId,
            role = UserRole.EMPLOYEE,
            activeStoreId = storeA,
            allowedStoreIds = mutableSetOf(storeA),
            generation = SessionGeneration.INITIAL
        )
        assertEquals(scope, equivalent)
        assertEquals(scope.hashCode(), equivalent.hashCode())
        assertTrue(scope.toString().contains("allowedStoreIds=[$storeA]"))
    }

    @Test
    fun canManageStoreAllowsOnlyAssignedEmployeeStores() {
        val storeA = StoreId("store-a")
        val storeB = StoreId("store-b")
        val storeC = StoreId("store-c")

        val employee = AccessScope(
            userId = UserId("employee-1"),
            role = UserRole.EMPLOYEE,
            activeStoreId = storeA,
            allowedStoreIds = setOf(storeA, storeB),
            generation = SessionGeneration.INITIAL
        )
        assertTrue(employee.canManageStore(storeA))
        assertTrue(employee.canManageStore(storeB))
        assertFalse(employee.canManageStore(storeC))

        val customer = AccessScope(
            userId = UserId("customer-1"),
            role = UserRole.CUSTOMER,
            activeStoreId = storeA,
            allowedStoreIds = setOf(storeA),
            generation = SessionGeneration.INITIAL
        )
        assertFalse(customer.canManageStore(storeA))
        assertFalse(customer.canManageStore(storeB))
    }

    @Test
    fun ownsUserDataIsolatesDifferentAccounts() {
        val customerId = UserId("customer-1")
        val otherCustomerId = UserId("customer-2")
        val employeeId = UserId("employee-1")

        val customerScope = AccessScope(
            userId = customerId,
            role = UserRole.CUSTOMER,
            activeStoreId = StoreId("store-a"),
            generation = SessionGeneration.INITIAL
        )
        assertTrue(customerScope.ownsUserData(customerId))
        assertFalse(customerScope.ownsUserData(otherCustomerId))
        assertFalse(customerScope.ownsUserData(employeeId))

        val employeeScope = AccessScope(
            userId = employeeId,
            role = UserRole.EMPLOYEE,
            activeStoreId = StoreId("store-a"),
            allowedStoreIds = setOf(StoreId("store-a")),
            generation = SessionGeneration.INITIAL
        )
        assertTrue(employeeScope.ownsUserData(employeeId))
        assertFalse(employeeScope.ownsUserData(customerId))
    }

    @Test
    fun switchStoreForEmployeeAdvancesGenerationAndRejectsForbiddenStore() {
        val storeA = StoreId("store-a")
        val storeB = StoreId("store-b")
        val storeC = StoreId("store-c")
        val initial = AccessScope(
            userId = UserId("employee-1"),
            role = UserRole.EMPLOYEE,
            activeStoreId = storeA,
            allowedStoreIds = setOf(storeA, storeB),
            generation = SessionGeneration.INITIAL
        )

        val switched = initial.switchStore(storeB)

        assertEquals(storeB, switched.activeStoreId)
        assertEquals(setOf(storeA, storeB), switched.allowedStoreIds)
        assertEquals(SessionGeneration(1L), switched.generation)
        assertFalse(switched.acceptsResultFrom(initial))
        assertTrue(initial.isStaleFor(switched))
        assertTrue(switched.acceptsResultFrom(switched))
        assertFalse(switched.isStaleFor(switched))

        assertThrows(IllegalArgumentException::class.java) {
            initial.switchStore(storeC)
        }
    }

    @Test
    fun switchStoreForCustomerAdvancesGenerationAndUpdatesAllowedStoreIds() {
        val storeA = StoreId("store-a")
        val storeB = StoreId("store-b")
        val initial = AccessScope(
            userId = UserId("customer-1"),
            role = UserRole.CUSTOMER,
            activeStoreId = storeA,
            generation = SessionGeneration.INITIAL
        )

        val switched = initial.switchStore(storeB)

        assertEquals(storeB, switched.activeStoreId)
        assertEquals(setOf(storeB), switched.allowedStoreIds)
        assertEquals(SessionGeneration(1L), switched.generation)
        assertFalse(switched.acceptsResultFrom(initial))
        assertTrue(initial.isStaleFor(switched))

        val fromNullStore = AccessScope(
            userId = UserId("customer-1"),
            role = UserRole.CUSTOMER,
            activeStoreId = null,
            generation = SessionGeneration.INITIAL
        ).switchStore(storeA)
        assertEquals(storeA, fromNullStore.activeStoreId)
        assertEquals(setOf(storeA), fromNullStore.allowedStoreIds)
        assertEquals(SessionGeneration(1L), fromNullStore.generation)
    }

    @Test
    fun switchStoreToSameActiveStoreReturnsSameScopeWithoutAdvancingGeneration() {
        val storeA = StoreId("store-a")
        val customerScope = AccessScope(
            userId = UserId("customer-1"),
            role = UserRole.CUSTOMER,
            activeStoreId = storeA,
            generation = SessionGeneration(2L)
        )
        val employeeScope = AccessScope(
            userId = UserId("employee-1"),
            role = UserRole.EMPLOYEE,
            activeStoreId = storeA,
            allowedStoreIds = setOf(storeA, StoreId("store-b")),
            generation = SessionGeneration(3L)
        )

        val sameCustomer = customerScope.switchStore(storeA)
        assertSame(customerScope, sameCustomer)
        assertEquals(SessionGeneration(2L), sameCustomer.generation)
        assertTrue(sameCustomer.acceptsResultFrom(customerScope))
        assertFalse(customerScope.isStaleFor(sameCustomer))

        val sameEmployee = employeeScope.switchStore(storeA)
        assertSame(employeeScope, sameEmployee)
        assertEquals(SessionGeneration(3L), sameEmployee.generation)
    }

    @Test
    fun switchAccountAdvancesGenerationAndInvalidatesPreviousScope() {
        val storeA = StoreId("store-a")
        val storeB = StoreId("store-b")
        val previous = AccessScope(
            userId = UserId("customer-1"),
            role = UserRole.CUSTOMER,
            activeStoreId = storeA,
            generation = SessionGeneration.INITIAL
        )

        val switched = previous.switchAccount(
            userId = UserId("employee-1"),
            role = UserRole.EMPLOYEE,
            activeStoreId = storeB,
            allowedStoreIds = setOf(storeB)
        )

        assertEquals(UserId("employee-1"), switched.userId)
        assertEquals(UserRole.EMPLOYEE, switched.role)
        assertEquals(storeB, switched.activeStoreId)
        assertEquals(setOf(storeB), switched.allowedStoreIds)
        assertEquals(SessionGeneration(1L), switched.generation)
        assertFalse(switched.acceptsResultFrom(previous))
        assertTrue(previous.isStaleFor(switched))

        assertThrows(IllegalArgumentException::class.java) {
            previous.switchAccount(
                userId = UserId("employee-2"),
                role = UserRole.EMPLOYEE,
                activeStoreId = storeB,
                allowedStoreIds = setOf(storeA)
            )
        }
    }

    @Test
    fun switchAccountWithSameUserStillInvalidatesPreviousScope() {
        val userId = UserId("customer-1")
        val storeA = StoreId("store-a")
        val previous = AccessScope(
            userId = userId,
            role = UserRole.CUSTOMER,
            activeStoreId = storeA,
            generation = SessionGeneration(4L)
        )

        val relogged = previous.switchAccount(
            userId = userId,
            role = UserRole.CUSTOMER,
            activeStoreId = storeA
        )

        assertEquals(SessionGeneration(5L), relogged.generation)
        assertFalse(relogged.acceptsResultFrom(previous))
        assertTrue(previous.isStaleFor(relogged))
    }

    @Test
    fun acceptsResultFromRequiresMatchingGenerationUserRoleAndActiveStore() {
        val userA = UserId("user-a")
        val userB = UserId("user-b")
        val storeA = StoreId("store-a")
        val storeB = StoreId("store-b")
        val gen1 = SessionGeneration(1L)
        val gen2 = SessionGeneration(2L)

        val current = AccessScope(
            userId = userA,
            role = UserRole.CUSTOMER,
            activeStoreId = storeA,
            generation = gen1
        )
        val matching = AccessScope(
            userId = userA,
            role = UserRole.CUSTOMER,
            activeStoreId = storeA,
            generation = gen1
        )
        val differentGeneration = current.copy(generation = gen2)
        val differentUser = current.copy(userId = userB)
        val differentRole = current.copy(role = UserRole.EMPLOYEE, allowedStoreIds = setOf(storeA))
        val differentStore = current.copy(activeStoreId = storeB, allowedStoreIds = setOf(storeB))
        val nullStore = current.copy(activeStoreId = null, allowedStoreIds = emptySet())

        assertTrue(current.acceptsResultFrom(matching))
        assertFalse(matching.isStaleFor(current))

        assertFalse(current.acceptsResultFrom(differentGeneration))
        assertTrue(differentGeneration.isStaleFor(current))

        assertFalse(current.acceptsResultFrom(differentUser))
        assertTrue(differentUser.isStaleFor(current))

        assertFalse(current.acceptsResultFrom(differentRole))
        assertTrue(differentRole.isStaleFor(current))

        assertFalse(current.acceptsResultFrom(differentStore))
        assertTrue(differentStore.isStaleFor(current))

        assertFalse(current.acceptsResultFrom(nullStore))
        assertTrue(nullStore.isStaleFor(current))
    }

    @Test
    fun permissionChangesInvalidatePreviousResultsEvenWithSameGeneration() {
        val employeeId = UserId("employee-1")
        val storeA = StoreId("store-a")
        val storeB = StoreId("store-b")
        val gen1 = SessionGeneration(1L)

        val broader = AccessScope(
            userId = employeeId,
            role = UserRole.EMPLOYEE,
            activeStoreId = storeA,
            allowedStoreIds = setOf(storeA, storeB),
            generation = gen1
        )
        val narrowed = broader.copy(allowedStoreIds = setOf(storeA))
        val matching = AccessScope(
            userId = employeeId,
            role = UserRole.EMPLOYEE,
            activeStoreId = storeA,
            allowedStoreIds = mutableSetOf(storeB, storeA),
            generation = gen1
        )

        assertTrue(broader.acceptsResultFrom(matching))
        assertFalse(matching.isStaleFor(broader))

        assertFalse(narrowed.acceptsResultFrom(broader))
        assertTrue(broader.isStaleFor(narrowed))

        assertFalse(broader.acceptsResultFrom(narrowed))
        assertTrue(narrowed.isStaleFor(broader))

        val withoutActiveA = AccessScope(
            userId = employeeId,
            role = UserRole.EMPLOYEE,
            activeStoreId = null,
            allowedStoreIds = setOf(storeA),
            generation = gen1
        )
        val withoutActiveB = withoutActiveA.copy(allowedStoreIds = setOf(storeB))
        val withoutActiveEmpty = withoutActiveA.copy(allowedStoreIds = emptySet())

        assertFalse(withoutActiveB.acceptsResultFrom(withoutActiveA))
        assertTrue(withoutActiveA.isStaleFor(withoutActiveB))
        assertFalse(withoutActiveEmpty.acceptsResultFrom(withoutActiveA))
        assertTrue(withoutActiveA.isStaleFor(withoutActiveEmpty))

        val customerWithStore = AccessScope(
            userId = UserId("customer-1"),
            role = UserRole.CUSTOMER,
            activeStoreId = storeA,
            allowedStoreIds = setOf(storeA),
            generation = gen1
        )
        val customerWithoutAllowed = customerWithStore.copy(allowedStoreIds = emptySet())
        assertFalse(customerWithoutAllowed.acceptsResultFrom(customerWithStore))
        assertTrue(customerWithStore.isStaleFor(customerWithoutAllowed))
    }

    @Test
    fun signOutMarksPreviousScopeAsStale() {
        val customerScope = AccessScope(
            userId = UserId("customer-1"),
            role = UserRole.CUSTOMER,
            activeStoreId = StoreId("store-a"),
            generation = SessionGeneration.INITIAL
        )
        val employeeScope = AccessScope(
            userId = UserId("employee-1"),
            role = UserRole.EMPLOYEE,
            activeStoreId = StoreId("store-a"),
            allowedStoreIds = setOf(StoreId("store-a")),
            generation = SessionGeneration(1L)
        )

        assertTrue(customerScope.isStaleFor(null))
        assertTrue(employeeScope.isStaleFor(null))
    }

    private fun assertUnmodifiable(stores: Set<StoreId>, candidate: StoreId) {
        val mutableView = stores as MutableSet<StoreId>
        assertThrows(UnsupportedOperationException::class.java) { mutableView.add(candidate) }
        assertThrows(UnsupportedOperationException::class.java) { mutableView.clear() }
        val iterator = mutableView.iterator()
        if (iterator.hasNext()) {
            iterator.next()
            assertThrows(UnsupportedOperationException::class.java) { iterator.remove() }
        }
    }
}
