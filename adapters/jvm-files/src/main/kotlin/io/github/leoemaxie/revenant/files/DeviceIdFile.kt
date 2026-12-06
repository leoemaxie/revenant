package io.github.leoemaxie.revenant.files

import io.github.leoemaxie.revenant.core.canary.CanaryFormat
import java.nio.file.Path
import java.security.SecureRandom
import kotlin.io.path.exists
import kotlin.io.path.readText

/** Keeps this install's random device id in a file, creating it on first use. */
object DeviceIdFile {
    private const val BYTES = 8

    /**
     * The id in [file], or a new one of 16 lower case hex characters from [SecureRandom], written
     * there. Never derived from hardware or account data.
     */
    fun loadOrCreate(file: Path): String {
        if (file.exists()) {
            val saved = file.readText().trim()
            if (CanaryFormat.isValidDeviceId(saved)) return saved
        }
        val bytes = ByteArray(BYTES).also(SecureRandom()::nextBytes)
        val id = bytes.joinToString("") { "%02x".format(it) }
        AtomicFileWriter.writeText(file, id + "\n")
        return id
    }
}
