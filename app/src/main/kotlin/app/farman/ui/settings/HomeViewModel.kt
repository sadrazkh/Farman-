package app.farman.ui.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.farman.R
import app.farman.core.ActionResult
import app.farman.core.HaEntity
import app.farman.core.HomeConfig
import app.farman.core.HomeConfigStore
import app.farman.core.HomeController
import app.farman.core.HomeDevice
import app.farman.core.HomeMethod
import app.farman.home.HomeBackup
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/** Result of the last thing tested; null while nothing was tested. */
data class TestState(val running: Boolean = false, val result: ActionResult? = null)

class HomeViewModel(private val store: HomeConfigStore, private val controller: HomeController) : ViewModel() {
    val config: StateFlow<HomeConfig?> = store.config.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val hasInfrared = controller.hasInfrared
    val brands = controller.acBrands

    /** Position in [brands] of the infrared test in progress. */
    var brandTest by mutableStateOf<Int?>(null)
        private set
    var brandState by mutableStateOf(TestState())
        private set
    var connection by mutableStateOf(TestState())
        private set

    /** Null while loading. */
    var entities by mutableStateOf<List<HaEntity>?>(null)
        private set

    /** The device being edited; kept here so that rotation does not lose what was typed. */
    var device by mutableStateOf(newDevice())

    /** Whether saving or taking back the setup went well, and the text that says so. */
    var backup by mutableStateOf<Pair<Boolean, Int>?>(null)
        private set

    /** Read from a file; replaces the setup once the user agrees. */
    var toRestore by mutableStateOf<HomeConfig?>(null)
        private set

    /** Grows with every restored setup, so that text fields start again from what is stored. */
    var restored by mutableIntStateOf(0)
        private set

    fun update(transform: (HomeConfig) -> HomeConfig) {
        viewModelScope.launch { store.update(transform) }
    }

    fun testBrand(index: Int) {
        if (brandState.running) return // The lamp of the previous frame is still on.
        val brand = brands.getOrNull(index) ?: return
        brandTest = index
        brandState = TestState(running = true)
        viewModelScope.launch {
            brandState = TestState(result = attempt { controller.testInfrared(brand.id, power = true) })
        }
    }

    fun endBrandTest(save: Boolean) {
        val brand = brandTest?.let(brands::getOrNull)
        brandTest = null
        if (save && brand != null) update { it.copy(acMethod = HomeMethod.INFRARED, acBrandId = brand.id) }
    }

    /** An empty [token] keeps the stored one, which is never shown again. */
    fun saveAndTestConnection(url: String, token: String) {
        if (connection.running) return
        connection = TestState(running = true)
        viewModelScope.launch {
            store.update { it.copy(haUrl = url.trim(), haToken = token.trim().ifEmpty { it.haToken }) }
            val usedToken = token.trim().ifEmpty { config.value?.haToken.orEmpty() }
            connection = TestState(result = attempt { controller.testHomeAssistant(url.trim(), usedToken) })
        }
    }

    fun disconnect() {
        connection = TestState()
        update { it.copy(haUrl = null, haToken = null) }
    }

    fun loadEntities() {
        entities = null
        viewModelScope.launch {
            val now = config.value
            val url = now?.haUrl
            val token = now?.haToken
            entities = if (url.isNullOrBlank() || token.isNullOrBlank()) emptyList()
            else try {
                controller.listEntities(url, token)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
        }
    }

    fun edit(existing: HomeDevice?, name: String = "", aliases: List<String> = emptyList()) {
        device = existing ?: newDevice(name, aliases)
    }

    fun saveDevice(changed: HomeDevice) = update { config ->
        val known = config.devices.any { it.id == changed.id }
        config.copy(
            devices = if (known) config.devices.map { if (it.id == changed.id) changed else it }
            else config.devices + changed,
        )
    }

    fun deleteDevice(id: String) = update { config -> config.copy(devices = config.devices.filter { it.id != id }) }

    fun export(write: (String) -> Unit) = withFile(R.string.backup_not_saved) {
        val text = HomeBackup.write(store.config.first())
        withContext(Dispatchers.IO) { write(text) }
        backup = true to R.string.backup_saved
    }

    fun readBackup(read: () -> String) = withFile(R.string.backup_not_read) {
        toRestore = HomeBackup.read(withContext(Dispatchers.IO) { read() })
        if (toRestore == null) backup = false to R.string.backup_not_ours
    }

    fun forgetBackup() {
        toRestore = null
    }

    fun restore() {
        val saved = toRestore ?: return
        toRestore = null
        connection = TestState()
        withFile(R.string.say_failed) {
            store.update { HomeBackup.restore(it, saved) }
            val now = config.first { it?.copy(haToken = null) == saved.copy(haToken = null) }
            restored++
            val needsToken = !saved.haUrl.isNullOrBlank() && now?.haToken == null
            backup = true to if (needsToken) R.string.backup_restored_token else R.string.backup_restored
        }
    }

    fun noFilePicker() {
        backup = false to R.string.backup_no_picker
    }

    /** Files belong to other apps, which can fail in any way. */
    private fun withFile(failed: Int, block: suspend () -> Unit) {
        backup = null
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                backup = false to failed
            }
        }
    }

    private suspend fun attempt(block: suspend () -> ActionResult): ActionResult = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        ActionResult(false, "")
    }
}

private fun newDevice(name: String = "", aliases: List<String> = emptyList()) =
    HomeDevice(id = UUID.randomUUID().toString(), name = name, aliases = aliases)
