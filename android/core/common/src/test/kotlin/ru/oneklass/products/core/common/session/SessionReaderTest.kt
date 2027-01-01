package ru.oneklass.products.core.common.session

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.SessionGeneration
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.model.UserRole

class SessionReaderTest {
    private val a = StoreId("a")
    private val b = StoreId("b")
    private val initial = AccessScope(UserId("p"), UserRole.EMPLOYEE, a, setOf(a, b), SessionGeneration.INITIAL)
    private val active = MutableStateFlow<AccessScope?>(initial)
    private val reader = object : SessionReader {
        override val access = active.asStateFlow()
    }

    @Test
    fun `when the same account signs back in then previous requests remain stale`() {
        assertTrue(reader.isCurrent(initial.copy()))
        active.value = null
        assertFalse(reader.isCurrent(initial))

        val newSession = initial.switchAccount(initial.userId, initial.role, a, setOf(a, b))
        active.value = newSession

        assertFalse(reader.isCurrent(initial))
        assertTrue(reader.isCurrent(newSession))
    }

    @Test
    fun `when permissions narrow or store changes and returns then prior responses are stale`() {
        active.value = initial.copy(allowedStoreIds = setOf(a))
        assertFalse(reader.isCurrent(initial))

        active.value = initial.switchStore(b).switchStore(a)

        assertFalse(reader.isCurrent(initial))
    }
}
