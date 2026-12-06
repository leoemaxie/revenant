package io.github.leoemaxie.revenant.android

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.leoemaxie.revenant.ui.App
import kotlinx.coroutines.CompletableDeferred

/**
 * Hosts the shared [App] and bridges the folder picker and the notification permission prompt,
 * which need an activity, to suspending code. A notification opens it with [EXTRA_FINDING_ID].
 */
class MainActivity : ComponentActivity() {
    private var pendingPick: CompletableDeferred<Uri?>? = null
    private var pendingPermission: CompletableDeferred<Boolean>? = null
    private var findingToOpen by mutableStateOf<String?>(null)

    private val folderPicker =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            pendingPick?.complete(uri)
            pendingPick = null
        }

    private val permissionPrompt =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            pendingPermission?.complete(granted)
            pendingPermission = null
        }

    private val services: AndroidServices get() = (application as RevenantApplication).services

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        services.folderChooser = {
            val request = CompletableDeferred<Uri?>()
            pendingPick = request
            folderPicker.launch(null)
            request.await()
        }
        services.permissionRequester = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val request = CompletableDeferred<Boolean>()
                pendingPermission = request
                permissionPrompt.launch(Manifest.permission.POST_NOTIFICATIONS)
                request.await()
            } else {
                true
            }
        }
        findingToOpen = intent?.getStringExtra(EXTRA_FINDING_ID)
        setContent { App(services, initialFindingId = findingToOpen) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra(EXTRA_FINDING_ID)?.let { findingToOpen = it }
    }

    override fun onDestroy() {
        services.folderChooser = null
        services.permissionRequester = null
        pendingPick?.complete(null)
        pendingPermission?.complete(false)
        super.onDestroy()
    }

    companion object {
        /** Intent extra naming the finding a notification is about. */
        const val EXTRA_FINDING_ID: String = "finding_id"
    }
}
