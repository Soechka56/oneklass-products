package ru.oneklass.products.core.common.paging

import java.util.Collections
import java.util.concurrent.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import ru.oneklass.products.core.model.AccessScope

/** Область доступа для курсорной пагинации, различающая гостя, авторизованного пользователя и выход (`null`). */
sealed interface CursorAccess {
    /** Гостевой просмотр без привязки к учётной записи. */
    data object Guest : CursorAccess

    /** Авторизованный пользователь с актуальным снимком [scope]. */
    data class Authenticated(val scope: AccessScope) : CursorAccess

    /** Возвращает `true`, если [other] относится к той же активной области и поколению доступа. */
    fun isCurrentFor(other: CursorAccess?): Boolean = when (this) {
        Guest -> other === Guest
        is Authenticated -> other is Authenticated && !scope.isStaleFor(other.scope)
    }

    /** Извлекает [AccessScope] для репозиториев, принимающих `null` для гостя. */
    fun toAccessScopeOrNull(): AccessScope? = when (this) {
        Guest -> null
        is Authenticated -> scope
    }
}

/** Последовательно загружает страницы одного запроса для гостевой или авторизованной области доступа. */
class AccessCursorPages<Q : Any, T : Any, Id : Any>(
    private val idOf: (T) -> Id,
    private val load: suspend (Q, AccessScope?, String?) -> Result<CursorPage<T>>
) {
    private class Request<Q>(val query: Q, val access: CursorAccess, val cursor: String?)

    private val lock = Any()
    private val mutableState = MutableStateFlow(CursorState<T>())
    private val rows = linkedMapOf<Id, T>()
    private val seen = mutableSetOf<String>()
    private var query: Q? = null
    private var access: CursorAccess? = null
    private var cursor: String? = null
    private var pending: Request<Q>? = null

    /** Только снимки. Изменение запроса или области доступа очищает предыдущий список. */
    val state: StateFlow<CursorState<T>> = mutableState.asStateFlow()

    /** Передай [CursorAccess.Guest] для гостя, [CursorAccess.Authenticated] для пользователя или `null` при сбросе. */
    fun select(query: Q, access: CursorAccess?) {
        synchronized(lock) {
            if (this.query == query && this.access?.isCurrentFor(access) == true) return
            this.query = query.takeIf { access != null }
            this.access = access
            pending = null
            cursor = null
            seen.clear()
            rows.clear()
            mutableState.value = CursorState(hasNext = access != null)
        }
    }

    /** Загружает следующую страницу или повторяет неудавшуюся. Одновременные вызовы не дублируют запрос. */
    suspend fun loadNext() {
        val request = reserve() ?: return
        try {
            val result = load(request.query, request.access.toAccessScopeOrNull(), request.cursor)
            currentCoroutineContext().ensureActive()
            val error = result.exceptionOrNull()
            if (error is CancellationException) throw error
            val updates = result.getOrNull()?.items?.associateBy(idOf)
            synchronized(lock) {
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
        val activeQuery = query
        val activeAccess = access
        val canStart = pending == null && mutableState.value.hasNext
        if (!canStart || activeQuery == null || activeAccess == null) {
            null
        } else {
            val request = Request(activeQuery, activeAccess, cursor)
            pending = request
            mutableState.value = mutableState.value.copy(loading = true, failed = false)
            request
        }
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
