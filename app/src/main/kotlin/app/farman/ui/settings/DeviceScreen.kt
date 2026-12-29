package app.farman.ui.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.farman.R
import app.farman.core.HomeDevice
import app.farman.core.HomeMethod
import app.farman.ui.Ask
import app.farman.ui.Field
import app.farman.ui.MainButton
import app.farman.ui.Note
import app.farman.ui.Page
import app.farman.ui.Panel
import app.farman.ui.SectionTitle
import app.farman.ui.SideButton

private val DEVICE_DOMAINS = listOf("switch.", "light.", "fan.", "input_boolean.")

/** What is still missing, as a string resource, or null when the device can be saved. */
internal fun HomeDevice.problem(): Int? = when {
    name.isBlank() -> R.string.device_name_missing
    method == HomeMethod.HOME_ASSISTANT -> R.string.device_entity_missing.takeIf { entityId.isNullOrBlank() }
    onUrl.isNullOrBlank() && offUrl.isNullOrBlank() -> R.string.device_url_missing
    listOfNotNull(onUrl, offUrl).any { it.isNotBlank() && !it.trim().isWebhook() } -> R.string.url_invalid
    else -> null
}

/** Trimmed, with empty fields as null and without the fields of the other method. */
internal fun HomeDevice.cleaned(aliasText: String): HomeDevice {
    fun String?.clean() = this?.trim()?.ifEmpty { null }
    val webhook = method == HomeMethod.WEBHOOK
    return copy(
        name = name.trim(),
        aliases = aliasText.split('،', ',', '\n').map { it.trim() }.filter { it.isNotEmpty() && it != name.trim() }.distinct(),
        room = room.clean(),
        entityId = if (webhook) null else entityId.clean(),
        onUrl = if (webhook) onUrl.clean() else null,
        offUrl = if (webhook) offUrl.clean() else null,
    )
}

@Composable
fun DeviceScreen(viewModel: HomeViewModel, onBack: () -> Unit) {
    val stored by viewModel.config.collectAsStateWithLifecycle()
    val config = stored ?: return
    val device = viewModel.device
    val isNew = config.devices.none { it.id == device.id }
    var aliases by remember(device.id) { mutableStateOf(device.aliases.joinToString("، ")) }
    var tried by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    fun change(transform: HomeDevice.() -> HomeDevice) { viewModel.device = viewModel.device.transform() }

    Page(stringResource(if (isNew) R.string.device_add else R.string.device_edit), onBack) {
        Field(
            device.name, { change { copy(name = it) } }, stringResource(R.string.device_name),
            placeholder = stringResource(R.string.device_name_hint), error = tried && device.name.isBlank(),
        )
        Field(
            aliases, { aliases = it }, stringResource(R.string.device_aliases),
            help = stringResource(R.string.device_aliases_body),
        )
        Field(device.room.orEmpty(), { change { copy(room = it) } }, stringResource(R.string.device_room))

        SectionTitle(stringResource(R.string.device_method))
        Panel(Modifier.selectableGroup()) {
            Choice(stringResource(R.string.ac_method_ha), null, device.method == HomeMethod.HOME_ASSISTANT) {
                change { copy(method = HomeMethod.HOME_ASSISTANT) }
            }
            Choice(
                stringResource(R.string.ac_method_webhook), stringResource(R.string.ac_method_webhook_body),
                device.method == HomeMethod.WEBHOOK,
            ) { change { copy(method = HomeMethod.WEBHOOK) } }
        }
        val address = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false)
        if (device.method == HomeMethod.WEBHOOK) {
            Note(stringResource(R.string.webhook_help))
            Note(stringResource(R.string.http_help))
            Field(
                device.onUrl.orEmpty(), { change { copy(onUrl = it) } }, stringResource(R.string.device_on_url),
                leftToRight = true, keyboard = address,
            )
            Field(
                device.offUrl.orEmpty(), { change { copy(offUrl = it) } }, stringResource(R.string.device_off_url),
                leftToRight = true, keyboard = address,
            )
        } else {
            EntityField(
                stringResource(R.string.device_entity_title), device.entityId, viewModel, connected = config.isConnected(),
                accepts = { id -> DEVICE_DOMAINS.any(id::startsWith) },
            ) { id -> change { copy(entityId = id) } }
            Field(
                device.entityId.orEmpty(), { change { copy(entityId = it) } }, stringResource(R.string.device_entity),
                placeholder = "light.living_room", leftToRight = true, keyboard = address,
            )
        }

        val problem = device.problem()
        if (tried && problem != null) Note(stringResource(problem), color = MaterialTheme.colorScheme.error)
        MainButton(
            stringResource(R.string.save),
            {
                tried = true
                if (problem == null) {
                    viewModel.saveDevice(device.cleaned(aliases))
                    onBack()
                }
            },
            Modifier.fillMaxWidth(),
        )
        if (!isNew) SideButton(
            stringResource(R.string.device_delete), { deleting = true }, Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.error,
        )
    }
    if (deleting) Ask(
        stringResource(R.string.device_delete_question, device.name), stringResource(R.string.delete),
        onConfirm = {
            deleting = false
            viewModel.deleteDevice(device.id)
            onBack()
        },
        onDismiss = { deleting = false },
    )
}
