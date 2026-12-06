package io.github.leoemaxie.revenant.files

import io.github.leoemaxie.revenant.core.model.ObservedFile
import io.github.leoemaxie.revenant.core.model.VaultPath
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import kotlin.io.path.exists
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.listDirectoryEntries

/** Writes, deletes and reads files inside one root folder, never outside it. */
object AtomicFileWriter {
    /**
     * Replaces [target] with [text] encoded as UTF-8. Writes a sibling temporary file first, then
     * moves it into place, so a crash never leaves a half written file behind. Creates folders as
     * needed.
     */
    fun writeText(
        target: Path,
        text: String,
    ) {
        val parent = target.toAbsolutePath().parent
        Files.createDirectories(parent)
        val temporary = Files.createTempFile(parent, ".revenant-", ".tmp")
        try {
            Files.writeString(temporary, text)
            try {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            Files.deleteIfExists(temporary)
        }
    }

    /** [path] resolved inside [root]. Throws when it would leave the root. */
    fun resolveInside(
        root: Path,
        path: VaultPath,
    ): Path {
        val normalRoot = root.toAbsolutePath().normalize()
        val target = normalRoot.resolve(path.value).normalize()
        require(
            target.startsWith(normalRoot) && target != normalRoot,
        ) { "Refusing to touch a file outside the vault: $path" }
        return target
    }

    /** Writes [text] to [path] inside [root]. */
    fun write(
        root: Path,
        path: VaultPath,
        text: String,
    ) {
        writeText(resolveInside(root, path), text)
    }

    /** Deletes [path] inside [root]. Does nothing when it is already gone. */
    fun delete(
        root: Path,
        path: VaultPath,
    ) {
        val target = resolveInside(root, path)
        require(!target.isDirectory()) { "Refusing to delete a folder: $path" }
        Files.deleteIfExists(target)
    }

    /**
     * Reads every regular file directly inside [directory] of [root], ignoring any policy. Returns an
     * empty list when the directory does not exist.
     */
    fun readDirectory(
        root: Path,
        directory: VaultPath,
    ): List<ObservedFile> {
        val folder = resolveInside(root, directory)
        if (!folder.exists() || !folder.isDirectory()) return emptyList()
        return folder
            .listDirectoryEntries()
            .filter { it.isRegularFile() && !it.fileName.toString().startsWith(".revenant-") }
            .sortedBy { it.fileName.toString() }
            .mapNotNull { file ->
                try {
                    val path = VaultPath.of("${directory.value}/${file.fileName}")
                    ObservedFile(path, Files.readAllBytes(file), Files.getLastModifiedTime(file).toMillis())
                } catch (_: java.nio.file.NoSuchFileException) {
                    null
                }
            }
    }
}
