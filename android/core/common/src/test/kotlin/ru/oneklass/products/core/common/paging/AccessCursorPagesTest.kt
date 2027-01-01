package ru.oneklass.products.core.common.paging

import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.SessionGeneration
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.model.UserRole

class AccessCursorPagesTest {
    private val user = AccessScope(
        userId = UserId("customer-1"),
        role = UserRole.CUSTOMER,
        activeStoreId = StoreId("store-1"),
        generation = SessionGeneration.INITIAL
    )

    @Test
    fun `when browsing as guest then pages load sequentially with null access scope`() = runTest {
        val observedScopes = mutableListOf<AccessScope?>()
        val pages = AccessCursorPages<String, Row, String>(Row::id) { query, scope, cursor ->
            assertEquals("milk", query)
            observedScopes += scope
            if (cursor == null) {
                Result.success(CursorPage(listOf(Row("p1")), "c1"))
            } else {
                Result.success(CursorPage(listOf(Row("p2")), null))
            }
        }

        pages.select("milk", CursorAccess.Guest)
        assertTrue(pages.state.value.hasNext)
        pages.loadNext()
        pages.loadNext()

        assertEquals(listOf(null, null), observedScopes)
        assertEquals(listOf(Row("p1"), Row("p2")), pages.state.value.items)
        assertFalse(pages.state.value.hasNext)
    }

    @Test
    fun `when guest signs in during load then late guest response is discarded`() = runTest {
        val guestGate = CompletableDeferred<CursorPage<Row>>()
        val pages = AccessCursorPages<String, Row, String>(Row::id) { _, scope, _ ->
            if (scope == null) {
                Result.success(guestGate.await())
            } else {
                Result.success(CursorPage(listOf(Row("auth-item")), null))
            }
        }

        pages.select("bread", CursorAccess.Guest)
        val guestJob = async(start = CoroutineStart.UNDISPATCHED) { pages.loadNext() }

        pages.select("bread", CursorAccess.Authenticated(user))
        pages.loadNext()
        guestGate.complete(CursorPage(listOf(Row("stale-guest")), "c1"))
        guestJob.await()

        assertEquals(listOf(Row("auth-item")), pages.state.value.items)
        assertFalse(pages.state.value.hasNext)
    }

    @Test
    fun `when signed in user logs out to null then list resets and loadNext is blocked`() = runTest {
        var calls = 0
        val pages = AccessCursorPages<String, Row, String>(Row::id) { _, scope, _ ->
            calls++
            assertNull(scope)
            Result.success(CursorPage(listOf(Row("g1")), "c1"))
        }

        pages.select("bread", CursorAccess.Guest)
        pages.loadNext()
        pages.select("bread", null)
        pages.loadNext()

        assertEquals(1, calls)
        assertEquals(CursorState<Row>(), pages.state.value)
    }

    @Test
    fun `when page fails or cursor loops then rows stay intact and loop stops`() = runTest {
        val cursors = mutableListOf<String?>()
        val pages = AccessCursorPages<String, Row, String>(Row::id) { _, _, cursor ->
            cursors += cursor
            when (cursors.size) {
                1 -> Result.success(CursorPage(listOf(Row("a")), "c1"))
                2 -> Result.failure(IOException("offline"))
                else -> Result.success(CursorPage(listOf(Row("b")), "c1"))
            }
        }

        pages.select("tea", CursorAccess.Guest)
        pages.loadNext()
        pages.loadNext()
        assertTrue(pages.state.value.failed)
        assertEquals(listOf(Row("a")), pages.state.value.items)

        pages.loadNext()
        pages.loadNext()

        assertEquals(listOf(null, "c1", "c1"), cursors)
        assertEquals(listOf(Row("a"), Row("b")), pages.state.value.items)
        assertFalse(pages.state.value.hasNext)
    }

    private data class Row(val id: String)
}
