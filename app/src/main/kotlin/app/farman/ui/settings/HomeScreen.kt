package app.farman.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.farman.R
import app.farman.core.AcBrand
import app.farman.core.ActionResult
import app.farman.core.HomeConfig
import app.farman.core.HomeMethod
import app.farman.ui.Ask
import app.farman.ui.Badge
import app.farman.ui.Field
import app.farman.ui.LinkRow
import app.farman.ui.MainButton
import app.farman.ui.Note
import app.farman.ui.Page
import app.farman.ui.Panel
import app.farman.ui.RowText
import app.farman.ui.SectionTitle
import app.farman.ui.SideButton

internal fun String.isWebAddress() =
    (startsWith("http://", ignoreCase = true) || startsWith("https://", ignoreCase = true)) && length > 8

/** Webhooks are fetched with GET unless the address begins with "POST ". */
internal fun String.isWebhook() = (if (startsWith("POST ", ignoreCase = true)) drop(5).trim() else this).isWebAddress()

/** Several entries can share a brand name; the note tells them apart. */
private val AcBrand.fullName get() = listOfNotNull(nameFa, note).joinToString("، ")

@Composable
fun HomeScreen(viewModel: HomeViewModel, onDevice: () -> Unit, onBack: () -> Unit) {
    val stored by viewModel.config.collectAsStateWithLifecycle()
    val config = stored
    Page(stringResource(R.string.home_title), onBack) {
        if (config == null) return@Page
        SectionTitle(stringResource(R.string.ac_title))
        AcMethods(config, viewModel, onDevice)
        when (config.acMethod) {
            HomeMethod.NONE -> Unit
            HomeMethod.INFRARED -> Brands(config, viewModel)
            HomeMethod.HOME_ASSISTANT -> AcEntity(config, viewModel)
            HomeMethod.WEBHOOK -> key(viewModel.restored) { AcWebhook(config, viewModel) }
        }
        Devices(config, viewModel, onDevice)
        key(viewModel.restored) { Connection(config, viewModel) }
        Backup(viewModel)
    }
    BrandTest(viewModel)
}

@Composable
internal fun Choice(title: String, body: String?, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 60.dp)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        RadioButton(selected, onClick = null, enabled = enabled)
        RowText(title, body, Modifier.weight(1f))
    }
}

@Composable
private fun AcMethods(config: HomeConfig, viewModel: HomeViewModel, onDevice: () -> Unit) {
    // An evaporative cooler only switches on and off, so it is an ordinary device. People call it by either name.
    val coolerName = stringResource(R.string.ac_cooler)
    val coolerAlias = stringResource(R.string.ac_cooler_alias)
    val cooler = config.devices.firstOrNull { it.name == coolerName || it.name == coolerAlias }
    val none = config.acMethod == HomeMethod.NONE
    fun set(method: HomeMethod) = viewModel.update { it.copy(acMethod = method) }
    Panel(Modifier.selectableGroup()) {
        Choice(
            stringResource(R.string.ac_method_none), stringResource(R.string.ac_method_none_body),
            none && cooler == null,
        ) { set(HomeMethod.NONE) }
        Choice(stringResource(R.string.ac_cooler), stringResource(R.string.ac_cooler_body), none && cooler != null) {
            set(HomeMethod.NONE)
            viewModel.edit(cooler, coolerName, listOf(coolerAlias))
            onDevice()
        }
        Choice(
            stringResource(R.string.ac_method_infrared),
            stringResource(if (viewModel.hasInfrared) R.string.ac_method_infrared_body else R.string.ac_method_infrared_missing),
            config.acMethod == HomeMethod.INFRARED, enabled = viewModel.hasInfrared,
        ) { set(HomeMethod.INFRARED) }
        Choice(
            stringResource(R.string.ac_method_ha), stringResource(R.string.ac_method_ha_body),
            config.acMethod == HomeMethod.HOME_ASSISTANT,
        ) { set(HomeMethod.HOME_ASSISTANT) }
        Choice(
            stringResource(R.string.ac_method_webhook), stringResource(R.string.ac_method_webhook_body),
            config.acMethod == HomeMethod.WEBHOOK,
        ) { set(HomeMethod.WEBHOOK) }
    }
}

@Composable
private fun Brands(config: HomeConfig, viewModel: HomeViewModel) {
    SectionTitle(stringResource(R.string.brand_title))
    Note(stringResource(R.string.brand_body))
    if (config.acBrandId == null) Note(stringResource(R.string.brand_none), color = MaterialTheme.colorScheme.error)
    Panel(Modifier.selectableGroup()) {
        viewModel.brands.forEachIndexed { index, brand ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Choice(brand.nameFa, brand.note, config.acBrandId == brand.id) {
                        viewModel.update { it.copy(acBrandId = brand.id) }
                    }
                }
                val label = stringResource(R.string.brand_test_named, brand.fullName)
                TextButton(
                    { viewModel.testBrand(index) },
                    Modifier.padding(end = 8.dp).heightIn(min = 48.dp).semantics { contentDescription = label },
                    enabled = !viewModel.brandState.running,
                ) { Text(stringResource(R.string.brand_test)) }
            }
        }
    }
}

/** "Did it turn on?": saves the brand on yes, offers the next one on no. */
@Composable
private fun BrandTest(viewModel: HomeViewModel) {
    val index = viewModel.brandTest ?: return
    val brand = viewModel.brands[index]
    val next = viewModel.brands.getOrNull(index + 1)
    val state = viewModel.brandState
    val failed = state.result?.ok == false
    AlertDialog(
        onDismissRequest = { viewModel.endBrandTest(save = false) },
        title = { Text(if (failed) brand.fullName else stringResource(R.string.brand_question)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (failed) TestResult(state.result)
                else Text(stringResource(R.string.brand_question_body, brand.fullName), style = MaterialTheme.typography.bodyLarge)
                if (state.running) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                if (!failed) TextButton({ viewModel.endBrandTest(save = true) }, enabled = !state.running) {
                    Text(stringResource(R.string.brand_yes))
                }
                TextButton({ viewModel.testBrand(index) }, enabled = !state.running) {
                    Text(stringResource(R.string.brand_retry))
                }
                if (next != null && !failed) TextButton({ viewModel.testBrand(index + 1) }, enabled = !state.running) {
                    Text(stringResource(R.string.brand_next, next.fullName))
                }
                TextButton({ viewModel.endBrandTest(save = false) }) { Text(stringResource(R.string.close)) }
            }
        },
    )
}

@Composable
internal fun TestResult(result: ActionResult?) {
    if (result == null) return
    Text(
        result.message.ifEmpty { stringResource(R.string.say_failed) },
        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.bodyMedium,
        color = if (result.ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
    )
}

@Composable
private fun AcEntity(config: HomeConfig, viewModel: HomeViewModel) {
    EntityField(
        stringResource(R.string.ac_entity), config.acEntityId, viewModel, connected = config.isConnected(),
        accepts = { it.startsWith("climate.") },
    ) { id -> viewModel.update { it.copy(acEntityId = id) } }
}

internal fun HomeConfig.isConnected() = !haUrl.isNullOrBlank() && !haToken.isNullOrBlank()

/** The chosen entity and a button that opens the list read from Home Assistant. */
@Composable
internal fun EntityField(
    title: String,
    selected: String?,
    viewModel: HomeViewModel,
    connected: Boolean,
    accepts: (String) -> Boolean,
    onPick: (String) -> Unit,
) {
    var picking by remember { mutableStateOf(false) }
    SectionTitle(title)
    if (!connected) Note(stringResource(R.string.entity_needs_ha), color = MaterialTheme.colorScheme.error)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            if (selected.isNullOrBlank()) Note(stringResource(R.string.entity_none))
            else Text("\u2066$selected\u2069", style = MaterialTheme.typography.titleMedium)
        }
        SideButton(
            stringResource(if (selected.isNullOrBlank()) R.string.entity_pick else R.string.entity_change),
            { picking = true }, enabled = connected,
        )
    }
    if (picking) EntityPicker(viewModel, accepts, onDismiss = { picking = false }) {
        onPick(it)
        picking = false
    }
}

@Composable
private fun EntityPicker(
    viewModel: HomeViewModel,
    accepts: (String) -> Boolean,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit,
) {
    LaunchedEffect(Unit) { viewModel.loadEntities() }
    var filter by remember { mutableStateOf("") }
    val all = viewModel.entities?.filter { accepts(it.id) }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onDismiss) { Text(stringResource(R.string.close)) } },
        title = { Text(stringResource(R.string.entity_pick)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    all == null -> {
                        Text(stringResource(R.string.loading))
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    all.isEmpty() -> Text(stringResource(R.string.entity_empty))
                    else -> {
                        if (all.size > 8) Field(filter, { filter = it }, stringResource(R.string.entity_search))
                        LazyColumn {
                            items(all.filter { filter.trim() in it.name || filter.trim() in it.id }, key = { it.id }) {
                                LinkRow(it.name, "\u2066${it.id}\u2069", { onPick(it.id) })
                            }
                        }
                    }
                }
            }
        },
    )
}

@Composable
private fun AcWebhook(config: HomeConfig, viewModel: HomeViewModel) {
    var url by remember { mutableStateOf(config.acWebhookUrl.orEmpty()) }
    val valid = url.trim().isWebhook()
    val unsaved = valid && url.trim() != config.acWebhookUrl
    val save = { viewModel.update { it.copy(acWebhookUrl = url.trim()) } }
    SectionTitle(stringResource(R.string.ac_webhook))
    Field(
        url, { url = it }, stringResource(R.string.ha_url),
        help = if (url.isBlank() || valid) null else stringResource(R.string.url_invalid),
        error = url.isNotBlank() && !valid, leftToRight = true,
        keyboard = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
        onDone = { if (unsaved) save() },
    )
    // Right under the address: below the notes it was hidden by the keyboard and the address was lost.
    MainButton(stringResource(R.string.save), { save() }, Modifier.fillMaxWidth(), enabled = unsaved)
    Note(stringResource(R.string.ac_webhook_body))
    Note(stringResource(R.string.webhook_help))
    Note(stringResource(R.string.http_help))
}

@Composable
private fun Devices(config: HomeConfig, viewModel: HomeViewModel, onDevice: () -> Unit) {
    SectionTitle(stringResource(R.string.devices_title))
    Note(stringResource(if (config.devices.isEmpty()) R.string.devices_empty else R.string.devices_body))
    if (config.devices.isNotEmpty()) Panel {
        config.devices.forEachIndexed { index, device ->
            if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)
            LinkRow(
                device.name,
                (listOfNotNull(device.room) + device.aliases).joinToString("، ").ifEmpty { null },
                {
                    viewModel.edit(device)
                    onDevice()
                },
            )
        }
    }
    SideButton(
        stringResource(R.string.device_add),
        {
            viewModel.edit(null)
            onDevice()
        },
        Modifier.fillMaxWidth(),
    )
}

@Composable
private fun Connection(config: HomeConfig, viewModel: HomeViewModel) {
    // Memory only: the token must not end up in the saved state of the activity.
    var url by remember { mutableStateOf(config.haUrl.orEmpty()) }
    var token by remember { mutableStateOf("") }
    var removing by remember { mutableStateOf(false) }
    val hasToken = !config.haToken.isNullOrBlank()
    val valid = url.trim().isWebAddress()
    val state = viewModel.connection

    SectionTitle(stringResource(R.string.ha_title))
    Field(
        url, { url = it }, stringResource(R.string.ha_url),
        placeholder = stringResource(R.string.ha_url_hint),
        help = if (url.isBlank() || valid) null else stringResource(R.string.url_invalid),
        error = url.isNotBlank() && !valid, leftToRight = true,
        keyboard = KeyboardOptions(keyboardType = KeyboardType.Uri),
    )
    Field(
        token, { token = it }, stringResource(R.string.ha_token),
        help = stringResource(if (hasToken) R.string.ha_token_saved else R.string.ha_token_help),
        leftToRight = true,
        keyboard = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
        transformation = PasswordVisualTransformation(),
    )
    Note(stringResource(R.string.http_help))
    if (state.running) {
        Badge(
            stringResource(R.string.ha_testing),
            MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer,
        )
    }
    TestResult(state.result)
    MainButton(
        stringResource(R.string.ha_save_test),
        {
            viewModel.saveAndTestConnection(url, token)
            token = ""
        },
        Modifier.fillMaxWidth(), enabled = valid && (hasToken || token.isNotBlank()) && !state.running,
    )
    if (hasToken || !config.haUrl.isNullOrBlank()) SideButton(
        stringResource(R.string.ha_disconnect), { removing = true }, Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.error,
    )
    if (removing) Ask(
        stringResource(R.string.ha_disconnect_question), stringResource(R.string.delete),
        onConfirm = {
            viewModel.disconnect()
            url = ""
            token = ""
            removing = false
        },
        onDismiss = { removing = false },
    )
}
