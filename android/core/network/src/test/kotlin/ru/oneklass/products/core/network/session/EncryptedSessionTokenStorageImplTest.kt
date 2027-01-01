package ru.oneklass.products.core.network.session

import java.io.File
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.network.exception.SaleorResult
import ru.oneklass.products.core.network.model.SaleorAuthTokens
import ru.oneklass.products.core.network.model.SaleorLoginResult
import ru.oneklass.products.core.network.model.SaleorServerUser
import ru.oneklass.products.core.network.model.SaleorVerifyResult
import ru.oneklass.products.core.network.security.AesGcmCryptoBox
import ru.oneklass.products.core.network.security.SecretKeyProvider

class EncryptedSessionTokenStorageImplTest {

    @get:Rule
    val tempFolder: TemporaryFolder = TemporaryFolder()

    @Test
    fun `when tokens are written then file stores ciphertext without plaintext and survives restart`() = runTest {
        val file = File(tempFolder.root, "session.enc")
        val key = generateKey()
        val cryptoBox = AesGcmCryptoBox(SecretKeyProvider { key })
        val writer = EncryptedSessionTokenStorageImpl(storageFile = file, cryptoBox = cryptoBox)
        val tokens = StoredSessionTokens(
            accessToken = "eyJhbGciOiJIUzI1NiJ9.accessSecretPayload.sig1",
            refreshToken = "refresh-secret-token-value-999",
            csrfToken = "csrf-secret-value-555",
            activeStoreId = StoreId("default-channel")
        )

        assertTrue(writer.isPersistent)
        writer.write(tokens)
        assertTrue(file.isFile)

        val rawDiskContent = file.readBytes().decodeToString()
        assertFalse(rawDiskContent.contains(tokens.accessToken))
        assertFalse(rawDiskContent.contains(tokens.refreshToken!!))
        assertFalse(rawDiskContent.contains(tokens.csrfToken!!))
        assertFalse(writer.toString().contains(tokens.accessToken))

        // Имитируем холодный перезапуск процесса новым экземпляром хранилища.
        val reader = EncryptedSessionTokenStorageImpl(storageFile = file, cryptoBox = cryptoBox)
        assertEquals(tokens, reader.read())

        reader.clear()
        assertFalse(file.exists())
        assertNull(reader.read())
    }

    @Test
    fun `when encrypted session file is tampered then storage fails closed and deletes file`() = runTest {
        val file = File(tempFolder.root, "session_tampered.enc")
        val key = generateKey()
        val cryptoBox = AesGcmCryptoBox(SecretKeyProvider { key })
        val storage = EncryptedSessionTokenStorageImpl(storageFile = file, cryptoBox = cryptoBox)

        storage.write(StoredSessionTokens(accessToken = "valid-access", refreshToken = "valid-refresh"))
        val corrupted = file.readBytes().apply { this[lastIndex] = (this[lastIndex].toInt() xor 0xAA).toByte() }
        file.writeBytes(corrupted)

        assertNull(storage.read())
        assertFalse("Corrupted session file must be deleted on fail-closed read", file.exists())
    }

    @Test
    fun `when SessionStore restarts with encrypted storage then session restores cleanly`() = runTest {
        val file = File(tempFolder.root, "session_restart.enc")
        val key = generateKey()
        val cryptoBox = AesGcmCryptoBox(SecretKeyProvider { key })
        val buyer = SaleorServerUser(userId = UserId("VXNlcjox"), isStaff = false, isActive = true)
        val authApi = StubSaleorAuthApi(
            onLogin = { _, _ ->
                SaleorResult.Success(SaleorLoginResult(SaleorAuthTokens("tok-1", "ref-1"), buyer))
            },
            onVerify = { token ->
                assertEquals("tok-1", token)
                SaleorResult.Success(SaleorVerifyResult(isValid = true, user = buyer))
            }
        )

        val firstStore = SessionStoreImpl(
            authApi = authApi,
            tokenHolder = SessionTokenHolder(),
            tokenStorage = EncryptedSessionTokenStorageImpl(file, cryptoBox)
        )
        assertTrue(firstStore.isPersistentStorageEnabled)
        assertTrue(firstStore.login("buyer@example.test", "Pass!1", StoreId("store-1")) is SessionResult.Success)

        val restartedHolder = SessionTokenHolder()
        val restartedStore = SessionStoreImpl(
            authApi = authApi,
            tokenHolder = restartedHolder,
            tokenStorage = EncryptedSessionTokenStorageImpl(file, cryptoBox)
        )
        val restored = (restartedStore.restoreSession() as SessionResult.Success).value!!
        assertEquals(UserId("VXNlcjox"), restored.userId)
        assertEquals(StoreId("store-1"), restored.activeStoreId)
        assertEquals("tok-1", restartedHolder.accessToken())
    }

    private fun generateKey(): SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
}
