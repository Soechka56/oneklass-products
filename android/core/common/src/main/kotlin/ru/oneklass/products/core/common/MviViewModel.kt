package ru.oneklass.products.core.common

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update

/** Неизменяемый снимок данных для отрисовки экрана. */
interface UiState

/** Действие пользователя или событие экрана. */
interface UiIntent

/** Одноразовое действие для обработчика в Route. */
interface UiEffect

/** Хранит состояние одного экрана и фиксирует его открытие один раз на экземпляр. */
abstract class MviViewModel<S : UiState, I : UiIntent, E : UiEffect>(
    initialState: S,
    screen: AnalyticsScreen,
    analyticsTracker: AnalyticsTracker
) : ViewModel() {
    private val mutableState = MutableStateFlow(initialState)
    private val pendingEffects = Channel<E>(Channel.BUFFERED)

    /** При подписке сразу отдаёт актуальный снимок. */
    val state: StateFlow<S> = mutableState.asStateFlow()

    /** Очередь для одного Route. При смене подписчика уже полученные эффекты не повторяются. */
    val effects: Flow<E> = pendingEffects.receiveAsFlow()

    init {
        analyticsTracker.opened(screen)
    }

    /** Принимает действия из UI. */
    abstract fun onIntent(intent: I)

    /** Преобразование должно быть чистым, поскольку при гонке update может вызвать его повторно. */
    protected fun reduce(transform: (S) -> S) {
        mutableState.update(transform)
    }

    /** Ждёт свободного места в очереди, если обработчик временно отстаёт. */
    protected suspend fun emitEffect(effect: E) {
        pendingEffects.send(effect)
    }

    override fun onCleared() {
        pendingEffects.cancel()
        super.onCleared()
    }
}
