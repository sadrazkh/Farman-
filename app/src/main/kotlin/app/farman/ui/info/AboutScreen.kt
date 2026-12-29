package app.farman.ui.info

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import app.farman.BuildConfig
import app.farman.R
import app.farman.ui.LinkRow
import app.farman.ui.Note
import app.farman.ui.Page
import app.farman.ui.Panel
import app.farman.ui.SectionTitle
import app.farman.ui.persianDigits
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

/** [onLicense] receives a file name in assets/licenses. */
@Composable
fun AboutScreen(onBack: () -> Unit, onLicense: (String) -> Unit) = Page(stringResource(R.string.about_title), onBack) {
    Text(stringResource(R.string.app_name), style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary)
    Note(stringResource(R.string.about_version, BuildConfig.VERSION_NAME.persianDigits()))
    Text(stringResource(R.string.about_body), style = MaterialTheme.typography.bodyLarge)
    Panel { LinkRow(stringResource(R.string.about_license), stringResource(R.string.license_read), { onLicense("farman-GPL-3.0.txt") }) }
    SectionTitle(stringResource(R.string.about_parts))
    Panel {
        LinkRow(stringResource(R.string.license_tinyasr), stringResource(R.string.license_tinyasr_body), { onLicense("tinyasr.txt") })
        LinkRow(stringResource(R.string.license_silero), stringResource(R.string.license_silero_body), { onLicense("silero-vad-MIT.txt") })
        LinkRow(stringResource(R.string.license_ir), stringResource(R.string.license_ir_body), { onLicense("irremoteesp8266.txt") })
        LinkRow(stringResource(R.string.license_vazirmatn), stringResource(R.string.license_vazirmatn_body), { onLicense("vazirmatn-OFL.txt") })
    }
}

@Composable
fun LicenseScreen(file: String, onBack: () -> Unit) = Page(stringResource(R.string.license_read), onBack) {
    val assets = LocalContext.current.assets
    var text by remember { mutableStateOf("") }
    LaunchedEffect(file) {
        text = withContext(Dispatchers.IO) {
            try {
                assets.open("licenses/$file").bufferedReader().use { it.readText() }
            } catch (_: IOException) {
                ""
            }
        }
    }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        // One item per paragraph: a single text of this length is slow to lay out.
        for (paragraph in text.split("\n\n")) {
            Text(paragraph, style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr))
        }
    }
}
