package io.github.leoemaxie.revenant.web

import io.github.leoemaxie.revenant.ui.platform.PlatformServices
import io.github.leoemaxie.revenant.ui.platform.SnapshotStorage
import io.github.leoemaxie.revenant.ui.platform.VaultAccess
import kotlin.js.Date

/** Keeps snapshots in memory for the page's lifetime. The web build has no vault, so nothing needs to persist. */
class MemorySnapshotStorage : SnapshotStorage {
    private val snapshots = HashMap<String, String>()

    override suspend fun load(key: String): String? = snapshots[key]

    override suspend fun save(
        key: String,
        snapshot: String,
    ) {
        snapshots[key] = snapshot
    }
}

/** Browser implementation of the platform services. */
class WebServices : PlatformServices {
    override val platformName: String = "the web"
    override val supportsVaults: Boolean = false
    override val storage: SnapshotStorage = MemorySnapshotStorage()

    override suspend fun pickVault(): VaultAccess? = null

    override suspend fun restoreVault(): VaultAccess? = null

    override fun nowMillis(): Long = Date.now().toLong()
}
