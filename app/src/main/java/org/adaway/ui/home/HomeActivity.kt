package org.adaway.ui.home

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import org.adaway.ui.compose.MinatoApp
import org.adaway.ui.compose.theme.MinatoTheme

/**
 * Single-Activity Jetpack Compose host for MinatoADB.
 */
class HomeActivity : ComponentActivity() {
    private var launchRoute by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        launchRoute = intent?.getStringExtra(EXTRA_ROUTE)
        setContent {
            MinatoTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    MinatoApp(initialRoute = launchRoute)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val route = intent.getStringExtra(EXTRA_ROUTE)
        if (!route.isNullOrBlank()) {
            launchRoute = route
        }
    }

    companion object {
        const val EXTRA_ROUTE = "route"
    }
}
