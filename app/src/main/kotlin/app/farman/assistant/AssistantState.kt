package app.farman.assistant

import app.farman.core.Option
import kotlinx.coroutines.flow.StateFlow

/** Everything the main screen shows. Lives in memory only: after the process dies the assistant starts idle. */
data class AssistantState(
    val phase: Phase = Phase.Idle,
    /** What the user said or typed in this session. */
    val transcript: String = "",
    /** What the recogniser has heard so far; empty when it is not listening. */
    val partial: String = "",
    /** Position in an utterance that held several commands; null for a single one. */
    val step: Step? = null,
    val outcomes: List<Outcome> = emptyList(),
    /** A problem that belongs to no command, such as silence or a microphone in use. */
    val notice: String? = null,
)

data class Step(val number: Int, val total: Int)

enum class OutcomeStatus {
    DONE, FAILED, CANCELLED,

    /** Cancelled after it had started. It cannot be called back; the real outcome replaces this one when known. */
    UNCERTAIN,
}

data class Outcome(
    val status: OutcomeStatus,
    val message: String,
    val title: String? = null,
    /** Failed for want of a permission that only system settings can give. */
    val openSettings: Boolean = false,
)

/** Decides the wording around a command. */
enum class ConfirmKind { CALL, MESSAGE, OTHER }

/** One earlier utterance. Tapping it sends the text through the normal path again, confirmation included. */
data class HistoryItem(val id: Long, val text: String, val ok: Boolean)

/** How a question can be answered by voice at the moment. Tapping and typing always work. */
enum class Voice { SPEAKING, LOADING, LISTENING, WAITING }

sealed interface Phase {
    data object Idle : Phase
    data object LoadingModel : Phase
    data object Listening : Phase

    /** Working out what the command needs; nothing has happened yet. */
    data object Preparing : Phase
    data class Running(val summary: String, val kind: ConfirmKind = ConfirmKind.OTHER) : Phase

    /** Waits for the user. [id] is unique per question, so a late tap cannot answer the next one. */
    sealed interface Question : Phase {
        val id: Long
        val voice: Voice

        /** The last spoken answer was not understood. */
        val unclear: Boolean
    }

    data class Permission(
        override val id: Long,
        val permissions: List<String>,
        val rationale: String,
        /** Android will not show its dialog any more; only system settings can grant it. */
        val blocked: Boolean = false,
    ) : Question {
        override val voice get() = Voice.WAITING
        override val unclear get() = false
    }

    data class Choose(
        override val id: Long,
        val prompt: String,
        val options: List<Option>,
        override val voice: Voice = Voice.WAITING,
        override val unclear: Boolean = false,
    ) : Question

    data class Input(
        override val id: Long,
        val prompt: String,
        override val voice: Voice = Voice.WAITING,
        override val unclear: Boolean = false,
    ) : Question

    data class Confirm(
        override val id: Long,
        val summary: String,
        /** The full text that will be sent, for messages. */
        val message: String? = null,
        val kind: ConfirmKind = ConfirmKind.OTHER,
        /** The microphone was opened by something other than the user, so it does not listen for a "yes" by itself. */
        val byTouch: Boolean = false,
        override val voice: Voice = Voice.WAITING,
        override val unclear: Boolean = false,
    ) : Question

    /** A command did not go through and [remaining] more are waiting. */
    data class Continue(
        override val id: Long,
        val message: String?,
        val remaining: Int,
        override val voice: Voice = Voice.WAITING,
        override val unclear: Boolean = false,
    ) : Question
}

/** Sentences the controller itself produces; the app fills them from string resources. */
data class AssistantTexts(
    val nothingHeard: String,
    val notUnderstood: String,
    val negated: String,
    val notSupported: String,
    val failed: String,
    val cancelled: String,
    val maybeDone: String,
    val microphoneMissing: String,
    val microphoneFailed: String,
    val modelFailed: String,
    val unclearYesNo: String,
    val unclearChoice: String,
    val continueQuestion: String,
    /** Holds a %1$s for the name. */
    val oneOrSeveral: String,
    val oneContact: String,
    val separateContacts: String,
)

/** Reads replies aloud. */
interface Speaker {
    /** False until a Persian voice that works offline has been found. */
    val available: StateFlow<Boolean>

    /** Returns when the text has been spoken, or at once after [stop]. */
    suspend fun speak(text: String)
    fun stop()
}
