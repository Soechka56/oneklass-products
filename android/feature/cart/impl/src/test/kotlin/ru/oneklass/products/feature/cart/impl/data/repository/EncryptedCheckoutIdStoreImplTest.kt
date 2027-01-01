package ru.oneklass.products.feature.cart.impl.data.repository

import java.io.File
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.network.security.AesGcmCryptoBox
import ru.oneklass.products.core.network.security.SecretKeyProvider
import ru.oneklass.products.feature.cart.api.domain.model.CartScopeKey

class EncryptedCheckoutIdStoreImplTest {

    @get:Rule
    val tempFolder: TemporaryFolder = TemporaryFolder()

    @Test
    fun `when checkoutIds persist across restart then disk contains no plaintext and scopes stay isolated`() = runTest {
        val file = File(tempFolder.root, "checkouts.enc")
        val key = generateKey()
        val cryptoBox = AesGcmCryptoBox(SecretKeyProvider { key })
        val scopeA = CartScopeKey(UserId("buyer-a"), StoreId("store-1"), "default-channel")
        val scopeB = CartScopeKey(UserId("buyer-b"), StoreId("store-2"), "channel-pln")
        val secretA = "Q2hlY2tvdXQ6c2VjcmV0LWEtMTIzNDU="
        val secretB = "Q2hlY2tvdXQ6c2VjcmV0LWItNjc4OTA="

        val writer = EncryptedCheckoutIdStoreImpl(storageFile = file, cryptoBox = cryptoBox)
        writer.write(scopeA, secretA)
        writer.write(scopeB, secretB)

        val rawDisk = file.readBytes().decodeToString()
        assertFalse(rawDisk.contains(secretA))
        assertFalse(rawDisk.contains(secretB))
        assertFalse(writer.toString().contains(secretA))

        val restarted = EncryptedCheckoutIdStoreImpl(storageFile = file, cryptoBox = cryptoBox)
        assertEquals(secretA, restarted.read(scopeA))
        assertEquals(secretB, restarted.read(scopeB))

        restarted.clearUser(UserId("buyer-a"))
        assertNull(restarted.read(scopeA))
        assertEquals(secretB, restarted.read(scopeB))

        restarted.clearAll()
        assertFalse(file.exists())
        assertNull(restarted.read(scopeB))
    }

    @Test
    fun `when encrypted checkoutId file is corrupted then store fails closed and deletes file`() = runTest {
        val file = File(tempFolder.root, "checkouts_bad.enc")
        val key = generateKey()
        val cryptoBox = AesGcmCryptoBox(SecretKeyProvider { key })
        val scope = CartScopeKey(UserId("buyer-a"), StoreId("store-1"), "default-channel")
        val store = EncryptedCheckoutIdStoreImpl(storageFile = file, cryptoBox = cryptoBox)

        store.write(scope, "Q2hlY2tvdXQ6MQ==")
        val tampered = file.readBytes().apply { this[lastIndex] = (this[lastIndex].toInt() xor 0x55).toByte() }
        file.writeBytes(tampered)

        assertNull(store.read(scope))
        assertFalse(file.exists())
    }

    private fun generateKey(): SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
}
