package app.farman.actions

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import app.farman.core.ActionResult
import app.farman.core.Command
import app.farman.core.Preparation
import app.farman.core.PreparedAction
import kotlinx.coroutines.CancellationException
import java.util.concurrent.atomic.AtomicBoolean

internal class SimpleAction(
    override val summary: String,
    override val needsConfirmation: Boolean = false,
    private val block: suspend () -> ActionResult,
) : PreparedAction {
    private val started = AtomicBoolean()

    /** Runs once: a double tap on "yes" must not send a message twice. */
    override suspend fun run(): ActionResult {
        if (!started.compareAndSet(false, true)) return failed("این دستور قبلاً اجرا شده است.")
        return try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed("انجام نشد. دوباره امتحان کنید.")
        }
    }
}

internal fun ready(summary: String, needsConfirmation: Boolean = false, block: suspend () -> ActionResult) =
    Preparation.Ready(SimpleAction(summary, needsConfirmation, block))

internal fun done(message: String) = ActionResult(true, message)
internal fun failed(message: String) = ActionResult(false, message)

internal class Screens(private val context: Context) {
    /** Opens the first of [intents] that some app accepts. */
    fun open(vararg intents: Intent): Boolean = intents.any { intent ->
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    fun canOpen(intent: Intent): Boolean = intent.resolveActivity(context.packageManager) != null

    fun isInstalled(packageName: String): Boolean = try {
        context.packageManager.getPackageInfo(packageName, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }
}

/**
 * Decides when to ask for permissions. The caller prepares the same command again after asking, so a permission
 * that is still missing then was refused.
 */
internal class PermissionGate(private val context: Context) {
    private var waiting: Command? = null
    private val offered = mutableSetOf<String>()

    @Synchronized
    fun notAnswered() {
        waiting = null
    }

    fun has(permission: String) = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    /**
     * Null when [command] can go on. Without [required] it cannot work at all; [optional] is asked for once, after
     * which the command falls back to letting the user press the last button.
     */
    @Synchronized
    fun check(
        command: Command,
        required: List<String>,
        optional: List<String>,
        rationale: String,
        refused: String,
    ): Preparation? {
        val askedJustNow = waiting == command
        waiting = null
        val missing = required.filterNot(::has)
        if (missing.isNotEmpty() && askedJustNow) return Preparation.Failed(refused)
        val ask = missing + optional.filterNot { has(it) || it in offered }
        if (ask.isEmpty()) return null
        offered += ask
        if (missing.isNotEmpty()) waiting = command
        return Preparation.NeedsPermission(ask, rationale)
    }
}
