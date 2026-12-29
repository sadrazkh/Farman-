package app.farman.core

/** Carries out some kinds of [Command]. Nothing visible to the outside world may happen in [prepare]. */
interface CommandHandler {
    fun canHandle(command: Command): Boolean
    suspend fun prepare(command: Command): Preparation

    /** The user cancelled while a [Preparation.NeedsPermission] was open: the permission was not refused. */
    fun permissionNotAnswered() {}
}

sealed interface Preparation {
    data class Ready(val action: PreparedAction) : Preparation

    /** Ask Android for [permissions] (manifest names), then call prepare again with the same command. */
    data class NeedsPermission(val permissions: List<String>, val rationale: String) : Preparation

    /** More than one match, e.g. two contacts called Ali. The chosen option's command is prepared next. */
    data class Choose(val prompt: String, val options: List<Option>) : Preparation

    /**
     * Something is missing, e.g. the SMS text. The user's answer (voice or typed) goes through [complete].
     * [aboutPerson] when a contact's name is expected, so that names are listened for.
     */
    data class NeedsInput(
        val prompt: String,
        val aboutPerson: Boolean = false,
        val complete: (String) -> Command,
    ) : Preparation

    /** [message] is Persian and says what the user can do about it. */
    data class Failed(val message: String) : Preparation
}

data class Option(val label: String, val detail: String?, val command: Command)

interface PreparedAction {
    /** Persian, shown and read aloud before running, e.g. "تماس با علی رضایی، 0912…". */
    val summary: String

    /** True for what costs money, reaches another person or cannot be undone. */
    val needsConfirmation: Boolean

    /** Must not throw for expected failures; report them in the result. */
    suspend fun run(): ActionResult
}

/** [message] is a short Persian sentence, suitable for reading aloud. */
data class ActionResult(val ok: Boolean, val message: String)
