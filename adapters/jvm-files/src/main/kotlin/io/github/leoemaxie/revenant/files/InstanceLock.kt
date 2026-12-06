package io.github.leoemaxie.revenant.files

import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption

/**
 * An exclusive lock on a file, held for the life of the process. Two processes writing one store
 * would corrupt its history, so the desktop app and the command line tool take this lock on their
 * state directory before touching it.
 */
class InstanceLock private constructor(
    private val channel: FileChannel,
    private val lock: FileLock,
) : AutoCloseable {
    /** Releases the lock. */
    override fun close() {
        runCatching { lock.release() }
        runCatching { channel.close() }
    }

    companion object {
        /** Takes the lock on [file], creating it if needed, or returns null when another holder has it. */
        fun tryAcquire(file: Path): InstanceLock? {
            Files.createDirectories(file.toAbsolutePath().parent)
            val channel = FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.WRITE)
            val lock =
                try {
                    channel.tryLock()
                } catch (_: OverlappingFileLockException) {
                    null
                }
            if (lock == null) {
                channel.close()
                return null
            }
            return InstanceLock(channel, lock)
        }
    }
}
