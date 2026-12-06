package io.github.leoemaxie.revenant.android

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import io.github.leoemaxie.revenant.core.store.SnapshotNames
import io.github.leoemaxie.revenant.ui.platform.SnapshotCipher
import io.github.leoemaxie.revenant.ui.platform.SnapshotStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Stores snapshots as files in the app's private directory, one file per key, with one sub folder
 * per vault for store blobs. Files written before split storage are still found when loading.
 */
class AppFilesSnapshotStorage(
    private val directory: File,
) : SnapshotStorage {
    override suspend fun load(key: String): String? =
        withContext(Dispatchers.IO) {
            val file = fileFor(key)
            when {
                file.exists() -> file.readText()
                legacyFile(key).isFile -> legacyFile(key).readText()
                else -> null
            }
        }

    override suspend fun save(
        key: String,
        snapshot: String,
    ) {
        withContext(Dispatchers.IO) {
            val target = fileFor(key)
            target.parentFile?.mkdirs()
            val temporary = File(target.parentFile, "${target.name}.tmp")
            temporary.writeText(snapshot)
            if (!temporary.renameTo(target)) {
                target.delete()
                check(temporary.renameTo(target)) { "Could not replace ${target.name}" }
            }
        }
    }

    override suspend fun delete(key: String) {
        withContext(Dispatchers.IO) {
            fileFor(key).delete()
            legacyFile(key).delete()
        }
    }

    override suspend fun keys(prefix: String): List<String> =
        withContext(Dispatchers.IO) {
            if (!directory.exists()) return@withContext emptyList()
            directory
                .walkTopDown()
                .maxDepth(2)
                .filter { it.isFile }
                .mapNotNull { file ->
                    SnapshotNames.keyFor(file.relativeTo(directory).invariantSeparatorsPath.split('/'))
                }
                .filter { it.startsWith(prefix) }
                .sorted()
                .toList()
        }

    private fun fileFor(key: String): File =
        SnapshotNames.pathFor(key).fold(directory) { parent, segment -> File(parent, segment) }

    private fun legacyFile(key: String): File = File(directory, SnapshotNames.legacyFileName(key))
}

/**
 * AES-256-GCM with a non exportable key held in Android Keystore. The keystore makes a fresh random
 * nonce for every encryption, which is stored in front of the ciphertext. See
 * `docs/adr/0004-encryption-at-rest.md`.
 */
class KeystoreCipher private constructor(
    private val key: SecretKey,
) : SnapshotCipher {
    override fun seal(
        plaintext: ByteArray,
        associatedData: ByteArray,
    ): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD(associatedData)
        val sealed = cipher.doFinal(plaintext)
        val nonce = cipher.iv
        check(nonce.size == NONCE_BYTES) { "Unexpected nonce length ${nonce.size}" }
        return nonce + sealed
    }

    override fun open(
        sealed: ByteArray,
        associatedData: ByteArray,
    ): ByteArray {
        require(sealed.size > NONCE_BYTES) { "Sealed data is too short" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, sealed, 0, NONCE_BYTES))
        cipher.updateAAD(associatedData)
        return cipher.doFinal(sealed, NONCE_BYTES, sealed.size - NONCE_BYTES)
    }

    companion object {
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val PROVIDER = "AndroidKeyStore"
        private const val ALIAS = "revenant-history"
        private const val NONCE_BYTES = 12
        private const val TAG_BITS = 128
        private const val KEY_BITS = 256

        /** The cipher with this install's key, creating the key on first use. */
        fun getOrCreate(): KeystoreCipher {
            val store = KeyStore.getInstance(PROVIDER).apply { load(null) }
            val existing = store.getKey(ALIAS, null) as? SecretKey
            val key =
                existing ?: KeyGenerator
                    .getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
                    .apply {
                        init(
                            KeyGenParameterSpec
                                .Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                                .setKeySize(KEY_BITS)
                                .build(),
                        )
                    }.generateKey()
            return KeystoreCipher(key)
        }
    }
}
