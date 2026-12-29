package app.farman.home

import app.farman.core.AcState
import app.farman.core.ActionResult
import app.farman.core.Command
import app.farman.core.CommandHandler
import app.farman.core.HomeConfig
import app.farman.core.HomeDevice
import app.farman.core.HomeMethod
import app.farman.core.Option
import app.farman.core.Preparation
import app.farman.core.PreparedAction
import app.farman.ir.AcProtocols
import kotlinx.coroutines.flow.first

internal class HomeCommandHandler(
    private val store: HomeStore,
    private val infrared: Infrared,
    private val http: HttpClient,
    private val finder: DeviceFinder,
) : CommandHandler {
    override fun canHandle(command: Command) = command is Command.AirConditioner || command is Command.Device

    override suspend fun prepare(command: Command): Preparation {
        val config = store.config.first()
        return try {
            when (command) {
                is Command.AirConditioner -> airConditioner(config, command)
                is Command.Device -> device(config, command)
                else -> throw HomeException("این کار مربوط به خانه نیست.")
            }
        } catch (e: HomeException) {
            Preparation.Failed(e.message)
        }
    }

    private suspend fun airConditioner(config: HomeConfig, command: Command.AirConditioner): Preparation {
        if (command.copy(room = null) == Command.AirConditioner()) throw HomeException("نگفتی با کولر چه کار کنم.")
        cooler(config, command)?.let { return it }
        val action = when (config.acMethod) {
            HomeMethod.NONE -> throw HomeException("کولر هنوز تنظیم نشده. در تنظیمات > خانه بگویید چطور کنترلش کنم.")
            HomeMethod.INFRARED -> byInfrared(config, command)
            HomeMethod.HOME_ASSISTANT -> {
                val home = homeAssistant(config)
                val entity = config.acEntityId.orFail("کولر هوم اسیستنت انتخاب نشده. در تنظیمات > خانه انتخابش کنید.")
                Action(describe(command)) { attempt { HomeAssistantClimate(home, entity).apply(command) } }
            }
            HomeMethod.WEBHOOK -> byWebhook(config, command)
        }
        return Preparation.Ready(action)
    }

    /** An evaporative cooler is a relay: it answers if there is no air conditioner, or if it is in the named room. */
    private fun cooler(config: HomeConfig, command: Command.AirConditioner): Preparation? {
        val room = command.room
        var coolers = finder.coolers(config.devices, room)
        if (config.acMethod != HomeMethod.NONE) {
            coolers = if (room == null) emptyList() else coolers.filter { finder.isInRoom(it, room) }
        }
        if (coolers.isEmpty()) return null
        val on = command.power
        if (on == null || command != Command.AirConditioner(power = on, room = room)) {
            throw HomeException("این کولر فقط روشن و خاموش می‌شود؛ دما، حالت و سرعت باد ندارد.")
        }
        return choose(config, coolers, on, "کدام کولر؟")
    }

    private suspend fun byInfrared(config: HomeConfig, command: Command.AirConditioner): PreparedAction {
        infrared.problem?.let { throw HomeException(it) }
        val protocol = config.acBrandId?.let(AcProtocols::byId)
            .orFail("مدل کولر انتخاب نشده. در تنظیمات > خانه مدلش را انتخاب کنید.")
        val target = { last: AcState? -> last.with(command, protocol.temperatures) }
        return Action(describe(command, target(store.lastAcState()))) {
            if (infrared.send(protocol, target)) ActionResult(true, SENT) else ActionResult(false, SEND_FAILED)
        }
    }

    private suspend fun byWebhook(config: HomeConfig, command: Command.AirConditioner): PreparedAction {
        val template = config.acWebhookUrl.orFail("آدرس وب‌هوک کولر وارد نشده. در تنظیمات > خانه واردش کنید.")
        val off = command.power == false
        val needed = listOf(
            Triple(Webhook.POWER, command.power != null, "روشن و خاموش"),
            Triple(Webhook.TEMPERATURE, !off && (command.temperature ?: command.temperatureDelta) != null, "دما"),
            Triple(Webhook.MODE, !off && command.mode != null, "حالت"),
            Triple(Webhook.FAN, !off && command.fan != null, "سرعت باد"),
            Triple(Webhook.SWING, !off && command.swing != null, "چرخش پره"),
        )
        needed.firstOrNull { (placeholder, wanted) -> wanted && placeholder !in template }?.let { (placeholder, _, what) ->
            throw HomeException("آدرس وب‌هوک کولر $what را نمی‌فرستد. در تنظیمات > خانه $placeholder را به آدرس اضافه کنید.")
        }
        val target = { last: AcState? -> last.with(command, WEBHOOK_TEMPERATURES) }
        val summary = describe(command, target(store.lastAcState()))
        return Action(summary) {
            attempt {
                val state = target(store.lastAcState())
                Webhook(http).call(Webhook.fill(template, state))
                store.saveAcState(state)
                "انجام شد: $summary."
            }
        }
    }

    private fun device(config: HomeConfig, command: Command.Device): Preparation {
        if (config.devices.isEmpty()) {
            throw HomeException("هنوز وسیله‌ای برای خانه تعریف نشده. در تنظیمات > خانه «${command.name}» را اضافه کنید.")
        }
        val found = finder.find(config.devices, command.name, command.room)
        if (found.devices.isEmpty()) {
            val where = command.room?.let { " در $it" }.orEmpty()
            throw HomeException("وسیله‌ای به اسم «${command.name}»$where پیدا نکردم. اسم‌ها را در تنظیمات > خانه ببینید.")
        }
        val prompt = if (found.sure) "کدام ${command.name}؟" else "«${command.name}» پیدا نشد. منظورتان این است؟"
        return choose(config, found.devices, command.on, prompt, ask = !found.sure)
    }

    private fun choose(
        config: HomeConfig,
        devices: List<HomeDevice>,
        on: Boolean,
        prompt: String,
        ask: Boolean = false,
    ): Preparation {
        if (devices.size == 1 && !ask) return Preparation.Ready(switch(config, devices.single(), on))
        // The id, because two devices may have the same name.
        return Preparation.Choose(prompt, devices.map { Option(it.name, it.room, Command.Device(it.id, on)) })
    }

    private fun switch(config: HomeConfig, device: HomeDevice, on: Boolean): PreparedAction {
        val label = listOfNotNull(device.name, device.room?.takeIf { it.isNotBlank() && it !in device.name }).joinToString(" ")
        val verb = if (on) "روشن" else "خاموش"
        val run: suspend () -> Unit = when (device.method) {
            HomeMethod.HOME_ASSISTANT -> {
                val home = homeAssistant(config)
                val entity = device.entityId
                    .orFail("برای «${device.name}» وسیله‌ای از هوم اسیستنت انتخاب نشده. در تنظیمات > خانه انتخابش کنید.")
                suspend {
                    home.entity(entity) // the service call also "succeeds" for an entity that is missing or not connected
                    if (entity.startsWith("climate.")) HomeAssistantClimate(home, entity).apply(Command.AirConditioner(power = on))
                    else home.switch(entity, on)
                }
            }
            HomeMethod.WEBHOOK -> {
                val address = (if (on) device.onUrl else device.offUrl)
                    .orFail("آدرس $verb کردن «${device.name}» وارد نشده. در تنظیمات > خانه واردش کنید.")
                suspend { Webhook(http).call(address) }
            }
            HomeMethod.NONE, HomeMethod.INFRARED ->
                throw HomeException("روش کنترل «${device.name}» مشخص نشده. در تنظیمات > خانه انتخابش کنید.")
        }
        return Action("$verb کردن $label") {
            attempt {
                run()
                "$label $verb شد."
            }
        }
    }

    private fun homeAssistant(config: HomeConfig): HomeAssistant {
        val url = config.haUrl.orFail("آدرس هوم اسیستنت وارد نشده. در تنظیمات > خانه واردش کنید.")
        val token = config.haToken.orFail("توکن هوم اسیستنت وارد نشده. در تنظیمات > خانه واردش کنید.")
        return HomeAssistant(http, url, token)
    }

    /** With [state], relative wishes are shown as the temperature they lead to. */
    private fun describe(command: Command.AirConditioner, state: AcState? = null): String {
        if (command.power == false) return "خاموش کردن کولر"
        val parts = mutableListOf<String>()
        val delta = command.temperatureDelta
        when {
            state != null && (command.temperature != null || delta != null) -> parts += "دمای ${state.temperature.fa()} درجه"
            command.temperature != null -> parts += "دمای ${(command.temperature!! + (delta ?: 0)).fa()} درجه"
            delta != null -> parts += "${kotlin.math.abs(delta).fa()} درجه ${if (delta < 0) "کمتر" else "بیشتر"}"
        }
        command.mode?.let { parts += "حالت ${it.fa}" }
        command.fan?.let { parts += "باد ${it.fa}" }
        command.swing?.let { parts += if (it) "چرخش پره روشن" else "چرخش پره خاموش" }
        val settings = parts.joinToString("، ")
        return when {
            parts.isEmpty() -> "روشن کردن کولر"
            command.power == true -> "روشن کردن کولر، $settings"
            else -> "کولر: $settings"
        }
    }

    private fun <T : Any> T?.orFail(message: String): T =
        this?.takeIf { it !is String || it.isNotBlank() } ?: throw HomeException(message)

    private class Action(override val summary: String, private val work: suspend () -> ActionResult) : PreparedAction {
        /** Nothing here costs money, reaches another person or cannot be undone. */
        override val needsConfirmation = false

        override suspend fun run() = work()
    }

    private companion object {
        val WEBHOOK_TEMPERATURES = 16..30
    }
}
