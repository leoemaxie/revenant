package io.github.leoemaxie.revenant.desktop

import io.github.leoemaxie.revenant.files.AtomicFileWriter
import io.github.leoemaxie.revenant.ui.platform.HistoryProtection
import io.github.leoemaxie.revenant.ui.platform.SealedSnapshotStorage
import io.github.leoemaxie.revenant.ui.platform.SnapshotCipher
import io.github.leoemaxie.revenant.ui.platform.SnapshotStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.StringReader
import java.nio.file.Files
import java.nio.file.Path
import java.security.SecureRandom
import java.util.Base64
import java.util.Properties
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlin.io.path.exists
import kotlin.io.path.readText

/**
 * AES-256-GCM through `javax.crypto`. Every seal uses a fresh 12 byte nonce from [SecureRandom]
 * and a 128 bit tag. AES with 256 bit keys is considered safe against known quantum attacks; keys
 * are never wrapped with RSA or elliptic curve keys. See `docs/adr/0004-encryption-at-rest.md`.
 */
class AesGcmCipher(
    private val key: SecretKey,
    private val random: SecureRandom = SecureRandom(),
) : SnapshotCipher {
    init {
        require(key.encoded.size == KEY_BYTES) { "AES-256 needs a 32 byte key" }
    }

    override fun seal(
        plaintext: ByteArray,
        associatedData: ByteArray,
    ): ByteArray {
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(associatedData)
        return nonce + cipher.doFinal(plaintext)
    }

    override fun open(
        sealed: ByteArray,
        associatedData: ByteArray,
    ): ByteArray {
        require(sealed.size >= NONCE_BYTES + TAG_BITS / Byte.SIZE_BITS) { "Sealed data is too short" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, sealed, 0, NONCE_BYTES))
        cipher.updateAAD(associatedData)
        return cipher.doFinal(sealed, NONCE_BYTES, sealed.size - NONCE_BYTES)
    }

    companion object {
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val KEY_BYTES = 32
        const val NONCE_BYTES = 12
        const val TAG_BITS = 128

        /** A key from raw bytes, for tests and for keys derived elsewhere. */
        fun keyOf(bytes: ByteArray): SecretKey = SecretKeySpec(bytes, "AES")
    }
}

/** Derives an AES-256 key from a passphrase with PBKDF2 and HMAC SHA-256 from the JDK. */
object PassphraseKeys {
    /** The iteration count for new configurations, per the ADR. */
    const val ITERATIONS: Int = 600_000

    /** Length of a new random salt in bytes. */
    const val SALT_BYTES: Int = 16

    /** Derives the key for [passphrase] with [salt] and [iterations]. Clears its copy of the passphrase. */
    fun derive(
        passphrase: CharArray,
        salt: ByteArray,
        iterations: Int,
    ): SecretKey {
        val spec = PBEKeySpec(passphrase, salt, iterations, AesGcmCipher.KEY_BYTES * Byte.SIZE_BITS)
        try {
            val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            return AesGcmCipher.keyOf(bytes)
        } finally {
            spec.clearPassword()
        }
    }
}

/**
 * The saved description of passphrase protection: the salt, the iteration count and a sealed check
 * value that tells a right passphrase from a wrong one. Never the passphrase or the key.
 */
class SealedConfig(
    val salt: ByteArray,
    val iterations: Int,
    val check: ByteArray,
) {
    /** The cipher for [passphrase], or null when the passphrase is wrong. */
    fun unlock(passphrase: CharArray): AesGcmCipher? {
        val cipher = AesGcmCipher(PassphraseKeys.derive(passphrase, salt, iterations))
        val opened = runCatching { cipher.open(check, CHECK_AAD) }.getOrNull() ?: return null
        return if (opened.contentEquals(CHECK_TEXT)) cipher else null
    }

    /** Writes this configuration to [file]. */
    fun write(file: Path) {
        val encoder = Base64.getEncoder()
        val text =
            buildString {
                append("# Revenant history protection. Holds no passphrase and no key.\n")
                append("version=1\n")
                append("salt=").append(encoder.encodeToString(salt)).append('\n')
                append("iterations=").append(iterations).append('\n')
                append("check=").append(encoder.encodeToString(check)).append('\n')
            }
        AtomicFileWriter.writeText(file, text)
    }

    companion object {
        /** File name inside the Revenant home folder. */
        const val FILE_NAME = "sealed.properties"
        private val CHECK_TEXT = "revenant-check".encodeToByteArray()
        private val CHECK_AAD = "revenant-check".encodeToByteArray()

        /** A new configuration for [passphrase], with a fresh salt. Returns it and its cipher. */
        fun create(
            passphrase: CharArray,
            iterations: Int = PassphraseKeys.ITERATIONS,
            random: SecureRandom = SecureRandom(),
        ): Pair<SealedConfig, AesGcmCipher> {
            val salt = ByteArray(PassphraseKeys.SALT_BYTES).also(random::nextBytes)
            val cipher = AesGcmCipher(PassphraseKeys.derive(passphrase, salt, iterations), random)
            return SealedConfig(salt, iterations, cipher.seal(CHECK_TEXT, CHECK_AAD)) to cipher
        }

        /** Reads the configuration in [file], or null when there is none or it is damaged. */
        fun read(file: Path): SealedConfig? {
            if (!file.exists()) return null
            val properties = Properties().apply { load(StringReader(file.readText())) }
            val decoder = Base64.getDecoder()
            return runCatching {
                SealedConfig(
                    salt = decoder.decode(properties.getProperty("salt")),
                    iterations = properties.getProperty("iterations").toInt(),
                    check = decoder.decode(properties.getProperty("check")),
                )
            }.getOrNull()
        }
    }
}

/** Asks the user for passphrases. The desktop app shows Swing dialogs; tests answer directly. */
interface PassphrasePrompt {
    /** Asks for a new passphrase twice. Returns null when the user cancels. */
    fun newPassphrase(): CharArray?
}

/**
 * Desktop history protection with a passphrase, off by default. Turning it on seals every saved
 * value; turning it off writes them back in plain text.
 */
class PassphraseProtection(
    private val home: Path,
    private val plain: SnapshotStorage,
    private val storage: SwitchableSnapshotStorage,
    private val prompt: PassphrasePrompt,
    private val iterations: Int = PassphraseKeys.ITERATIONS,
) : HistoryProtection {
    private val configFile: Path get() = home.resolve(SealedConfig.FILE_NAME)

    override val enabled: Boolean get() = configFile.exists()

    override val explanation: String =
        "Encrypts the history Revenant keeps on this computer with a passphrase. You type it each time " +
            "Revenant starts. If you forget it, the history is reset; your notes are never affected."

    override suspend fun enable(): String {
        if (enabled) return "History is already encrypted."
        val passphrase = prompt.newPassphrase() ?: return "Nothing changed."
        return withContext(Dispatchers.IO) {
            val (config, cipher) = SealedConfig.create(passphrase, iterations)
            passphrase.fill(' ')
            val sealed = SealedSnapshotStorage(plain, cipher)
            sealed.sealAll()
            config.write(configFile)
            storage.inner = sealed
            "History is now encrypted. Revenant will ask for the passphrase when it starts."
        }
    }

    override suspend fun disable(): String {
        val sealed = storage.inner as? SealedSnapshotStorage ?: return "History is not encrypted."
        return withContext(Dispatchers.IO) {
            sealed.unsealAllTo(plain)
            storage.inner = plain
            Files.deleteIfExists(configFile)
            "History is saved without encryption again."
        }
    }
}
