package app.farman.core

import kotlinx.coroutines.flow.Flow

/** Full state sent to an air conditioner; infrared remotes always send everything. */
data class AcState(
    val power: Boolean = true,
    val temperature: Int = 24,
    val mode: AcMode = AcMode.COOL,
    val fan: AcFan = AcFan.AUTO,
    val swing: Boolean = false,
)

/** Alternating mark/space durations in microseconds, starting with a mark. */
data class IrFrame(val carrierHz: Int, val pattern: List<Int>)

data class AcBrand(val id: String, val nameFa: String, val note: String? = null)

enum class HomeMethod { NONE, INFRARED, HOME_ASSISTANT, WEBHOOK }

/** [aliases] are other spoken names. Which target fields are used depends on [method]. */
data class HomeDevice(
    val id: String,
    val name: String,
    val aliases: List<String> = emptyList(),
    val room: String? = null,
    val method: HomeMethod = HomeMethod.HOME_ASSISTANT,
    val entityId: String? = null,
    val onUrl: String? = null,
    val offUrl: String? = null,
)

data class HomeConfig(
    val acMethod: HomeMethod = HomeMethod.NONE,
    val acBrandId: String? = null,
    val acEntityId: String? = null,
    /** May contain {power} {temp} {mode} {fan} {swing}. */
    val acWebhookUrl: String? = null,
    val haUrl: String? = null,
    val haToken: String? = null,
    val devices: List<HomeDevice> = emptyList(),
)

data class HaEntity(val id: String, val name: String)

interface HomeConfigStore {
    val config: Flow<HomeConfig>
    suspend fun update(transform: (HomeConfig) -> HomeConfig)
}

/** What the settings screen needs besides the stored configuration. */
interface HomeController {
    val hasInfrared: Boolean
    val acBrands: List<AcBrand>

    /** Sends "on, 24°, cool" with [brandId] so the user can see whether their unit reacts. */
    suspend fun testInfrared(brandId: String, power: Boolean): ActionResult
    suspend fun testHomeAssistant(url: String, token: String): ActionResult

    /** climate, switch, light, fan and input_boolean entities; empty on failure. */
    suspend fun listEntities(url: String, token: String): List<HaEntity>
}
