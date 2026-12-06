package io.github.leoemaxie.revenant.android

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import io.github.leoemaxie.revenant.core.detect.DetectionPolicy
import io.github.leoemaxie.revenant.core.model.ContentHash
import io.github.leoemaxie.revenant.core.model.ObservedFile
import io.github.leoemaxie.revenant.core.model.UnchangedFile
import io.github.leoemaxie.revenant.core.model.VaultPath
import io.github.leoemaxie.revenant.ui.platform.ScanInput
import io.github.leoemaxie.revenant.ui.platform.VaultAccess
import io.github.leoemaxie.revenant.ui.platform.controlPath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException
import java.io.IOException

/**
 * A vault backed by a folder the user granted through the Storage Access Framework.
 *
 * Writes are verified but not atomic. The framework offers no atomic rename, and writing a
 * temporary document then renaming it over the note would need a delete first on most providers;
 * for a moment the note would not exist, and a sync tool could upload that deletion to every
 * device. So [write] truncates and rewrites the file in place, reads it back, compares its SHA-256
 * with the intended text, writes once more on a mismatch, and throws if it still differs. The
 * controller then reopens the finding, and the old text is still in the store.
 */
class SafVault(
    private val context: Context,
    private val tree: Uri,
) : VaultAccess {
    private val root: DocumentFile =
        requireNotNull(DocumentFile.fromTreeUri(context, tree)) { "Not a folder tree: $tree" }
    private val stamps = HashMap<VaultPath, Pair<Long, Long>>()

    override val id: String = ContentHash.of(tree.toString()).short
    override val label: String = root.name ?: "Notes"

    override suspend fun read(
        policy: DetectionPolicy,
        full: Boolean,
    ): ScanInput =
        withContext(Dispatchers.IO) {
            val files = ArrayList<ObservedFile>()
            val unchanged = ArrayList<UnchangedFile>()
            val seen = HashSet<VaultPath>()
            walk(root, emptyList(), policy, full, files, unchanged, seen)
            stamps.keys.retainAll(seen)
            ScanInput(files, unchanged)
        }

    override suspend fun write(
        path: VaultPath,
        text: String,
    ) {
        withContext(Dispatchers.IO) {
            val parts = path.value.split('/')
            val folder =
                folderFor(parts.dropLast(1), create = true)
                    ?: throw IOException("Cannot create the folder for $path")
            writeVerified(folder, parts.last(), text, path.value)
        }
    }

    override suspend fun delete(path: VaultPath) {
        withContext(Dispatchers.IO) {
            val parts = path.value.split('/')
            val folder = folderFor(parts.dropLast(1), create = false) ?: return@withContext
            val file = folder.findFile(parts.last())?.takeIf { it.isFile } ?: return@withContext
            if (!file.delete() && file.exists()) throw IOException("Could not delete $path")
            stamps.remove(path)
        }
    }

    override suspend fun readControlFiles(directory: String): List<ObservedFile> =
        withContext(Dispatchers.IO) {
            val base = controlPath(directory)
            val folder = folderFor(base.value.split('/'), create = false) ?: return@withContext emptyList()
            folder
                .listFiles()
                .filter { it.isFile && it.name != null }
                .sortedBy { it.name }
                .mapNotNull { file ->
                    val bytes =
                        context.contentResolver.openInputStream(file.uri)?.use { it.readBytes() }
                            ?: return@mapNotNull null
                    ObservedFile(VaultPath.of("${base.value}/${file.name}"), bytes, file.lastModified())
                }
        }

    override suspend fun writeControlFile(
        directory: String,
        name: String,
        text: String,
    ) {
        withContext(Dispatchers.IO) {
            val path = controlPath(directory, name)
            val folder =
                folderFor(controlPath(directory).value.split('/'), create = true)
                    ?: throw IOException("Cannot create $directory")
            writeVerified(folder, name, text, path.value)
        }
    }

    private fun folderFor(
        names: List<String>,
        create: Boolean,
    ): DocumentFile? {
        var folder = root
        for (name in names) {
            val existing = folder.findFile(name)?.takeIf { it.isDirectory }
            folder = existing ?: if (create) folder.createDirectory(name) ?: return null else return null
        }
        return folder
    }

    private fun writeVerified(
        folder: DocumentFile,
        fileName: String,
        text: String,
        display: String,
    ) {
        val file =
            folder.findFile(fileName)?.takeIf { it.isFile }
                ?: folder.createFile("text/plain", fileName)
                ?: throw IOException("Cannot create $display")
        val bytes = text.encodeToByteArray()
        val expected = ContentHash.of(bytes)
        repeat(WRITE_ATTEMPTS) {
            val stream =
                context.contentResolver.openOutputStream(file.uri, "wt")
                    ?: throw FileNotFoundException("Cannot open $display")
            stream.use { it.write(bytes) }
            val written = context.contentResolver.openInputStream(file.uri)?.use { it.readBytes() }
            if (written != null && ContentHash.of(written) == expected) return
        }
        throw IOException("Writing $display did not stick: the file holds different content after two attempts.")
    }

    private fun walk(
        folder: DocumentFile,
        prefix: List<String>,
        policy: DetectionPolicy,
        full: Boolean,
        out: MutableList<ObservedFile>,
        unchanged: MutableList<UnchangedFile>,
        seen: MutableSet<VaultPath>,
    ) {
        for (child in folder.listFiles()) {
            val name = child.name ?: continue
            if (child.isDirectory) {
                if (name !in policy.ignoredDirectories) walk(child, prefix + name, policy, full, out, unchanged, seen)
            } else if (child.isFile) {
                val path = VaultPath.of((prefix + name).joinToString("/"))
                if (!policy.watches(path)) continue
                val stamp = child.length() to child.lastModified()
                seen += path
                if (!full && stamps[path] == stamp) {
                    unchanged += UnchangedFile(path, stamp.second)
                    continue
                }
                val bytes = context.contentResolver.openInputStream(child.uri)?.use { it.readBytes() }
                if (bytes == null) {
                    seen -= path
                    continue
                }
                out += ObservedFile(path, bytes, stamp.second)
                stamps[path] = stamp
            }
        }
    }

    private companion object {
        const val WRITE_ATTEMPTS = 2
    }
}
