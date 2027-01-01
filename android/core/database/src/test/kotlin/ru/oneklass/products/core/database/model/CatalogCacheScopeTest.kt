package ru.oneklass.products.core.database.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId

class CatalogCacheScopeTest {
    @Test
    fun `when channel slug or sort key is blank then scope construction fails`() {
        assertThrows(IllegalArgumentException::class.java) {
            CatalogCacheScope(
                account = CatalogCacheAccount.Guest,
                storeId = null,
                channelSlug = "   "
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            CatalogCacheScope(
                account = CatalogCacheAccount.Guest,
                storeId = null,
                channelSlug = "default-channel",
                sortKey = ""
            )
        }
    }

    @Test
    fun `when comparing guest and authenticated accounts then account and scope keys never collide`() {
        val guest = CatalogCacheAccount.Guest
        val userNamedG = CatalogCacheAccount.Authenticated(UserId("g"))
        val userNamedGuest = CatalogCacheAccount.Authenticated(UserId("guest"))
        val user1 = CatalogCacheAccount.Authenticated(UserId("user-1"))
        val user2 = CatalogCacheAccount.Authenticated(UserId("user-2"))

        val accountKeys = listOf(guest, userNamedG, userNamedGuest, user1, user2)
            .map { CatalogCacheKeyEncoder.encodeAccount(it) }
        assertEquals(5, accountKeys.toSet().size)

        val scopeKeys = listOf(guest, userNamedG, userNamedGuest, user1, user2).map { account ->
            CatalogCacheKeyEncoder.encodeScope(
                CatalogCacheScope(
                    account = account,
                    storeId = StoreId("store-1"),
                    channelSlug = "default-channel"
                )
            )
        }
        assertEquals(5, scopeKeys.toSet().size)
    }

    @Test
    fun `when any scope dimension differs then encoded scope keys are distinct`() {
        val base = CatalogCacheScope(
            account = CatalogCacheAccount.Authenticated(UserId("u1")),
            storeId = StoreId("s1"),
            channelSlug = "default-channel",
            query = "apple",
            sortKey = "price_asc"
        )
        val variants = listOf(
            base,
            base.copy(account = CatalogCacheAccount.Guest),
            base.copy(account = CatalogCacheAccount.Authenticated(UserId("u2"))),
            base.copy(storeId = null),
            base.copy(storeId = StoreId("s2")),
            base.copy(storeId = StoreId("n")),
            base.copy(channelSlug = "channel-pln"),
            base.copy(query = "juice"),
            base.copy(query = ""),
            base.copy(sortKey = "name_desc")
        )

        val keys = variants.map { CatalogCacheKeyEncoder.encodeScope(it) }
        assertEquals(variants.size, keys.toSet().size)
    }

    @Test
    fun `when scope values contain delimiters like colon pipe or slash then encoded keys never collide`() {
        val first = CatalogCacheScope(
            account = CatalogCacheAccount.Authenticated(UserId("a|b")),
            storeId = StoreId("c:d/e"),
            channelSlug = "ch|1",
            query = "q:2/3",
            sortKey = "s|4"
        )
        val shiftedChannelQuery = CatalogCacheScope(
            account = CatalogCacheAccount.Authenticated(UserId("a|b")),
            storeId = StoreId("c:d/e"),
            channelSlug = "ch",
            query = "1|q:2/3",
            sortKey = "s|4"
        )
        val shiftedAccountStore = CatalogCacheScope(
            account = CatalogCacheAccount.Authenticated(UserId("a")),
            storeId = StoreId("b|c:d/e"),
            channelSlug = "ch|1",
            query = "q:2/3",
            sortKey = "s|4"
        )
        val spoofedEncoding = CatalogCacheScope(
            account = CatalogCacheAccount.Authenticated(UserId("u:1:a|s:1:b")),
            storeId = null,
            channelSlug = "ch",
            query = "",
            sortKey = "default"
        )
        val normalEncoding = CatalogCacheScope(
            account = CatalogCacheAccount.Authenticated(UserId("a")),
            storeId = StoreId("b"),
            channelSlug = "ch",
            query = "",
            sortKey = "default"
        )

        assertNotEquals(
            CatalogCacheKeyEncoder.encodeScope(first),
            CatalogCacheKeyEncoder.encodeScope(shiftedChannelQuery)
        )
        assertNotEquals(
            CatalogCacheKeyEncoder.encodeScope(first),
            CatalogCacheKeyEncoder.encodeScope(shiftedAccountStore)
        )
        assertNotEquals(
            CatalogCacheKeyEncoder.encodeScope(spoofedEncoding),
            CatalogCacheKeyEncoder.encodeScope(normalEncoding)
        )
    }

    @Test
    fun `when encoding equal scopes then keys are deterministic`() {
        val scopeA = CatalogCacheScope(
            account = CatalogCacheAccount.Authenticated(UserId("user-42")),
            storeId = StoreId("store-7"),
            channelSlug = "default-channel",
            query = "apple juice",
            sortKey = "price_asc"
        )
        val scopeB = CatalogCacheScope(
            account = CatalogCacheAccount.Authenticated(UserId("user-42")),
            storeId = StoreId("store-7"),
            channelSlug = "default-channel",
            query = "apple juice",
            sortKey = "price_asc"
        )

        assertEquals(
            CatalogCacheKeyEncoder.encodeScope(scopeA),
            CatalogCacheKeyEncoder.encodeScope(scopeB)
        )
    }
}
