package ru.oneklass.products.core.database.model

import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId

/** Владелец кэша каталога: гостевой режим или авторизованный пользователь. */
sealed interface CatalogCacheAccount {
    /** Гостевой доступ без привязки к учётной записи пользователя. */
    data object Guest : CatalogCacheAccount

    /** Доступ авторизованного пользователя [userId]. */
    data class Authenticated(val userId: UserId) : CatalogCacheAccount
}

/** Ключ изоляции кэша каталога по аккаунту, точке, каналу, поиску и сортировке. */
data class CatalogCacheScope(
    val account: CatalogCacheAccount,
    val storeId: StoreId?,
    val channelSlug: String,
    val query: String = "",
    val sortKey: String = DEFAULT_SORT_KEY
) {
    init {
        require(channelSlug.isNotBlank()) { "CatalogCacheScope.channelSlug must not be blank" }
        require(sortKey.isNotBlank()) { "CatalogCacheScope.sortKey must not be blank" }
    }

    companion object {
        const val DEFAULT_SORT_KEY: String = "default"
    }
}

internal object CatalogCacheKeyEncoder {
    fun encodeAccount(account: CatalogCacheAccount): String = when (account) {
        CatalogCacheAccount.Guest -> "g"
        is CatalogCacheAccount.Authenticated -> "u:${encodeSegment(account.userId.value)}"
    }

    fun encodeScope(scope: CatalogCacheScope): String {
        val accountPart = encodeAccount(scope.account)
        val storePart = scope.storeId?.let { "s:${encodeSegment(it.value)}" } ?: "n"
        val channelPart = encodeSegment(scope.channelSlug)
        val queryPart = encodeSegment(scope.query)
        val sortPart = encodeSegment(scope.sortKey)
        return "$accountPart|$storePart|$channelPart|$queryPart|$sortPart"
    }

    // Length-prefixed кодирование исключает коллизии, если значения содержат разделители вроде `:` или `|`.
    private fun encodeSegment(value: String): String = "${value.length}:$value"
}
