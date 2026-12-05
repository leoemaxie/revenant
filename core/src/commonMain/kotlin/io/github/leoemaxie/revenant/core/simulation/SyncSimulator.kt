package io.github.leoemaxie.revenant.core.simulation

import io.github.leoemaxie.revenant.core.model.ObservedFile
import io.github.leoemaxie.revenant.core.model.VaultPath

/**
 * A deterministic model of a naive cloud sync service shared by several devices.
 *
 * The service uses last writer wins without checking versions, which is the behaviour behind most
 * silent overwrite reports: whichever device uploads last replaces the server copy, even when its
 * copy is stale. Downloads keep the uploader's modification time, as Syncthing and `rsync -t` do.
 *
 * The simulator exists to reproduce overwrite stories in tests and in the in app playground. It
 * is not a sync implementation.
 */
class SyncSimulator(
    startMillis: Long = DEFAULT_START_MILLIS,
    private val stepMillis: Long = DEFAULT_STEP_MILLIS,
) {
    private data class StoredFile(
        val text: String,
        val modifiedAtMillis: Long,
        val version: Long,
    )

    /** One device with its own local copy of the vault. */
    inner class Device internal constructor(
        val name: String,
    ) {
        private val files = LinkedHashMap<VaultPath, StoredFile>()
        private val seenVersions = HashMap<VaultPath, Long>()

        /** The local text of [path], or null when the device does not have the file. */
        fun read(path: VaultPath): String? = files[path]?.text

        /** Writes [text] locally, as an editor saving a note would. */
        fun write(
            path: VaultPath,
            text: String,
        ) {
            files[path] = StoredFile(text, tick(), seenVersions[path] ?: 0)
        }

        /** Deletes the local copy of [path]. */
        fun delete(path: VaultPath) {
            files -= path
        }

        /**
         * Uploads every local file that differs from the server copy. Last writer wins: a stale
         * copy replaces a newer server version.
         */
        fun upload() {
            for ((path, local) in files) {
                val remote = server[path]
                if (remote?.text == local.text) continue
                val version = (remote?.version ?: 0) + 1
                server[path] = StoredFile(local.text, local.modifiedAtMillis, version)
                seenVersions[path] = version
            }
        }

        /** Replaces local copies with every server version this device has not seen yet. */
        fun download() {
            for ((path, remote) in server) {
                if ((seenVersions[path] ?: 0) >= remote.version) continue
                files[path] = remote
                seenVersions[path] = remote.version
            }
        }

        /** The device's files as a platform scan would report them. */
        fun observe(): List<ObservedFile> =
            files.map { (path, file) -> ObservedFile(path, file.text.encodeToByteArray(), file.modifiedAtMillis) }
    }

    private val server = LinkedHashMap<VaultPath, StoredFile>()
    private val devices = LinkedHashMap<String, Device>()

    /** The simulated wall clock, in Unix epoch milliseconds. */
    var nowMillis: Long = startMillis
        private set

    /** Returns the device called [name], creating it on first use. */
    fun device(name: String): Device = devices.getOrPut(name) { Device(name) }

    /** Advances the clock by one step and returns the new time. */
    fun tick(): Long {
        nowMillis += stepMillis
        return nowMillis
    }

    companion object {
        /** 2026-11-22 09:00 UTC, so playground timestamps look realistic. */
        const val DEFAULT_START_MILLIS: Long = 1_795_338_000_000L
        const val DEFAULT_STEP_MILLIS: Long = 7 * 60_000L
    }
}
