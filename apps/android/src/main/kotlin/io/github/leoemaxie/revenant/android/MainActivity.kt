package io.github.leoemaxie.revenant.android

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import io.github.leoemaxie.revenant.ui.App
import kotlinx.coroutines.CompletableDeferred

/** Hosts the shared [App] and bridges the folder picker, which needs an Activity, to suspending code. */
class MainActivity : ComponentActivity() {
    private var pendingPick: CompletableDeferred<Uri?>? = null

    private val folderPicker =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            pendingPick?.complete(uri)
            pendingPick = null
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val services =
            AndroidServices(applicationContext) {
                val request = CompletableDeferred<Uri?>()
                pendingPick = request
                folderPicker.launch(null)
                request.await()
            }
        setContent { App(services) }
    }
}
