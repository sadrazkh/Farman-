package app.farman

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.view.accessibility.AccessibilityManager
import app.farman.actions.ContactSource
import app.farman.actions.JoinedContact
import app.farman.actions.PhoneCommandHandler
import app.farman.actions.PhoneOptions
import app.farman.assistant.AssistantController
import app.farman.assistant.AssistantTexts
import app.farman.assistant.Speaker
import app.farman.core.Command
import app.farman.core.CommandHandler
import app.farman.core.CommandParser
import app.farman.core.HomeConfigStore
import app.farman.core.HomeController
import app.farman.core.SpeechEngine
import app.farman.data.DataStoreSettings
import app.farman.data.SettingsStore
import app.farman.data.TtsSpeaker
import app.farman.home.HomeModule
import app.farman.nlu.NameMatcher
import app.farman.nlu.PersianCommandParser
import app.farman.speech.TinyAsrEngine
import app.farman.ui.inPersian
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first

/** Every dependency of the app. [create] is the only place that knows the other modules' classes. */
class AppGraph(
    val speech: SpeechEngine,
    val parser: CommandParser,
    val handlers: List<CommandHandler>,
    val homeStore: HomeConfigStore,
    val homeController: HomeController,
    val settings: SettingsStore,
    val speaker: Speaker,
    val texts: AssistantTexts,
    /** For work that must outlive a screen. */
    val processScope: CoroutineScope,
    private val contactNames: suspend () -> List<String> = { emptyList() },
    private val joinedContacts: suspend (List<Command>, String) -> List<JoinedContact> = { _, _ -> emptyList() },
    private val isEmergency: (Command) -> Boolean = { false },
    private val microphoneAllowed: () -> Boolean = { true },
    private val screenReaderOn: () -> Boolean = { false },
    private val phoneInUse: () -> Boolean = { false },
) {
    /**
     * One conversation for the whole process, so that a message still being sent when the activity is closed can
     * report its result when the user returns.
     */
    val assistant by lazy {
        AssistantController(
            processScope, processScope, speech, parser, handlers, speaker, texts,
            spokenReplies = { settings.settings.first().spokenReplies },
            microphoneAllowed = microphoneAllowed,
            screenReaderOn = screenReaderOn,
            phoneInUse = phoneInUse,
            hints = ::hints,
            joinedContacts = joinedContacts,
            isEmergency = isEmergency,
        )
    }

    private val screens = mutableSetOf<Any>()

    /** [screen] identifies one opened window; for a moment there can be two, when the app is closed and reopened. */
    fun shown(screen: Any) {
        screens += screen
        assistant.setForeground(true)
    }

    fun hidden(screen: Any) {
        screens -= screen
        assistant.setForeground(screens.isNotEmpty())
    }

    /** The user closed the app: open questions are dropped, a command already running finishes by itself. */
    fun closed(screen: Any) {
        hidden(screen)
        if (screens.isEmpty()) assistant.close()
    }

    /**
     * Words the recogniser should expect, likeliest first. Only a few: a whole phone book would make all of them
     * equally unlikely. They stay on the phone.
     */
    private suspend fun hints(): List<String> {
        val devices = homeStore.config.first().devices.flatMap { listOf(it.name) + it.aliases + listOfNotNull(it.room) }
        return (COMMAND_WORDS + devices.take(MAX_DEVICE_HINTS) + contactNames())
            .filter { it.isNotBlank() }.distinct().take(MAX_HINTS)
    }

    companion object {
        fun create(context: Context): AppGraph {
            val rank = NameMatcher().asRanker()
            val settings = DataStoreSettings(context)
            val contacts = ContactSource(context)
            val home = HomeModule(context, rank)
            // One instance each for the whole process: the phone handler remembers which permissions it asked for.
            val phone = PhoneCommandHandler(context, rank) { PhoneOptions(settings.settings.first().confirmCalls) }
            val accessibility = context.getSystemService(AccessibilityManager::class.java)
            val audio = context.getSystemService(AudioManager::class.java)
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
            return AppGraph(
                speech = TinyAsrEngine(context),
                parser = PersianCommandParser(),
                handlers = listOf(home.handler, phone),
                homeStore = home.configStore,
                homeController = home.controller,
                settings = settings,
                speaker = TtsSpeaker(context, scope),
                texts = context.assistantTexts(),
                processScope = scope,
                contactNames = { contacts.names(MAX_HINTS) },
                joinedContacts = phone::joinedContacts,
                isEmergency = phone::isEmergency,
                microphoneAllowed = {
                    context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                },
                screenReaderOn = { accessibility?.isTouchExplorationEnabled == true },
                phoneInUse = { audio != null && audio.mode != AudioManager.MODE_NORMAL },
            )
        }

        private const val MAX_HINTS = 20
        private const val MAX_DEVICE_HINTS = 8

        /** Common in commands and easily misheard. */
        private val COMMAND_WORDS = listOf("چراغ قوه", "کولر", "پیامک", "تایمر")

        private fun Context.assistantTexts(): AssistantTexts = with(inPersian()) {
            AssistantTexts(
                nothingHeard = getString(R.string.say_nothing_heard),
                notUnderstood = getString(R.string.say_not_understood),
                negated = getString(R.string.say_negated),
                notSupported = getString(R.string.say_not_supported),
                failed = getString(R.string.say_failed),
                cancelled = getString(R.string.say_cancelled),
                maybeDone = getString(R.string.say_maybe_done),
                microphoneMissing = getString(R.string.say_microphone_missing),
                microphoneFailed = getString(R.string.say_microphone_failed),
                modelFailed = getString(R.string.say_model_failed),
                unclearYesNo = getString(R.string.say_unclear_yes_no),
                unclearChoice = getString(R.string.say_unclear_choice),
                continueQuestion = getString(R.string.say_continue),
                oneOrSeveral = getString(R.string.one_or_several),
                oneContact = getString(R.string.one_contact),
                separateContacts = getString(R.string.separate_contacts),
            )
        }
    }
}
