package io.github.leoemaxie.revenant.ui.platform

/**
 * Authenticated encryption supplied by the platform. Revenant never implements cryptography in
 * shared code; this interface only frames what the platform does. See
 * `docs/adr/0004-encryption-at-rest.md`.
 */
interface SnapshotCipher {
    /**
     * Encrypts [plaintext] with a fresh random nonce and binds [associatedData] to it.
     * Returns `nonce || ciphertext || tag`.
     */
    fun seal(
        plaintext: ByteArray,
        associatedData: ByteArray,
    ): ByteArray

    /**
     * Reverses [seal].
     *
     * @throws Exception when the data was changed, the associated data differs or the key is wrong.
     */
    fun open(
        sealed: ByteArray,
        associatedData: ByteArray,
    ): ByteArray
}

/** Thrown when a sealed snapshot cannot be opened. */
class SealedSnapshotException(
    message: String,
    cause: Throwable? = null,
) : IllegalStateException(message, cause)

/**
 * Encrypts every value before it reaches [inner] storage.
 *
 * Format: `revenant-sealed 1\n` followed by Base64 of `nonce || ciphertext || tag`. The storage key
 * is the associated data, so a blob moved to another key fails to open. A value without the header
 * is plain text saved before encryption was turned on; it is returned as is and sealed on its next
 * save, or by [sealAll].
 */
class SealedSnapshotStorage(
    private val inner: SnapshotStorage,
    private val cipher: SnapshotCipher,
) : SnapshotStorage {
    override suspend fun load(key: String): String? {
        val stored = inner.load(key) ?: return null
        if (!stored.startsWith(HEADER_LINE)) return stored
        val bytes =
            Base64Text.decode(stored.removePrefix(HEADER_LINE).trim())
                ?: throw SealedSnapshotException("The saved data for $key is damaged.")
        val plain =
            try {
                cipher.open(bytes, key.encodeToByteArray())
            } catch (
                @Suppress("TooGenericExceptionCaught") error: Exception,
            ) {
                throw SealedSnapshotException("The saved data for $key could not be decrypted.", error)
            }
        return plain.decodeToString()
    }

    override suspend fun save(
        key: String,
        snapshot: String,
    ) {
        val sealed = cipher.seal(snapshot.encodeToByteArray(), key.encodeToByteArray())
        inner.save(key, HEADER_LINE + Base64Text.encode(sealed) + "\n")
    }

    override suspend fun delete(key: String) = inner.delete(key)

    override suspend fun keys(prefix: String): List<String> = inner.keys(prefix)

    /** Seals every value that is still plain text. Returns how many were sealed. */
    suspend fun sealAll(): Int {
        var sealed = 0
        for (key in inner.keys("")) {
            val stored = inner.load(key) ?: continue
            if (stored.startsWith(HEADER_LINE)) continue
            save(key, stored)
            sealed++
        }
        return sealed
    }

    /** Opens every sealed value and saves it in plain text to [target]. Returns how many were copied. */
    suspend fun unsealAllTo(target: SnapshotStorage): Int {
        var copied = 0
        for (key in inner.keys("")) {
            val value = load(key) ?: continue
            target.save(key, value)
            copied++
        }
        return copied
    }

    companion object {
        const val HEADER: String = "revenant-sealed 1"
        private const val HEADER_LINE = "$HEADER\n"

        /** True when [stored] is a sealed value. */
        fun isSealed(stored: String): Boolean = stored.startsWith(HEADER_LINE)
    }
}

/** Standard Base64 with padding, written here so `ui` needs no dependency for it. */
internal object Base64Text {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
    private const val PAD = '='

    fun encode(bytes: ByteArray): String =
        buildString((bytes.size + 2) / 3 * 4) {
            var index = 0
            while (index < bytes.size) {
                val b0 = bytes[index].toInt() and 0xFF
                val b1 = if (index + 1 < bytes.size) bytes[index + 1].toInt() and 0xFF else -1
                val b2 = if (index + 2 < bytes.size) bytes[index + 2].toInt() and 0xFF else -1
                append(ALPHABET[b0 shr 2])
                append(ALPHABET[((b0 and 0x03) shl 4) or (if (b1 < 0) 0 else b1 shr 4)])
                append(if (b1 < 0) PAD else ALPHABET[((b1 and 0x0F) shl 2) or (if (b2 < 0) 0 else b2 shr 6)])
                append(if (b2 < 0) PAD else ALPHABET[b2 and 0x3F])
                index += 3
            }
        }

    /** Decodes [text], ignoring whitespace. Returns null when it is not valid Base64. */
    fun decode(text: String): ByteArray? {
        val clean = text.filterNot { it.isWhitespace() }
        if (clean.length % 4 != 0) return null
        val out = ArrayList<Byte>(clean.length / 4 * 3)
        var index = 0
        while (index < clean.length) {
            val c0 = ALPHABET.indexOf(clean[index])
            val c1 = ALPHABET.indexOf(clean[index + 1])
            val p2 = clean[index + 2] == PAD
            val p3 = clean[index + 3] == PAD
            val c2 = if (p2) 0 else ALPHABET.indexOf(clean[index + 2])
            val c3 = if (p3) 0 else ALPHABET.indexOf(clean[index + 3])
            if (c0 < 0 || c1 < 0 || c2 < 0 || c3 < 0 || (p2 && !p3)) return null
            if ((p2 || p3) && index + 4 != clean.length) return null
            out += ((c0 shl 2) or (c1 shr 4)).toByte()
            if (!p2) out += (((c1 and 0x0F) shl 4) or (c2 shr 2)).toByte()
            if (!p3) out += (((c2 and 0x03) shl 6) or c3).toByte()
            index += 4
        }
        return out.toByteArray()
    }
}
