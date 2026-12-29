package app.farman.home

import app.farman.core.AcFan
import app.farman.core.AcMode
import app.farman.core.Command
import kotlin.math.floor
import org.json.JSONObject

/** Applies an air conditioner command to a climate entity, one service call per setting. */
internal class HomeAssistantClimate(private val home: HomeAssistant, private val entityId: String) {
    private val done = mutableListOf<String>()

    /** Returns what was done, as a Persian sentence. */
    suspend fun apply(command: Command.AirConditioner): String {
        try {
            if (command.power == false) {
                home.entity(entityId)
                home.call(DOMAIN, "turn_off", entityId)
                return "کولر خاموش شد."
            }
            change(command)
        } catch (e: HomeException) {
            throw if (done.isEmpty()) e else HomeException("${done.joinToString("، ")}؛ ولی بقیه نشد: ${e.message}")
        }
        return done.joinToString("، ", postfix = ".")
    }

    private suspend fun change(command: Command.AirConditioner) {
        var entity = home.entity(entityId)
        val wasOff = entity.state == "off"
        val mode = command.mode
        if (mode != null) {
            val name = pick(entity, "hvac_modes", mode.names) ?: throw HomeException("این کولر حالت ${mode.fa} ندارد.")
            home.call(DOMAIN, "set_hvac_mode", entityId, "hvac_mode" to name)
            done += "کولر روی حالت ${mode.fa} رفت"
        } else if (command.power == true || wasOff) {
            home.call(DOMAIN, "turn_on", entityId)
            done += "کولر روشن شد"
        }
        if (command.temperature != null || command.temperatureDelta != null) {
            // Many units report no target temperature while they are off.
            if (command.temperature == null && entity.attributes.target == null && done.isNotEmpty()) {
                entity = home.entity(entityId)
            }
            setTemperature(entity.attributes, command)
        }
        command.fan?.let { fan ->
            val name = pick(entity, "fan_modes", fan.names)
                ?: throw HomeException("سرعت باد این کولر را نمی‌شود روی «${fan.fa}» گذاشت.")
            home.call(DOMAIN, "set_fan_mode", entityId, "fan_mode" to name)
            done += "باد روی «${fan.fa}» رفت"
        }
        command.swing?.let { on ->
            val name = pick(entity, "swing_modes", if (on) SWING_ON else SWING_OFF)
                ?: throw HomeException("چرخش پرهٔ این کولر از اینجا تنظیم نمی‌شود.")
            home.call(DOMAIN, "set_swing_mode", entityId, "swing_mode" to name)
            done += if (on) "پره می‌چرخد" else "پره ایستاد"
        }
    }

    private suspend fun setTemperature(attributes: JSONObject, command: Command.AirConditioner) {
        val base = command.temperature?.toDouble() ?: attributes.target
            ?: throw HomeException("دمای فعلی کولر معلوم نیست. بگویید روی چند درجه بگذارمش.")
        val lowest = attributes.number("min_temp") ?: 16.0
        val highest = attributes.number("max_temp") ?: 30.0
        val wanted = (base + (command.temperatureDelta ?: 0)).coerceIn(lowest, maxOf(lowest, highest))
        val number: Number = if (wanted == floor(wanted)) wanted.toInt() else wanted
        home.call(DOMAIN, "set_temperature", entityId, "temperature" to number)
        done += "دما روی ${number.fa()} درجه رفت"
    }

    /** The entity's own spelling of the first of [names] it offers; if it lists nothing, the usual name. */
    private fun pick(entity: HomeAssistant.Entity, attribute: String, names: List<String>): String? {
        val list = entity.attributes.optJSONArray(attribute) ?: return names.first()
        val offered = List(list.length()) { list.optString(it) }
        return names.firstNotNullOfOrNull { name -> offered.firstOrNull { it.equals(name, ignoreCase = true) } }
    }

    private val JSONObject.target get() = number("temperature")

    private fun JSONObject.number(name: String) = optDouble(name).takeIf { !it.isNaN() }

    private val AcMode.names
        get() = when (this) {
            AcMode.AUTO -> listOf("auto", "heat_cool")
            AcMode.COOL -> listOf("cool")
            AcMode.HEAT -> listOf("heat")
            AcMode.DRY -> listOf("dry")
            AcMode.FAN -> listOf("fan_only")
        }

    private val AcFan.names
        get() = when (this) {
            AcFan.AUTO -> listOf("auto")
            AcFan.LOW -> listOf("low", "quiet", "silent", "min", "minimum", "level1", "1")
            AcFan.MEDIUM -> listOf("medium", "mid", "middle", "med", "level2", "2")
            AcFan.HIGH -> listOf("high", "max", "maximum", "strong", "turbo", "level3", "3")
        }

    private companion object {
        const val DOMAIN = "climate"
        val SWING_ON = listOf("on", "vertical", "both", "swing", "full", "auto")
        val SWING_OFF = listOf("off", "stop", "stopped", "fixed")
    }
}
