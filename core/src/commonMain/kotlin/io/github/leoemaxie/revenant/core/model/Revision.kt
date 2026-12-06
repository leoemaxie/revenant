package io.github.leoemaxie.revenant.core.model

import io.github.leoemaxie.revenant.core.hash.Sha256
import kotlin.jvm.JvmInline

/** Lower case hexadecimal SHA-256 digest of a file's exact bytes. */
@JvmInline
value class ContentHash(
    val hex: String,
) {
    init {
        require(hex.length == HEX_LENGTH && hex.all { it in '0'..'9' || it in 'a'..'f' }) {
            "A content hash must be $HEX_LENGTH lower case hex characters"
        }
    }

    /** The first twelve characters, enough to tell revisions apart in a user interface. */
    val short: String get() = hex.take(SHORT_LENGTH)

    override fun toString(): String = hex

    companion object {
        private const val HEX_LENGTH = 64
        private const val SHORT_LENGTH = 12

        /** Hashes [bytes] with SHA-256. */
        fun of(bytes: ByteArray): ContentHash = ContentHash(Sha256.hex(bytes))

        /** Hashes the UTF-8 encoding of [text]. */
        fun of(text: String): ContentHash = of(text.encodeToByteArray())
    }
}

/**
 * One observed state of a file.
 *
 * @property path the file this revision belongs to.
 * @property id stable identifier, unique within the file's history.
 * @property hash digest of [text] encoded as UTF-8.
 * @property text full content of the file at the time it was observed.
 * @property observedAtMillis when Revenant saw this content, in Unix epoch milliseconds.
 * @property modifiedAtMillis the file system modification time reported with the content.
 */
data class Revision(
    val path: VaultPath,
    val id: String,
    val hash: ContentHash,
    val text: String,
    val observedAtMillis: Long,
    val modifiedAtMillis: Long,
) {
    companion object {
        /** Creates a revision and derives its [id] and [hash] from the content and time. */
        fun create(
            path: VaultPath,
            text: String,
            observedAtMillis: Long,
            modifiedAtMillis: Long,
        ): Revision {
            val hash = ContentHash.of(text)
            return Revision(
                path = path,
                id = "$observedAtMillis-${hash.short}",
                hash = hash,
                text = text,
                observedAtMillis = observedAtMillis,
                modifiedAtMillis = modifiedAtMillis,
            )
        }
    }
}

/**
 * Raw input from a platform: the bytes of one file as read during a scan.
 *
 * Platform code produces these; the engine never touches a file system itself.
 */
class ObservedFile(
    val path: VaultPath,
    val bytes: ByteArray,
    val modifiedAtMillis: Long,
)

/**
 * A file the platform did not read because its size and modified time did not change since the
 * previous read. The engine treats it as seen and unchanged.
 */
data class UnchangedFile(
    val path: VaultPath,
    val modifiedAtMillis: Long,
)
