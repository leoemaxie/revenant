package io.github.leoemaxie.revenant.files

import io.github.leoemaxie.revenant.core.detect.DetectionPolicy
import io.github.leoemaxie.revenant.core.model.ObservedFile
import io.github.leoemaxie.revenant.core.model.UnchangedFile
import io.github.leoemaxie.revenant.core.model.VaultPath
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes

/**
 * The result of one walk of a folder.
 *
 * @property files files that were read.
 * @property unchanged files skipped because their size and modified time match the previous walk.
 */
data class TreeRead(
    val files: List<ObservedFile>,
    val unchanged: List<UnchangedFile>,
)

/**
 * Walks a vault folder and reads the files a policy watches. It remembers the size and modified
 * time of every file it read, so a later walk with `full = false` can skip files that did not
 * change.
 *
 * @param readBytes how a file's content is read; tests inject a counting reader.
 */
class FileTreeReader(
    root: Path,
    private val readBytes: (Path) -> ByteArray = Files::readAllBytes,
) {
    private val root: Path = root.toAbsolutePath().normalize()
    private val known = HashMap<VaultPath, Stamp>()

    private data class Stamp(
        val size: Long,
        val modifiedAtMillis: Long,
    )

    /**
     * Reads every watched file. With [full] false, files whose size and modified time match the
     * previous walk are listed as unchanged without being opened.
     *
     * Returns the complete listing or throws, because a partial listing would make missing files
     * look like they vanished.
     */
    fun read(
        policy: DetectionPolicy,
        full: Boolean = true,
    ): TreeRead {
        val files = ArrayList<ObservedFile>()
        val unchanged = ArrayList<UnchangedFile>()
        val seen = HashSet<VaultPath>()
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
                    val stamp = Stamp(attrs.size(), attrs.lastModifiedTime().toMillis())
                    seen += path
                    if (!full && known[path] == stamp) {
                        unchanged += UnchangedFile(path, stamp.modifiedAtMillis)
                        return FileVisitResult.CONTINUE
                    }
                    try {
                        files += ObservedFile(path, readBytes(file), stamp.modifiedAtMillis)
                        known[path] = stamp
                    } catch (_: NoSuchFileException) {
                        // Deleted while we were walking. The next scan reports it if it stays gone.
                        seen -= path
                    }
                    return FileVisitResult.CONTINUE
                }

                override fun visitFileFailed(
                    file: Path,
                    exc: IOException,
                ): FileVisitResult = if (exc is NoSuchFileException) FileVisitResult.CONTINUE else throw exc
            },
        )
        known.keys.retainAll(seen)
        return TreeRead(files, unchanged)
    }
}
