package app.farman.home

import app.farman.core.AcFan
import app.farman.core.AcMode
import app.farman.core.Command
import kotlin.math.floor
import kotlin.math.round
import org.json.JSONObject

/** Applies an air conditioner command to a climate entity, one service call per setting. */
internal class HomeAssistantClimate(private val home: HomeAssistant, private val entityId: String) {
    private val done = mutableListOf<String>()

    /** Returns what was done, as a Persian sentence. */
    suspend fun apply(command: Command.AirConditioner): String {
        try {
            if (command.power == false) {
                turnOff(home.entity(entityId))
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
        // "unknown": a unit that never reports back, after a restart of Home Assistant.
        val wasOff = entity.state == "off" || entity.state == "unknown"
        val mode = command.mode
        if (mode != null) {
            val name = pick(entity, "hvac_modes", mode.names) ?: throw HomeException("این کولر حالت ${mode.fa} ندارد.")
            home.call(DOMAIN, "set_hvac_mode", entityId, "hvac_mode" to name)
            done += "کولر روی حالت ${mode.fa} رفت"
        } else if (command.power == true || wasOff) {
            turnOn(entity, wasOff)
        }
        if (command.temperature != null || command.temperatureDelta != null) {
            // The target and its limits depend on the mode, and many units report none while they are off.
            if (done.isNotEmpty()) entity = home.entity(entityId)
            setTemperature(entity, command)
        }
        command.fan?.let { fan ->
            val name = pick(entity, "fan_modes", fan.names)?.takeIf { entity.supports(FAN_MODE) }
                ?: throw HomeException("سرعت باد این کولر را نمی‌شود روی «${fan.fa}» گذاشت.")
            home.call(DOMAIN, "set_fan_mode", entityId, "fan_mode" to name)
            done += "باد روی «${fan.fa}» رفت"
        }
        command.swing?.let { on ->
            val name = pick(entity, "swing_modes", if (on) SWING_ON else SWING_OFF)?.takeIf { entity.supports(SWING_MODE) }
                ?: throw HomeException("چرخش پرهٔ این کولر از اینجا تنظیم نمی‌شود.")
            home.call(DOMAIN, "set_swing_mode", entityId, "swing_mode" to name)
            done += if (on) "پره می‌چرخد" else "پره ایستاد"
        }
    }

    private suspend fun turnOn(entity: HomeAssistant.Entity, wasOff: Boolean) {
        val mode = if (entity.supports(TURN_ON)) null else entity.firstOffered("hvac_modes", ON_MODES)
        when {
            mode == null -> {
                home.call(DOMAIN, "turn_on", entityId)
                done += "کولر روشن شد"
            }
            // Choosing a mode would replace the one it is running in.
            !wasOff -> done += "کولر روشن است"
            else -> {
                home.call(DOMAIN, "set_hvac_mode", entityId, "hvac_mode" to mode)
                done += "کولر روشن شد"
            }
        }
    }

    private suspend fun turnOff(entity: HomeAssistant.Entity) {
        val mode = if (entity.supports(TURN_OFF)) null else entity.firstOffered("hvac_modes", listOf("off"))
        if (mode == null) home.call(DOMAIN, "turn_off", entityId)
        else home.call(DOMAIN, "set_hvac_mode", entityId, "hvac_mode" to mode)
    }

    private suspend fun setTemperature(entity: HomeAssistant.Entity, command: Command.AirConditioner) {
        val attributes = entity.attributes
        if (!entity.supports(TARGET_TEMPERATURE or TARGET_RANGE)) throw HomeException("دمای این کولر از اینجا تنظیم نمی‌شود.")
        // Given a single temperature, units that want a lowest and a highest one may do nothing and still say "done".
        // After a change of mode the answer may still describe the old one.
        val wantsRange = (command.mode == null || command.mode == AcMode.AUTO) &&
            attributes.target == null && attributes.number("target_temp_high") != null
        if (wantsRange || !entity.supports(TARGET_TEMPERATURE)) {
            throw HomeException("این کولر در این حالت یک بازهٔ دما می‌خواهد، نه یک دما. حالت سرمایش یا گرمایش را هم بگویید.")
        }
        if ((attributes.number("min_temp") ?: 0.0) >= FAHRENHEIT) {
            throw HomeException("هوم اسیستنت دما را با فارنهایت می‌گیرد. واحد دما را در تنظیماتش سلسیوس کنید.")
        }
        val base = command.temperature?.toDouble() ?: attributes.target
            ?: throw HomeException("دمای فعلی کولر معلوم نیست. بگویید روی چند درجه بگذارمش.")
        val lowest = attributes.number("min_temp") ?: 16.0
        val highest = attributes.number("max_temp") ?: 30.0
        val wanted = (base + (command.temperatureDelta ?: 0)).toStep(attributes.number("target_temp_step"))
            .coerceIn(lowest, maxOf(lowest, highest))
        val number: Number = if (wanted == floor(wanted)) wanted.toInt() else wanted
        home.call(DOMAIN, "set_temperature", entityId, "temperature" to number)
        done += "دما روی ${number.fa()} درجه رفت"
    }

    /** The entity's own spelling of the first of [names] it offers; if it lists nothing, the usual name. */
    private fun pick(entity: HomeAssistant.Entity, attribute: String, names: List<String>): String? {
        if (entity.attributes.optJSONArray(attribute) == null) return names.first()
        return entity.firstOffered(attribute, names)
    }

    private fun HomeAssistant.Entity.firstOffered(attribute: String, names: List<String>): String? {
        val list = attributes.optJSONArray(attribute) ?: return null
        val offered = List(list.length()) { list.optString(it) }
        return names.firstNotNullOfOrNull { name -> offered.firstOrNull { it.equals(name, ignoreCase = true) } }
    }

    /** Home Assistant passes on what the unit cannot set, and the unit then rounds it its own way or ignores it. */
    private fun Double.toStep(step: Double?): Double {
        if (step == null || step <= 0) return this
        return round(round(this / step) * step * 100) / 100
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

        // ClimateEntityFeature
        const val TARGET_TEMPERATURE = 1
        const val TARGET_RANGE = 2
        const val FAN_MODE = 8
        const val SWING_MODE = 32
        const val TURN_OFF = 128
        const val TURN_ON = 256

        /** A lowest temperature that no Celsius unit has. */
        const val FAHRENHEIT = 40.0

        val ON_MODES = listOf("cool", "heat_cool", "auto", "dry", "fan_only", "heat")
        val SWING_ON = listOf("on", "vertical", "both", "swing", "full", "auto")
        val SWING_OFF = listOf("off", "stop", "stopped", "fixed")
    }
}
