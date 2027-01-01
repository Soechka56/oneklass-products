package ru.oneklass.products.core.common.paging

import java.util.Collections
import java.util.concurrent.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import ru.oneklass.products.core.model.AccessScope

/** Порция данных из репозитория. Отсутствие следующего курсора означает конец списка. */
data class CursorPage<T>(val items: List<T>, val nextCursor: String?)

/** Состояние списка. При ошибке догрузки уже полученные строки остаются на экране. */
data class CursorState<T>(
    val items: List<T> = emptyList(),
    val hasNext: Boolean = false,
    val loading: Boolean = false,
    val failed: Boolean = false
)

/** Последовательно загружает страницы одного запроса в одной области доступа. */
class CursorPages<Q : Any, T : Any, Id : Any>(
    private val idOf: (T) -> Id,
    private val load: suspend (Q, AccessScope, String?) -> Result<CursorPage<T>>
) {
    private class Request<Q>(val query: Q, val scope: AccessScope, val cursor: String?)

    private val lock = Any()
    private val mutableState = MutableStateFlow(CursorState<T>())
    private val rows = linkedMapOf<Id, T>()
    private val seen = mutableSetOf<String>()
    private var query: Q? = null
    private var scope: AccessScope? = null
    private var cursor: String? = null
    private var pending: Request<Q>? = null

    /** Только снимки. Изменение запроса или сессии очищает предыдущий список. */
    val state: StateFlow<CursorState<T>> = mutableState.asStateFlow()

    /** Передай null при выходе. Повторный выбор того же запроса в той же сессии сохраняет прогресс. */
    fun select(query: Q, scope: AccessScope?) {
        synchronized(lock) {
            if (this.query == query && this.scope?.isStaleFor(scope) == false) return
            this.query = query.takeIf { scope != null }
            this.scope = scope
            pending = null
            cursor = null
            seen.clear()
            rows.clear()
            mutableState.value = CursorState(hasNext = scope != null)
        }
    }

    /** Загружает следующую страницу или повторяет неудавшуюся. Одновременные вызовы не дублируют запрос. */
    suspend fun loadNext() {
        val request = reserve() ?: return
        try {
            val result = load(request.query, request.scope, request.cursor)
            currentCoroutineContext().ensureActive()
            val error = result.exceptionOrNull()
            if (error is CancellationException) throw error
            val updates = result.getOrNull()?.items?.associateBy(idOf)
            synchronized(lock) {
                // Проверяем экземпляр запроса даже при возврате к тому же поиску A → B → A.
                if (pending !== request) return
                pending = null
                if (updates == null) {
                    mutableState.value = mutableState.value.copy(loading = false, failed = true)
                } else {
                    append(updates, result.getOrThrow().nextCursor)
                }
            }
        } finally {
            synchronized(lock) {
                if (pending === request) {
                    pending = null
                    mutableState.value = mutableState.value.copy(loading = false)
                }
            }
        }
    }

    private fun reserve(): Request<Q>? = synchronized(lock) {
        if (pending != null || !mutableState.value.hasNext) return null
        val request = Request(query ?: return null, scope ?: return null, cursor)
        pending = request
        mutableState.value = mutableState.value.copy(loading = true, failed = false)
        request
    }

    private fun append(updates: Map<Id, T>, next: String?) {
        rows.putAll(updates)
        cursor = next
        mutableState.value = CursorState(
            items = Collections.unmodifiableList(rows.values.toList()),
            hasNext = next != null && seen.add(next)
        )
    }
}
