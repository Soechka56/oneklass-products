package ru.oneklass.products.core.common.mvi

import java.util.concurrent.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.common.analytics.AnalyticsScreen
import ru.oneklass.products.core.common.analytics.AnalyticsTracker

@OptIn(ExperimentalCoroutinesApi::class)
class LatestJobsTest {
    @Test
    fun `when replaced before dispatch then only the latest loader runs`() = runTest {
        withMain {
            val model = SearchModel()
            var started = false
            val old = model.load {
                started = true
                "stale"
            }

            model.load { "fresh" }
            runCurrent()

            assertFalse(started)
            assertTrue(old.isCancelled)
            assertEquals(listOf("fresh"), model.results)
        }
    }

    @Test
    fun `when cancelled load returns late then it cannot overwrite the latest result`() = runTest {
        withMain {
            val model = SearchModel()
            val release = CompletableDeferred<String>()
            val old = model.load { withContext(NonCancellable) { release.await() } }
            runCurrent()

            model.load { "fresh" }
            runCurrent()
            release.complete("stale")
            old.join()

            assertTrue(old.isCancelled)
            assertEquals(listOf("fresh"), model.results)
        }
    }

    @Test
    fun `when old job completes then replacement can still be cancelled by key`() = runTest {
        withMain {
            val model = SearchModel()
            val release = CompletableDeferred<String>()
            val old = model.load { withContext(NonCancellable) { release.await() } }
            runCurrent()
            val current = model.load { awaitCancellation() }
            runCurrent()
            release.complete("old")
            old.join()

            model.stop()
            model.stop()
            runCurrent()

            assertTrue(current.isCancelled)
            assertTrue(model.results.isEmpty())
        }
    }

    @Test
    fun `when one key is cancelled then the other key can still finish`() = runTest {
        withMain {
            val model = SearchModel()
            val release = CompletableDeferred<String>()
            val first = model.load { awaitCancellation() }
            val other = model.load("facets") { release.await() }
            runCurrent()

            model.stop("unknown")
            model.stop()
            release.complete("categories")
            other.join()

            assertTrue(first.isCancelled)
            assertFalse(other.isCancelled)
            assertEquals(listOf("categories"), model.results)
        }
    }

    @Test
    fun `when response is immediate then an identical key can run again`() = runTest {
        withMain(UnconfinedTestDispatcher(testScheduler)) {
            val model = SearchModel()
            val first = model.load { "one" }

            val second = model.load { "two" }

            assertTrue(first.isCompleted)
            assertTrue(second.isCompleted)
            assertEquals(listOf("one", "two"), model.results)
        }
    }

    @Test
    fun `when loader throws cancellation then job keeps its cause and does not publish`() = runTest {
        withMain {
            val model = SearchModel()
            val cause = CancellationException("screen left")
            var completion: Throwable? = null

            val job = model.load { throw cause }
            job.invokeOnCompletion { completion = it }
            job.join()

            assertSame(cause, completion)
            assertTrue(job.isCancelled)
            assertTrue(model.results.isEmpty())
        }
    }

    private suspend fun TestScope.withMain(
        dispatcher: TestDispatcher = StandardTestDispatcher(testScheduler),
        block: suspend () -> Unit
    ) {
        Dispatchers.setMain(dispatcher)
        try {
            block()
        } finally {
            Dispatchers.resetMain()
        }
    }

    private data class Results(val values: List<String> = emptyList()) : UiState

    private class SearchModel :
        MviViewModel<Results, UiIntent, UiEffect>(
            Results(),
            AnalyticsScreen("search"),
            AnalyticsTracker {}
        ) {
        val results get() = state.value.values

        override fun onIntent(intent: UiIntent) = Unit

        fun load(key: String = "query", request: suspend () -> String): Job =
            launchLatest(key, request) { state, value -> Results(state.values + value) }

        fun stop(key: String = "query") = cancel(key)
    }
}
