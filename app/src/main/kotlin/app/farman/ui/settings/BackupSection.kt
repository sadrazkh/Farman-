package app.farman.ui.settings

import android.content.ActivityNotFoundException
import android.content.ContentResolver
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.farman.R
import app.farman.core.ActionResult
import app.farman.ui.Ask
import app.farman.ui.Note
import app.farman.ui.SectionTitle
import app.farman.ui.SideButton
import app.farman.ui.persian
import java.io.ByteArrayOutputStream
import java.io.IOException

private const val FILE_NAME = "farman-home.json"
private const val JSON = "application/json"
private const val MAX_BYTES = 1024 * 1024

/** Saves the home setup in a file of the user's choice and takes it back. */
@Composable
internal fun Backup(viewModel: HomeViewModel) {
    val files = LocalContext.current.applicationContext.contentResolver
    var warning by remember { mutableStateOf(false) }
    val save = rememberLauncherForActivityResult(CreateDocument(JSON)) { uri ->
        if (uri != null) viewModel.export { files.write(uri, it) }
    }
    val open = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) viewModel.readBackup { files.read(uri) }
    }

    SectionTitle(stringResource(R.string.backup_title))
    Note(stringResource(R.string.backup_body))
    SideButton(stringResource(R.string.backup_save), { warning = true }, Modifier.fillMaxWidth())
    SideButton(
        stringResource(R.string.backup_open),
        {
            try {
                // File managers disagree about the type of a .json file; what is inside is checked anyway.
                open.launch(arrayOf("*/*"))
            } catch (_: ActivityNotFoundException) {
                viewModel.noFilePicker()
            }
        },
        Modifier.fillMaxWidth(),
    )
    viewModel.backup?.let { (ok, text) ->
        TestResult(ActionResult(ok, stringResource(text)))
    }

    if (warning) Ask(
        stringResource(R.string.backup_warning), stringResource(R.string.backup_choose_place),
        onConfirm = {
            warning = false
            try {
                save.launch(FILE_NAME)
            } catch (_: ActivityNotFoundException) {
                viewModel.noFilePicker()
            }
        },
        onDismiss = { warning = false },
    )
    viewModel.toRestore?.let { found ->
        Ask(
            stringResource(R.string.backup_replace, found.devices.size.persian()),
            stringResource(R.string.backup_replace_yes),
            onConfirm = viewModel::restore, onDismiss = viewModel::forgetBackup,
        )
    }
}

private fun ContentResolver.write(uri: Uri, text: String) {
    // "t": an older, longer file must not leave its end behind.
    val out = openOutputStream(uri, "wt") ?: throw IOException("No stream")
    out.use { it.write(text.toByteArray()) }
}

private fun ContentResolver.read(uri: Uri): String {
    val stream = openInputStream(uri) ?: throw IOException("No stream")
    val bytes = stream.use { input ->
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (out.size() <= MAX_BYTES) {
            val count = input.read(buffer)
            if (count < 0) break
            out.write(buffer, 0, count)
        }
        out.toByteArray()
    }
    if (bytes.size > MAX_BYTES) throw IOException("Too large")
    return String(bytes, Charsets.UTF_8)
}
