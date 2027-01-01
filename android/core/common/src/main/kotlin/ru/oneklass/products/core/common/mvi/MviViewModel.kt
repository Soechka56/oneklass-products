package ru.oneklass.products.core.common.mvi

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import ru.oneklass.products.core.common.analytics.AnalyticsScreen
import ru.oneklass.products.core.common.analytics.AnalyticsTracker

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
    private val activeJobs = mutableMapOf<Any, Job>()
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

    /**
     * Заменяет задачу с тем же ключом. Загрузка только возвращает данные, состояние меняет [applyResult].
     * Ожидаемые ошибки передавай как результат. Отмена распространяется без преобразования в ошибку UI.
     */
    protected fun <T> launchLatest(key: Any, load: suspend () -> T, applyResult: (S, T) -> S): Job {
        // При немедленном ответе задача должна уже находиться в реестре до вызова load.
        val next = viewModelScope.launch(start = CoroutineStart.LAZY) {
            val result = load()
            val current = coroutineContext.job
            synchronized(activeJobs) {
                if (activeJobs[key] === current && current.isActive) {
                    reduce { applyResult(it, result) }
                }
            }
        }
        val previous = synchronized(activeJobs) { activeJobs.put(key, next) }
        next.invokeOnCompletion {
            synchronized(activeJobs) {
                if (activeJobs[key] === next) activeJobs.remove(key)
            }
        }
        previous?.cancel()
        next.start()
        return next
    }

    /** Отменяет только текущую задачу с заданным ключом. Повторный вызов безопасен. */
    protected fun cancel(key: Any) {
        val current = synchronized(activeJobs) { activeJobs.remove(key) }
        current?.cancel()
    }

    override fun onCleared() {
        pendingEffects.cancel()
        super.onCleared()
    }
}
