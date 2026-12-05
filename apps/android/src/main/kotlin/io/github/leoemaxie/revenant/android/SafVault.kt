package io.github.leoemaxie.revenant.android

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import io.github.leoemaxie.revenant.core.detect.DetectionPolicy
import io.github.leoemaxie.revenant.core.model.ContentHash
import io.github.leoemaxie.revenant.core.model.ObservedFile
import io.github.leoemaxie.revenant.core.model.VaultPath
import io.github.leoemaxie.revenant.ui.platform.VaultAccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException

/**
 * A vault backed by a folder the user granted through the Storage Access Framework.
 *
 * The framework offers no atomic rename, so [write] truncates and rewrites the file in place.
 * A crash mid write can leave a partial note, which the next scan reports like any other change.
 */
class SafVault(
    private val context: Context,
    private val tree: Uri,
) : VaultAccess {
    private val root: DocumentFile =
        requireNotNull(DocumentFile.fromTreeUri(context, tree)) { "Not a folder tree: $tree" }

    override val id: String = ContentHash.of(tree.toString()).short
    override val label: String = root.name ?: "Notes"

    override suspend fun readAll(policy: DetectionPolicy): List<ObservedFile> =
        withContext(Dispatchers.IO) {
            val files = ArrayList<ObservedFile>()
            walk(root, emptyList(), policy, files)
            files
        }

    override suspend fun write(
        path: VaultPath,
        text: String,
    ) {
        withContext(Dispatchers.IO) {
            val parts = path.value.split('/')
            var folder = root
            for (name in parts.dropLast(1)) {
                folder = folder.findFile(name)?.takeIf { it.isDirectory }
                    ?: requireNotNull(folder.createDirectory(name)) { "Cannot create folder $name" }
            }
            val fileName = parts.last()
            val file =
                folder.findFile(fileName)?.takeIf { it.isFile }
                    ?: requireNotNull(folder.createFile("text/plain", fileName)) { "Cannot create $fileName" }
            val stream =
                context.contentResolver.openOutputStream(file.uri, "wt")
                    ?: throw FileNotFoundException("Cannot open ${file.uri}")
            stream.use { it.write(text.encodeToByteArray()) }
        }
    }

    private fun walk(
        folder: DocumentFile,
        prefix: List<String>,
        policy: DetectionPolicy,
        out: MutableList<ObservedFile>,
    ) {
        for (child in folder.listFiles()) {
            val name = child.name ?: continue
            if (child.isDirectory) {
                if (name !in policy.ignoredDirectories) walk(child, prefix + name, policy, out)
            } else if (child.isFile) {
                val path = VaultPath.of((prefix + name).joinToString("/"))
                if (!policy.watches(path)) continue
                val bytes = context.contentResolver.openInputStream(child.uri)?.use { it.readBytes() } ?: continue
                out += ObservedFile(path, bytes, child.lastModified())
            }
        }
    }
}
