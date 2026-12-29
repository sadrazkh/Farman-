package app.farman.ui.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.farman.core.ActionResult
import app.farman.core.HaEntity
import app.farman.core.HomeConfig
import app.farman.core.HomeConfigStore
import app.farman.core.HomeController
import app.farman.core.HomeDevice
import app.farman.core.HomeMethod
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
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
