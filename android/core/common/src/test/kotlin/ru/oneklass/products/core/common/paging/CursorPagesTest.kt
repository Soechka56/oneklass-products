package ru.oneklass.products.core.common.paging

import java.io.IOException
import java.util.concurrent.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.SessionGeneration
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.model.UserRole

class CursorPagesTest {
    private val user = AccessScope(
        userId = UserId("customer"),
        role = UserRole.CUSTOMER,
        activeStoreId = StoreId("first"),
        generation = SessionGeneration.INITIAL
    )

    @Test
    fun `when requests overlap then only one page loads and end blocks further requests`() = runTest {
        val gate = CompletableDeferred<CursorPage<Row>>()
        var calls = 0
        val pages = pages { query, scope, cursor ->
            calls++
            assertEquals("bread", query)
            assertEquals(user, scope)
            assertEquals(null, cursor)
            Result.success(gate.await())
        }
        pages.loadNext()
        pages.select("bread", user)

        val first = async(start = CoroutineStart.UNDISPATCHED) { pages.loadNext() }
        assertTrue(pages.state.value.loading)
        pages.loadNext()
        gate.complete(page("a"))
        first.await()
        pages.loadNext()

        assertEquals(1, calls)
        assertEquals(CursorState(items = listOf(Row("a"))), pages.state.value)
    }

    @Test
    fun `when IDs repeat within and across pages then latest values retain first position`() = runTest {
        val pages = pages { _, _, cursor ->
            val rows = if (cursor == null) {
                CursorPage(listOf(Row("a"), Row("b")), "next")
            } else {
                CursorPage(listOf(Row("b", 2), Row("c"), Row("b", 3)), null)
            }
            Result.success(rows)
        }
        pages.select("bread", user)
        pages.loadNext()
        val previous = pages.state.value.items

        pages.select("bread", user.copy())
        pages.loadNext()

        assertEquals(listOf(Row("a"), Row("b")), previous)
        assertEquals(listOf(Row("a"), Row("b", 3), Row("c")), pages.state.value.items)
    }

    @Test
    fun `when cursor sequence loops then stop even for a non adjacent repeat`() = runTest {
        val requests = mutableListOf<String?>()
        val pages = pages { _, _, cursor ->
            requests += cursor
            Result.success(CursorPage(emptyList(), if (cursor == "a") "b" else "a"))
        }
        pages.select("bread", user)

        repeat(5) { pages.loadNext() }

        assertEquals(listOf(null, "a", "b"), requests)
        assertFalse(pages.state.value.hasNext)
    }

    @Test
    fun `when a page fails then keep the previous rows and retry the same cursor`() = runTest {
        val requests = mutableListOf<String?>()
        val pages = pages { _, _, cursor ->
            requests += cursor
            when (requests.size) {
                1 -> Result.success(page("a", "next"))
                2 -> Result.failure(IOException())
                else -> Result.success(page("b"))
            }
        }
        pages.select("bread", user)
        pages.loadNext()

        pages.loadNext()
        assertEquals(CursorState(listOf(Row("a")), hasNext = true, failed = true), pages.state.value)
        pages.loadNext()

        assertEquals(listOf(null, "next", "next"), requests)
        assertEquals(CursorState(listOf(Row("a"), Row("b"))), pages.state.value)
    }

    @Test
    fun `when search changes back then late success cannot replace current results`() = runTest {
        val gate = CompletableDeferred<CursorPage<Row>>()
        var calls = 0
        val pages = pages { _, _, _ ->
            calls++
            Result.success(if (calls == 1) gate.await() else page("current"))
        }
        pages.select("bread", user)
        val old = async(start = CoroutineStart.UNDISPATCHED) { pages.loadNext() }

        pages.select("milk", user)
        pages.select("bread", user)
        pages.loadNext()
        gate.complete(page("obsolete", "wrong"))
        old.await()

        assertEquals(CursorState(listOf(Row("current"))), pages.state.value)
    }

    @Test
    fun `when same account signs back in then old failure cannot release the new request`() = runTest {
        val first = CompletableDeferred<Result<CursorPage<Row>>>()
        val second = CompletableDeferred<Result<CursorPage<Row>>>()
        var calls = 0
        val pages = pages { _, scope, _ ->
            calls++
            if (scope == user) first.await() else second.await()
        }
        pages.select("bread", user)
        val old = async(start = CoroutineStart.UNDISPATCHED) { pages.loadNext() }
        pages.select("bread", null)
        pages.select("bread", user.switchAccount(user.userId, user.role, user.activeStoreId))
        val current = async(start = CoroutineStart.UNDISPATCHED) { pages.loadNext() }

        first.complete(Result.failure(IOException()))
        old.await()
        assertEquals(CursorState<Row>(hasNext = true, loading = true), pages.state.value)
        pages.loadNext()
        second.complete(Result.success(page("new")))
        current.await()

        assertEquals(2, calls)
        assertEquals(CursorState(listOf(Row("new"))), pages.state.value)
    }

    @Test
    fun `when store changes or user logs out then clear the list and cursor immediately`() = runTest {
        val stores = mutableListOf<StoreId?>()
        val pages = pages { _, scope, cursor ->
            stores += scope.activeStoreId
            assertEquals(null, cursor)
            Result.success(page("a", "next"))
        }
        pages.select("bread", user)
        pages.loadNext()

        pages.select("bread", user.switchStore(StoreId("second")))
        assertEquals(CursorState<Row>(hasNext = true), pages.state.value)
        pages.loadNext()
        pages.select("bread", null)
        pages.loadNext()

        assertEquals(listOf(StoreId("first"), StoreId("second")), stores)
        assertEquals(CursorState<Row>(), pages.state.value)
    }

    @Test
    fun `when cancelled then release the slot and never convert cancellation to an error`() = runTest {
        val gate = CompletableDeferred<CursorPage<Row>>()
        var calls = 0
        val pages = pages { _, _, _ ->
            calls++
            when (calls) {
                1 -> Result.success(gate.await())
                2 -> Result.failure(CancellationException())
                else -> Result.success(page("b"))
            }
        }
        pages.select("bread", user)
        val first = async(start = CoroutineStart.UNDISPATCHED) { pages.loadNext() }
        first.cancelAndJoin()
        assertEquals(CursorState<Row>(hasNext = true), pages.state.value)

        val second = async { pages.loadNext() }
        second.join()
        assertTrue(second.isCancelled)
        assertEquals(CursorState<Row>(hasNext = true), pages.state.value)
        pages.loadNext()

        assertEquals(CursorState(listOf(Row("b"))), pages.state.value)
    }

    private data class Row(val id: String, val revision: Int = 1)

    private fun page(id: String, cursor: String? = null) = CursorPage(listOf(Row(id)), cursor)

    private fun pages(load: suspend (String, AccessScope, String?) -> Result<CursorPage<Row>>) =
        CursorPages(Row::id, load)
}
