package io.github.leoemaxie.revenant.desktop

import io.github.leoemaxie.revenant.core.detect.DetectionPolicy
import io.github.leoemaxie.revenant.core.model.ContentHash
import io.github.leoemaxie.revenant.core.model.ObservedFile
import io.github.leoemaxie.revenant.core.model.VaultPath
import io.github.leoemaxie.revenant.ui.platform.VaultAccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes

/** A vault backed by a folder on the local file system. */
class FileVault(
    root: Path,
) : VaultAccess {
    private val root: Path = root.toAbsolutePath().normalize()

    override val id: String = ContentHash.of(this.root.toString()).short
    override val label: String = this.root.fileName?.toString() ?: this.root.toString()

    /** Absolute location of the vault, for display and for remembering the choice. */
    val location: Path get() = root

    override suspend fun readAll(policy: DetectionPolicy): List<ObservedFile> =
        withContext(Dispatchers.IO) {
            val files = ArrayList<ObservedFile>()
            Files.walkFileTree(
                root,
                object : SimpleFileVisitor<Path>() {
                    override fun preVisitDirectory(
                        dir: Path,
                        attrs: BasicFileAttributes,
                    ): FileVisitResult =
                        if (dir != root && dir.fileName.toString() in policy.ignoredDirectories) {
                            FileVisitResult.SKIP_SUBTREE
                        } else {
                            FileVisitResult.CONTINUE
                        }

                    override fun visitFile(
                        file: Path,
                        attrs: BasicFileAttributes,
                    ): FileVisitResult {
                        if (!attrs.isRegularFile) return FileVisitResult.CONTINUE
                        val path = VaultPath.of(root.relativize(file).toString())
                        if (!policy.watches(path)) return FileVisitResult.CONTINUE
                        try {
                            files += ObservedFile(path, Files.readAllBytes(file), attrs.lastModifiedTime().toMillis())
                        } catch (_: NoSuchFileException) {
                            // Deleted while we were walking. The next scan reports it if it stays gone.
                        }
                        return FileVisitResult.CONTINUE
                    }

                    override fun visitFileFailed(
                        file: Path,
                        exc: IOException,
                    ): FileVisitResult = if (exc is NoSuchFileException) FileVisitResult.CONTINUE else throw exc
                },
            )
            files
        }

    override suspend fun write(
        path: VaultPath,
        text: String,
    ) {
        withContext(Dispatchers.IO) {
            val target = root.resolve(path.value).normalize()
            require(target.startsWith(root)) { "Refusing to write outside the vault: $path" }
            Files.createDirectories(target.parent)
            // Write a sibling temporary file first, then move it into place, so a crash never
            // leaves a half written note behind.
            val temporary = Files.createTempFile(target.parent, ".revenant-", ".tmp")
            try {
                Files.writeString(temporary, text)
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } finally {
                Files.deleteIfExists(temporary)
            }
        }
    }
}
