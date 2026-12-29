package app.farman

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.farman.entry.Opening
import app.farman.ui.FarmanRoot
import app.farman.ui.inPersian
import app.farman.ui.settings.HomeViewModel
import app.farman.ui.theme.FarmanTheme
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val graph get() = (application as FarmanApplication).graph
    private val assistant: AssistantViewModel by viewModels {
        viewModelFactory { initializer { AssistantViewModel(graph) } }
    }
    private val home: HomeViewModel by viewModels {
        viewModelFactory { initializer { HomeViewModel(graph.homeStore, graph.homeController) } }
    }

    /** Set by the launching intent, acted on once the activity is in front. */
    private var opening: Intent? = null

    /** Whether [opening] is known to be the user's own doing. */
    private var openedByUser = false

    override fun attachBaseContext(base: Context) = super.attachBaseContext(base.inPersian())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // After rotation or process death the old intent is delivered again; it must not start a new recording.
        if (savedInstanceState == null) openedWith(intent)
        setContent {
            FarmanTheme {
                FarmanRoot(assistant, home, graph.speaker)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openedWith(intent)
    }

    private fun openedWith(intent: Intent) {
        opening = intent
        openedByUser = Opening.byUser(intent, Opening.caller(this), Opening.homeApp(this))
    }

    override fun onStart() {
        super.onStart()
        assistant.setVisible(true)
    }

    override fun onResume() {
        super.onResume()
        val intent = opening ?: return
        opening = null
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        val byUser = openedByUser
        when (intent.action) {
            Opening.ACTION_LISTEN, Intent.ACTION_ASSIST, Intent.ACTION_VOICE_COMMAND -> assistant.requestListening(byUser)
            Intent.ACTION_MAIN -> lifecycleScope.launch {
                if (assistant.settings.filterNotNull().first().listenOnOpen) assistant.requestListening(byUser)
            }
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) assistant.setVisible(false)
    }
}
