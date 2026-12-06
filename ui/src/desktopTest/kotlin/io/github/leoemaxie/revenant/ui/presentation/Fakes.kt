package io.github.leoemaxie.revenant.ui.presentation

import io.github.leoemaxie.revenant.core.detect.DetectionPolicy
import io.github.leoemaxie.revenant.core.model.ObservedFile
import io.github.leoemaxie.revenant.core.model.VaultPath
import io.github.leoemaxie.revenant.ui.platform.Notice
import io.github.leoemaxie.revenant.ui.platform.PlatformServices
import io.github.leoemaxie.revenant.ui.platform.ScanInput
import io.github.leoemaxie.revenant.ui.platform.SnapshotStorage
import io.github.leoemaxie.revenant.ui.platform.VaultAccess
import io.github.leoemaxie.revenant.ui.platform.controlPath
import kotlinx.coroutines.delay
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/** An in memory vault that records what Revenant does to it. */
class FakeVault(
    override val id: String = "fake",
) : VaultAccess {
    val files = ConcurrentHashMap<VaultPath, String>()
    val control = ConcurrentHashMap<VaultPath, String>()
    val events = CopyOnWriteArrayList<String>()
    val controlWrites = AtomicInteger()
    private val readsInProgress = AtomicInteger()
    val maxConcurrentReads = AtomicInteger()

    @Volatile var failReads = false

    @Volatile var failWrites = false

    @Volatile var failDeletes = false

    @Volatile var readDelayMillis = 0L

    override val label = "Fake vault"

    override suspend fun read(
        policy: DetectionPolicy,
        full: Boolean,
    ): ScanInput {
        check(!failReads) { "disk unplugged" }
        val running = readsInProgress.incrementAndGet()
        maxConcurrentReads.accumulateAndGet(running) { a, b -> maxOf(a, b) }
        events += "read-start"
        try {
            if (readDelayMillis > 0) delay(readDelayMillis)
            val observed =
                files
                    .filterKeys { policy.watches(it) }
                    .map { (path, text) -> ObservedFile(path, text.encodeToByteArray(), 0) }
            return ScanInput(observed)
        } finally {
            events += "read-end"
            readsInProgress.decrementAndGet()
        }
    }

    override suspend fun write(
        path: VaultPath,
        text: String,
    ) {
        check(!failWrites) { "read only" }
        events += "write $path"
        files[path] = text
    }

    override suspend fun delete(path: VaultPath) {
        check(!failDeletes) { "locked" }
        events += "delete $path"
        files.remove(path)
    }

    override suspend fun readControlFiles(directory: String): List<ObservedFile> {
        val prefix = controlPath(directory).value + "/"
        return control
            .filterKeys { it.value.startsWith(prefix) && '/' !in it.value.removePrefix(prefix) }
            .map { (path, text) -> ObservedFile(path, text.encodeToByteArray(), 0) }
    }

    override suspend fun writeControlFile(
        directory: String,
        name: String,
        text: String,
    ) {
        controlWrites.incrementAndGet()
        control[controlPath(directory, name)] = text
    }
}

/** Key value storage in memory that counts writes. */
class MemoryStorage : SnapshotStorage {
    val saved = ConcurrentHashMap<String, String>()
    val writes = CopyOnWriteArrayList<String>()

    override suspend fun load(key: String): String? = saved[key]

    override suspend fun save(
        key: String,
        snapshot: String,
    ) {
        writes += key
        saved[key] = snapshot
    }

    override suspend fun delete(key: String) {
        saved.remove(key)
    }

    override suspend fun keys(prefix: String): List<String> = saved.keys.filter { it.startsWith(prefix) }.sorted()
}

/** Platform services for tests, with a clock that moves one minute per call. */
class FakeServices(
    private val vault: VaultAccess?,
    override val storage: MemoryStorage = MemoryStorage(),
) : PlatformServices {
    val notices = CopyOnWriteArrayList<Notice>()
    val clock = AtomicLong(1_000_000)

    override val platformName = "Test"
    override val supportsVaults = true

    override suspend fun pickVault() = vault

    override suspend fun restoreVault() = vault

    override fun nowMillis() = clock.addAndGet(60_000)

    override suspend fun deviceId() = OWN_DEVICE

    override fun notify(notice: Notice) {
        notices += notice
    }

    companion object {
        const val OWN_DEVICE = "aaaaaaaaaaaaaaaa"
    }
}
