package app.farman.actions

import android.content.Context
import app.farman.core.Command
import app.farman.core.CommandHandler
import app.farman.core.Preparation
import java.time.ZonedDateTime

data class PhoneOptions(val confirmCalls: Boolean = true)

/**
 * Everything the phone itself can do; air conditioners and other home devices belong to another handler.
 *
 * `rank` compares a spoken name with a list of names: index and score 0..1, best first, 1.0 = exact, implausible
 * ones left out.
 */
class PhoneCommandHandler internal constructor(
    context: Context,
    private val rank: (query: String, names: List<String>) -> List<Pair<Int, Double>>,
    options: suspend () -> PhoneOptions,
    private val phoneBook: PhoneBook,
    sms: SmsGateway,
    now: () -> ZonedDateTime,
) : CommandHandler {

    constructor(
        context: Context,
        rank: (query: String, names: List<String>) -> List<Pair<Int, Double>>,
        options: suspend () -> PhoneOptions = { PhoneOptions() },
    ) : this(
        context.applicationContext,
        rank,
        options,
        AndroidPhoneBook(context.applicationContext),
        AndroidSmsGateway(context.applicationContext),
        ZonedDateTime::now,
    )

    private val people = PeopleActions(context, rank, options, phoneBook, sms)
    private val apps = AppActions(context, rank)
    private val device = DeviceActions(context, now)

    override fun canHandle(command: Command): Boolean =
        command !is Command.AirConditioner && command !is Command.Device && command !is Command.Unknown

    /** Contacts whose own name holds an "و" and was therefore taken for several people. Empty without contacts access. */
    suspend fun joinedContacts(commands: List<Command>, spoken: String): List<JoinedContact> =
        if (commands.size < 2) emptyList() else joinedContacts(commands, spoken, phoneBook.people(), rank)

    /** Such a call only opens the dialler. */
    fun isEmergency(command: Command): Boolean = command is Command.Call && people.isEmergency(command.who)

    override fun permissionNotAnswered() = people.permissionNotAnswered()

    override suspend fun prepare(command: Command): Preparation = when (command) {
        is Command.Call -> people.call(command)
        is Command.SendMessage -> people.message(command)
        is Command.SetAlarm -> device.alarm(command)
        is Command.SetTimer -> device.timer(command)
        is Command.Remind -> device.remind(command)
        Command.ShowAlarms -> device.showAlarms()
        is Command.OpenApp -> apps.open(command)
        is Command.Flashlight -> device.flashlight(command)
        is Command.Volume -> device.volume(command)
        is Command.Brightness -> device.brightness(command)
        is Command.Media -> device.media(command)
        is Command.Navigate -> device.navigate(command)
        is Command.WebSearch -> device.search(command)
        is Command.OpenSettings -> device.settings(command)
        Command.TakePhoto -> device.takePhoto()
        is Command.Ask -> device.answer(command)
        is Command.Unclear -> Preparation.Choose(
            command.prompt, command.options.map { it.copy(detail = it.detail ?: device.describe(it.command)) },
        )
        is Command.Incomplete -> Preparation.NeedsInput(command.prompt, complete = command.complete)
        is Command.AirConditioner, is Command.Device, is Command.Unknown ->
            Preparation.Failed("این دستور را نمی‌توانم انجام بدهم.")
    }
}
