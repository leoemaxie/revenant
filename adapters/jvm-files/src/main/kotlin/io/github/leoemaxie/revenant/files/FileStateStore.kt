package io.github.leoemaxie.revenant.files

import io.github.leoemaxie.revenant.core.store.SnapshotNames
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.isRegularFile
import kotlin.io.path.readText
import kotlin.streams.asSequence

/**
 * Key value storage in a directory: one file per key, written atomically. Keys map to files with
 * [SnapshotNames], so store blobs of one vault share a sub folder and keys can be listed again.
 * Files written by versions before split storage, which used a lossy name, are still found when
 * loading.
 */
class FileStateStore(
    private val directory: Path,
) {
    /** The value saved under [key], or null. */
    fun load(key: String): String? {
        val file = fileFor(key)
        if (file.exists()) return file.readText()
        val legacy = directory.resolve(SnapshotNames.legacyFileName(key))
        return if (legacy.isRegularFile()) legacy.readText() else null
    }

    /** Saves [value] under [key], replacing any earlier value. */
    fun save(
        key: String,
        value: String,
    ) {
        AtomicFileWriter.writeText(fileFor(key), value)
    }

    /**
     * Removes [key], including a legacy file for it. Does nothing when it is absent. Revenant's keys
     * never differ only by `:` and `_`, so a legacy name cannot belong to another key.
     */
    fun delete(key: String) {
        Files.deleteIfExists(fileFor(key))
        Files.deleteIfExists(directory.resolve(SnapshotNames.legacyFileName(key)))
    }

    /** Every saved key that starts with [prefix], sorted. Legacy files are not listed. */
    fun keys(prefix: String): List<String> {
        if (!directory.exists()) return emptyList()
        return Files.walk(directory, 2).use { stream ->
            stream
                .asSequence()
                .filter { it.isRegularFile() }
                .mapNotNull { file -> SnapshotNames.keyFor(directory.relativize(file).map { it.toString() }) }
                .filter { it.startsWith(prefix) }
                .sorted()
                .toList()
        }
    }

    private fun fileFor(key: String): Path =
        SnapshotNames.pathFor(key).fold(directory) { path, segment -> path.resolve(segment) }
}
