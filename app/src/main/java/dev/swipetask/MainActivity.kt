package dev.swipetask

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val app get() = application as SwipeApp
    private var selected by mutableStateOf<Long?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) openTask(intent)
        setContent {
            val data by app.store.state.collectAsStateWithLifecycle()
            data?.let { snapshot ->
                SwipeTheme(snapshot.prefs.theme, window) {
                    SwipeTask(snapshot, app.store, selected) { selected = null }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        app.scope.launch { app.store.refresh() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openTask(intent)
    }

    private fun openTask(intent: Intent) {
        if (intent.data?.host == "task") selected = intent.data?.lastPathSegment?.toLongOrNull()
    }
}
