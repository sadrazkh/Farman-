package app.farman.ui.info

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.farman.R
import app.farman.ui.MainButton
import app.farman.ui.Note
import app.farman.ui.SideButton

/** Asks for the microphone, the only permission needed up front. Typing works without it. */
@Composable
fun WelcomeScreen(blocked: Boolean, onAllow: () -> Unit, onSystemSettings: () -> Unit, onType: () -> Unit) {
    val screen = LocalConfiguration.current
    // On a low screen or with very large text the buttons would not fit below, so they scroll with the rest.
    val low = screen.screenHeightDp / screen.fontScale < 480
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.weight(1f).widthIn(max = 560.dp), contentAlignment = Alignment.Center) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 28.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Text(
                    stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    stringResource(R.string.welcome_title),
                    Modifier.semantics { heading() },
                    style = MaterialTheme.typography.displaySmall,
                )
                Text(stringResource(R.string.welcome_body), style = MaterialTheme.typography.bodyLarge)
                Point(Icons.Rounded.Mic, stringResource(R.string.welcome_point_mic))
                Point(Icons.Rounded.TaskAlt, stringResource(R.string.welcome_point_confirm))
                Point(Icons.Rounded.VerifiedUser, stringResource(R.string.welcome_point_more))
                if (low) Buttons(blocked, onAllow, onSystemSettings, onType)
            }
        }
        if (!low) {
            Buttons(
                blocked, onAllow, onSystemSettings, onType,
                Modifier.widthIn(max = 560.dp).padding(horizontal = 28.dp, vertical = 16.dp),
            )
        }
    }
}

@Composable
private fun Buttons(
    blocked: Boolean,
    onAllow: () -> Unit,
    onSystemSettings: () -> Unit,
    onType: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (blocked) {
            Note(stringResource(R.string.microphone_blocked), color = MaterialTheme.colorScheme.error)
            MainButton(stringResource(R.string.permission_open_settings), onSystemSettings, Modifier.fillMaxWidth())
            SideButton(stringResource(R.string.try_again), onAllow, Modifier.fillMaxWidth())
        } else {
            MainButton(stringResource(R.string.welcome_allow), onAllow, Modifier.fillMaxWidth())
        }
        SideButton(stringResource(R.string.welcome_type), onType, Modifier.fillMaxWidth())
    }
}

@Composable
private fun Point(icon: ImageVector, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Icon(icon, null, Modifier.padding(top = 2.dp).size(22.dp), tint = MaterialTheme.colorScheme.primary)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
