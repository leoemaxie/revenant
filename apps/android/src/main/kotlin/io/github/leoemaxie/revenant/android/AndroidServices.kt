package io.github.leoemaxie.revenant.android

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import io.github.leoemaxie.revenant.core.canary.CanaryFormat
import io.github.leoemaxie.revenant.platform.Notice
import io.github.leoemaxie.revenant.platform.PlatformServices
import io.github.leoemaxie.revenant.platform.SealedSnapshotStorage
import io.github.leoemaxie.revenant.platform.SnapshotStorage
import io.github.leoemaxie.revenant.platform.VaultAccess
import io.github.leoemaxie.revenant.ui.theme.SystemColors
import java.io.File
import java.security.SecureRandom
import java.util.TimeZone

/**
 * Android implementation of the platform services. One instance lives in [RevenantApplication], so
 * the activity and the background worker share it, and with it one session per vault.
 *
 * The folder picker and the notification permission prompt need an activity. [MainActivity] sets
 * [folderChooser] and [permissionRequester] while it is open; without them [pickVault] returns null
 * and [requestNotifications] reports the current permission.
 */
class AndroidServices(
    private val context: Context,
) : PlatformServices, SystemColors {
    override val platformName: String = "Android ${Build.VERSION.RELEASE}"
    override val supportsVaults: Boolean = true

    // History is encrypted with a Keystore key by default. If the keystore is unusable on this
    // device, history is kept in plain text in app private storage, which is still sandboxed.
    override val storage: SnapshotStorage =
        AppFilesSnapshotStorage(File(context.filesDir, "revenant")).let { plain ->
            runCatching { SealedSnapshotStorage(plain, KeystoreCipher.getOrCreate()) }.getOrDefault(plain)
        }

    override val appVersion: String =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "dev"

    /** Material You colors from the wallpaper on Android 12 and later. Older versions use the brand colors. */
    override val supportsSystemColors: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    override fun systemColorScheme(dark: Boolean): ColorScheme? =
        when {
            Build.VERSION.SDK_INT < Build.VERSION_CODES.S -> null
            dark -> dynamicDarkColorScheme(context)
            else -> dynamicLightColorScheme(context)
        }

    /** Launches the system folder picker; set by the activity while it is open. */
    @Volatile var folderChooser: (suspend () -> Uri?)? = null

    /** Asks for the notification permission; set by the activity while it is open. */
    @Volatile var permissionRequester: (suspend () -> Boolean)? = null

    private val preferences = context.getSharedPreferences("revenant", Context.MODE_PRIVATE)
    private val notifications = context.getSystemService(NotificationManager::class.java)

    init {
        notifications?.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Findings", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Notes that may have lost text"
            },
        )
    }

    override suspend fun pickVault(): VaultAccess? {
        val tree = folderChooser?.invoke() ?: return null
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        context.contentResolver.takePersistableUriPermission(tree, flags)
        preferences
            .edit()
            .putString(LAST_VAULT_KEY, tree.toString())
            .putBoolean(ACCESS_LOST_NOTIFIED_KEY, false)
            .apply()
        ScanScheduler.schedule(context)
        return SafVault(context, tree)
    }

    override suspend fun restoreVault(): VaultAccess? {
        val tree = savedTree() ?: return null
        val stillGranted =
            context.contentResolver.persistedUriPermissions.any {
                it.uri == tree && it.isWritePermission
            }
        return if (stillGranted) SafVault(context, tree) else null
    }

    /** True when a folder was chosen before, even if access to it has since been lost. */
    fun hadVault(): Boolean = savedTree() != null

    override fun nowMillis(): Long = System.currentTimeMillis()

    override fun utcOffsetMinutes(atMillis: Long): Int = TimeZone.getDefault().getOffset(atMillis) / MILLIS_PER_MINUTE

    override suspend fun deviceId(): String {
        preferences.getString(DEVICE_ID_KEY, null)?.takeIf(CanaryFormat::isValidDeviceId)?.let { return it }
        val bytes = ByteArray(DEVICE_ID_BYTES).also(SecureRandom()::nextBytes)
        val id = bytes.joinToString("") { "%02x".format(it) }
        preferences.edit().putString(DEVICE_ID_KEY, id).apply()
        return id
    }

    override fun notify(notice: Notice) {
        if (!notificationsAllowed()) return
        val open =
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                notice.findingId?.let { putExtra(MainActivity.EXTRA_FINDING_ID, it) }
            }
        val pending =
            PendingIntent.getActivity(
                context,
                notice.findingId?.hashCode() ?: 0,
                open,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        val notification =
            Notification
                .Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_launcher_monochrome)
                .setContentTitle(notice.title)
                .setContentText(notice.body)
                .setContentIntent(pending)
                .setAutoCancel(true)
                .build()
        notifications?.notify(notice.findingId?.hashCode() ?: SUMMARY_NOTIFICATION_ID, notification)
    }

    override fun notificationsAllowed(): Boolean {
        val enabled = notifications?.areNotificationsEnabled() ?: false
        val granted =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        return enabled && granted
    }

    override suspend fun requestNotifications(): Boolean {
        if (notificationsAllowed()) return true
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        return permissionRequester?.invoke() ?: false
    }

    override fun backgroundWatchChanged(
        vault: VaultAccess,
        enabled: Boolean,
    ) {
        if (enabled) ScanScheduler.schedule(context) else ScanScheduler.cancel(context)
    }

    /** Tells the user once that the folder permission is gone, until a folder is chosen again. */
    fun notifyAccessLostOnce() {
        if (preferences.getBoolean(ACCESS_LOST_NOTIFIED_KEY, false)) return
        notify(Notice("Revenant lost access to your notes folder", "Open the app to choose it again.", null))
        preferences.edit().putBoolean(ACCESS_LOST_NOTIFIED_KEY, true).apply()
    }

    private fun savedTree(): Uri? = preferences.getString(LAST_VAULT_KEY, null)?.let(Uri::parse)

    companion object {
        const val CHANNEL_ID = "findings"
        private const val LAST_VAULT_KEY = "last-vault"
        private const val DEVICE_ID_KEY = "device-id"
        private const val ACCESS_LOST_NOTIFIED_KEY = "access-lost-notified"
        private const val DEVICE_ID_BYTES = 8
        private const val MILLIS_PER_MINUTE = 60_000
        private const val SUMMARY_NOTIFICATION_ID = 1
    }
}
