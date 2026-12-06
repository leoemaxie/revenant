package io.github.leoemaxie.revenant.ui.presentation

import io.github.leoemaxie.revenant.ui.platform.PlatformServices
import io.github.leoemaxie.revenant.ui.platform.VaultAccess
import kotlinx.coroutines.CancellationException

/**
 * One scan with no window open, as an Android background worker runs it. Kept free of platform
 * types so it can be tested on the JVM.
 */
object BackgroundScan {
    /** What a background scan did. */
    enum class Outcome {
        /** No vault is available: never chosen, or access was lost. */
        NO_VAULT,

        /** The user turned off watching while closed. */
        WATCH_OFF,

        /** The vault was scanned; notices, if any, were sent. */
        SCANNED,

        /** Reading failed; try again later. */
        RETRY,
    }

    /** Restores the vault, opens its shared session, and scans once. */
    suspend fun run(
        services: PlatformServices,
        open: suspend (VaultAccess) -> VaultSession = { Sessions.open(it, services) },
    ): Outcome {
        val vault =
            try {
                services.restoreVault()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (
                @Suppress("TooGenericExceptionCaught") error: Exception,
            ) {
                return Outcome.RETRY
            } ?: return Outcome.NO_VAULT
        val session = open(vault)
        if (!session.settings.value.keepWatchingWhenClosed) return Outcome.WATCH_OFF
        return try {
            session.scanOnce()
            Outcome.SCANNED
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (
            @Suppress("TooGenericExceptionCaught") error: Exception,
        ) {
            Outcome.RETRY
        }
    }
}
