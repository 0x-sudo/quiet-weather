package dev.quietweather

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import dev.quietweather.ui.App
import dev.quietweather.ui.HomeStartup
import dev.quietweather.ui.readHomeStartup
import dev.quietweather.ui.feedback.LocalFeedback
import dev.quietweather.ui.feedback.rememberFeedback
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val placeRequests = Channel<String>(Channel.CONFLATED)
    private val placeRequestFlow = placeRequests.receiveAsFlow()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val startPlaceId = intent?.getStringExtra(EXTRA_PLACE_ID)
        var startup by mutableStateOf<HomeStartup?>(null)
        lifecycleScope.launch { startup = readHomeStartup(this@MainActivity, startPlaceId, lifecycleScope) }
        WindowCompat.enableEdgeToEdge(window)
        setContent {
            CompositionLocalProvider(LocalFeedback provides rememberFeedback()) { App(startPlaceId, placeRequestFlow, startup) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra(EXTRA_PLACE_ID)?.let { placeRequests.trySend(it) }
    }

    companion object {
        /** Widgets put the place id here so the app opens on that page. */
        const val EXTRA_PLACE_ID = "dev.quietweather.PLACE_ID"
    }
}
