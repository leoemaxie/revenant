package io.github.leoemaxie.revenant.desktop

import io.github.leoemaxie.revenant.ui.platform.SealedSnapshotException
import io.github.leoemaxie.revenant.ui.platform.SealedSnapshotStorage
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HistoryEncryptionTest {
    private val home: Path = Files.createTempDirectory("revenant-sealed")
    private val cipher = AesGcmCipher(AesGcmCipher.keyOf(ByteArray(32) { it.toByte() }))

    /** Tests derive keys with few iterations; the app uses [PassphraseKeys.ITERATIONS]. */
    private val fastIterations = 1_000

    @AfterTest
    fun cleanUp() {
        home.toFile().deleteRecursively()
    }

    @Test
    fun sealAndOpenRoundTrip() {
        val plain = "revenant-store 2\nnote text 👻\n".encodeToByteArray()
        val sealed = cipher.seal(plain, "store:a".encodeToByteArray())
        assertContentEquals(plain, cipher.open(sealed, "store:a".encodeToByteArray()))
        assertEquals(plain.size + AesGcmCipher.NONCE_BYTES + AesGcmCipher.TAG_BITS / 8, sealed.size)
    }

    @Test
    fun tamperingIsDetected() {
        val sealed = cipher.seal("secret".encodeToByteArray(), "k".encodeToByteArray())
        sealed[sealed.size / 2] = (sealed[sealed.size / 2].toInt() xor 1).toByte()
        assertFailsWith<Exception> { cipher.open(sealed, "k".encodeToByteArray()) }
    }

    @Test
    fun everySealUsesAFreshNonce() {
        val a = cipher.seal("same".encodeToByteArray(), "k".encodeToByteArray())
        val b = cipher.seal("same".encodeToByteArray(), "k".encodeToByteArray())
        assertFalse(
            a.copyOfRange(0, AesGcmCipher.NONCE_BYTES).contentEquals(b.copyOfRange(0, AesGcmCipher.NONCE_BYTES)),
        )
        assertNotEquals(a.toList(), b.toList())
    }

    @Test
    fun aBlobMovedToAnotherKeyFailsToOpen() =
        runBlocking {
            val plain = FileSnapshotStorage(home)
            val sealed = SealedSnapshotStorage(plain, cipher)
            sealed.save("store:a:index", "index a")
            plain.save("store:b:index", assertNotNull(plain.load("store:a:index")))

            assertFailsWith<SealedSnapshotException> { sealed.load("store:b:index") }
            assertEquals("index a", sealed.load("store:a:index"))
        }

    @Test
    fun savedValuesUseTheSealedFormat() =
        runBlocking {
            val plain = FileSnapshotStorage(home)
            SealedSnapshotStorage(plain, cipher).save("k", "hello")

            val stored = assertNotNull(plain.load("k"))
            assertTrue(stored.startsWith("revenant-sealed 1\n"))
            assertFalse("hello" in stored)
            val bytes = Base64.getDecoder().decode(stored.removePrefix("revenant-sealed 1\n").trim())
            assertEquals("hello".length + 28, bytes.size)
        }

    @Test
    fun plainValuesMigrateWhenProtectionIsTurnedOn() =
        runBlocking {
            val plain = FileSnapshotStorage(home)
            plain.save("store:a:index", "plain index")
            plain.save("last-vault", "/notes")
            val sealed = SealedSnapshotStorage(plain, cipher)

            assertEquals("plain index", sealed.load("store:a:index"))
            assertEquals(2, sealed.sealAll())

            assertTrue(SealedSnapshotStorage.isSealed(assertNotNull(plain.load("store:a:index"))))
            assertEquals("plain index", sealed.load("store:a:index"))
            assertEquals(0, sealed.sealAll())
        }

    @Test
    fun theRightPassphraseUnlocksAndTheWrongOneDoesNot() {
        val (config, created) = SealedConfig.create("correct horse".toCharArray(), fastIterations)
        val file = home.resolve(SealedConfig.FILE_NAME)
        config.write(file)
        val loaded = assertNotNull(SealedConfig.read(file))

        val unlocked = assertNotNull(loaded.unlock("correct horse".toCharArray()))
        assertNull(loaded.unlock("wrong horse".toCharArray()))
        val sealed = created.seal("x".encodeToByteArray(), "k".encodeToByteArray())
        assertContentEquals("x".encodeToByteArray(), unlocked.open(sealed, "k".encodeToByteArray()))
        assertFalse("correct horse" in Files.readString(file))
    }

    @Test
    fun turningProtectionOnAndOffKeepsEveryValue() =
        runBlocking {
            val plain = FileSnapshotStorage(home)
            val switchable = SwitchableSnapshotStorage(plain)
            plain.save("store:a:index", "index")
            val prompt =
                object : PassphrasePrompt {
                    override fun newPassphrase() = "correct horse".toCharArray()
                }
            val protection = PassphraseProtection(home, plain, switchable, prompt, fastIterations)

            protection.enable()
            assertTrue(protection.enabled)
            assertTrue(SealedSnapshotStorage.isSealed(assertNotNull(plain.load("store:a:index"))))
            assertEquals("index", switchable.load("store:a:index"))

            protection.disable()
            assertFalse(protection.enabled)
            assertEquals("index", plain.load("store:a:index"))
        }
}
