package io.github.leoemaxie.revenant.core.store

/**
 * Maps storage keys to relative file paths and back, so key value storage can live in plain files.
 *
 * Keys of the form `store:<vaultId>:<rest>` go into one directory per vault, `store-<vaultId>`;
 * every other key is a file at the top level. Characters outside `A-Z a-z 0-9 . _ -` are written
 * as `%XX` bytes of their UTF-8 encoding, so the mapping can be reversed to list keys.
 */
object SnapshotNames {
    /** Extension of every snapshot file. */
    const val EXTENSION: String = ".rvn"

    private const val STORE_PREFIX = "store:"
    private const val VAULT_DIRECTORY_PREFIX = "store-"
    private const val HEX = "0123456789ABCDEF"
    private val LEGACY_UNSAFE = Regex("[^A-Za-z0-9._-]")

    /** The relative path, as segments, of the file holding [key]. */
    fun pathFor(key: String): List<String> {
        require(key.isNotEmpty()) { "A storage key must not be empty" }
        if (key.startsWith(STORE_PREFIX)) {
            val rest = key.removePrefix(STORE_PREFIX)
            val separator = rest.indexOf(':')
            if (separator > 0 && separator < rest.lastIndex) {
                val vault = rest.substring(0, separator)
                val name = rest.substring(separator + 1)
                return listOf(VAULT_DIRECTORY_PREFIX + encode(vault), encode(name) + EXTENSION)
            }
        }
        return listOf(encode(key) + EXTENSION)
    }

    /** The key stored in the file at [segments], or null when the file is not a snapshot. */
    fun keyFor(segments: List<String>): String? {
        val fileName = segments.lastOrNull()?.takeIf { it.endsWith(EXTENSION) } ?: return null
        val name = decode(fileName.removeSuffix(EXTENSION)) ?: return null
        return when (segments.size) {
            1 -> {
                name
            }

            2 -> {
                val directory = segments[0].takeIf { it.startsWith(VAULT_DIRECTORY_PREFIX) } ?: return null
                val vault = decode(directory.removePrefix(VAULT_DIRECTORY_PREFIX)) ?: return null
                "$STORE_PREFIX$vault:$name"
            }

            else -> {
                null
            }
        }
    }

    /**
     * The file name versions before split storage used for [key]. Unsafe characters became `_`,
     * which cannot be reversed, so it is only used to find old files when loading.
     */
    fun legacyFileName(key: String): String = key.replace(LEGACY_UNSAFE, "_") + EXTENSION

    private fun encode(value: String): String =
        buildString {
            for (byte in value.encodeToByteArray()) {
                val char = (byte.toInt() and 0xFF).toChar()
                if (char.isSafe()) {
                    append(char)
                } else {
                    val unsigned = byte.toInt() and 0xFF
                    append('%').append(HEX[unsigned shr 4]).append(HEX[unsigned and 0x0F])
                }
            }
        }

    private fun decode(value: String): String? {
        val bytes = ArrayList<Byte>()
        var index = 0
        while (index < value.length) {
            val char = value[index]
            if (char == '%') {
                if (index + 2 > value.lastIndex) return null
                val high = HEX.indexOf(value[index + 1].uppercaseChar())
                val low = HEX.indexOf(value[index + 2].uppercaseChar())
                if (high < 0 || low < 0) return null
                bytes += ((high shl 4) or low).toByte()
                index += 3
            } else {
                if (!char.isSafe()) return null
                bytes += char.code.toByte()
                index++
            }
        }
        return try {
            bytes.toByteArray().decodeToString(throwOnInvalidSequence = true)
        } catch (_: CharacterCodingException) {
            null
        }
    }

    private fun Char.isSafe(): Boolean = this in 'A'..'Z' || this in 'a'..'z' || this in '0'..'9' || this in "._-"
}
