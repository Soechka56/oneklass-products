package ru.oneklass.products.core.common.mvi

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import ru.oneklass.products.core.common.analytics.AnalyticsScreen
import ru.oneklass.products.core.common.analytics.AnalyticsTracker

class MviViewModelTest {
    @Test
    fun `when intent updates state then old snapshot stays unchanged and next subscriber sees latest`() = runTest {
        val model = CounterModel()
        val before = model.state.first()

        model.onIntent(Increment)

        assertEquals(Counter(0), before)
        assertEquals(Counter(1), model.state.value)
        assertEquals(Counter(1), model.state.first())
        assertFalse(model.state is MutableStateFlow<*>)
    }

    @Test
    fun `when writers race then every increment is retained`() = runTest {
        val model = CounterModel()
        val workers = 8
        val increments = 1_000

        coroutineScope {
            repeat(workers) {
                launch(Dispatchers.Default) {
                    repeat(increments) { model.onIntent(Increment) }
                }
            }
        }

        assertEquals(Counter(workers * increments), model.state.value)
    }

    @Test
    fun `when route resubscribes then it receives only unconsumed effects in order`() = runTest {
        val model = CounterModel()

        model.notify(1)
        assertEquals(Notice(1), model.effects.first())
        model.notify(2)
        model.notify(3)

        assertEquals(Notice(2), model.effects.first())
        assertEquals(Notice(3), model.effects.first())
        assertEquals(Counter(0), model.state.value)
    }

    @Test
    fun `when subscriptions restart then only a new model records another opening`() = runTest {
        val openings = mutableListOf<AnalyticsScreen>()
        val tracker = AnalyticsTracker { openings += it }
        val model = CounterModel(tracker)

        model.state.first()
        model.onIntent(Increment)
        model.state.first()

        assertEquals(listOf(AnalyticsScreen("counter")), openings)
        CounterModel(tracker)
        assertEquals(List(2) { AnalyticsScreen("counter") }, openings)
    }

    private data class Counter(val value: Int) : UiState

    private data object Increment : UiIntent

    private data class Notice(val id: Int) : UiEffect

    private class CounterModel(tracker: AnalyticsTracker = AnalyticsTracker {}) :
        MviViewModel<Counter, Increment, Notice>(Counter(0), AnalyticsScreen("counter"), tracker) {
        override fun onIntent(intent: Increment) {
            reduce { it.copy(value = it.value + 1) }
        }

        suspend fun notify(id: Int) = emitEffect(Notice(id))
    }
}
