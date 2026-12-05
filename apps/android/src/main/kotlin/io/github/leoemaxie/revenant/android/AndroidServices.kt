package io.github.leoemaxie.revenant.android

import android.content.Context
import android.content.Intent
import android.net.Uri
import io.github.leoemaxie.revenant.ui.platform.PlatformServices
import io.github.leoemaxie.revenant.ui.platform.SnapshotStorage
import io.github.leoemaxie.revenant.ui.platform.VaultAccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Stores snapshots as files in the app's private directory. */
class AppFilesSnapshotStorage(
    private val directory: File,
) : SnapshotStorage {
    override suspend fun load(key: String): String? =
        withContext(Dispatchers.IO) {
            fileFor(key).takeIf { it.exists() }?.readText()
        }

    override suspend fun save(
        key: String,
        snapshot: String,
    ) {
        withContext(Dispatchers.IO) {
            directory.mkdirs()
            val target = fileFor(key)
            val temporary = File(directory, "${target.name}.tmp")
            temporary.writeText(snapshot)
            if (!temporary.renameTo(target)) {
                target.delete()
                check(temporary.renameTo(target)) { "Could not replace ${target.name}" }
            }
        }
    }

    private fun fileFor(key: String): File = File(directory, key.replace(UNSAFE_CHARACTERS, "_") + ".rvn")

    private companion object {
        val UNSAFE_CHARACTERS = Regex("[^A-Za-z0-9._-]")
    }
}

/**
 * Android implementation of the platform services.
 *
 * [chooseFolder] launches the system folder picker and returns the chosen tree, or null if the user
 * cancels. The chosen folder is kept across restarts through a persisted URI permission.
 */
class AndroidServices(
    private val context: Context,
    private val chooseFolder: suspend () -> Uri?,
) : PlatformServices {
    override val platformName: String = "Android ${android.os.Build.VERSION.RELEASE}"
    override val supportsVaults: Boolean = true
    override val storage: SnapshotStorage = AppFilesSnapshotStorage(File(context.filesDir, "revenant"))

    private val preferences = context.getSharedPreferences("revenant", Context.MODE_PRIVATE)

    override suspend fun pickVault(): VaultAccess? {
        val tree = chooseFolder() ?: return null
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        context.contentResolver.takePersistableUriPermission(tree, flags)
        preferences.edit().putString(LAST_VAULT_KEY, tree.toString()).apply()
        return SafVault(context, tree)
    }

    override suspend fun restoreVault(): VaultAccess? {
        val saved = preferences.getString(LAST_VAULT_KEY, null) ?: return null
        val tree = Uri.parse(saved)
        val stillGranted =
            context.contentResolver.persistedUriPermissions.any {
                it.uri == tree && it.isWritePermission
            }
        return if (stillGranted) SafVault(context, tree) else null
    }

    override fun nowMillis(): Long = System.currentTimeMillis()

    private companion object {
        const val LAST_VAULT_KEY = "last-vault"
    }
}
