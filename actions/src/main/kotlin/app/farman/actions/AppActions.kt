package app.farman.actions

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import app.farman.core.Command
import app.farman.core.Option
import app.farman.core.Preparation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Opens other apps by the name the user says. */
internal class AppActions(private val context: Context, private val rank: NameRanker) {
    private class Installed(val label: String, val component: ComponentName)

    private val screens = Screens(context)

    suspend fun open(command: Command.OpenApp): Preparation {
        val spoken = command.name.trim()
        if (spoken.isEmpty()) return Preparation.NeedsInput("کدام برنامه را باز کنم؟") { Command.OpenApp(it) }

        val installed = withContext(Dispatchers.IO) { installedApps() }
        // Options of an earlier question carry the package name, because labels are not unique.
        installed.firstOrNull { it.component.packageName == spoken }?.let { return launch(it) }

        val known = AppCatalog.find(spoken)
        if (known != null) {
            known.packages.firstNotNullOfOrNull { wanted ->
                installed.firstOrNull { it.component.packageName == wanted }
            }?.let { return launch(it) }
            known.standard?.let { standard ->
                return ready("باز کردن $spoken") {
                    if (screens.open(standard())) done("$spoken باز شد.")
                    else failed("برنامه‌ای برای «$spoken» روی این گوشی پیدا نشد.")
                }
            }
        }

        val named = installed.flatMap { app ->
            (listOf(app.label) + AppCatalog.namesOf(app.component.packageName)).map { it to app }
        }
        val contenders = rank(spoken, named.map { it.first }).contenders()
            // A known app that is not installed must not turn into a similar sounding one.
            .filter { known == null || it.second >= SAME_NAME }
            .map { named[it.first].second }
            .distinctBy { it.component.packageName }
        return when {
            contenders.size == 1 -> launch(contenders.single())
            contenders.isNotEmpty() -> Preparation.Choose(
                "کدام برنامه را باز کنم؟",
                contenders.take(MAX_OPTIONS).map { Option(it.label, null, Command.OpenApp(it.component.packageName)) },
            )
            known != null -> Preparation.Failed("«$spoken» روی این گوشی نصب نیست.")
            else -> Preparation.Failed("برنامه‌ای به نام «$spoken» پیدا نشد. نام دیگرش را بگویید.")
        }
    }

    private fun launch(app: Installed): Preparation = ready("باز کردن ${app.label}") {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(app.component)
            .addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        if (screens.open(intent)) done("${app.label} باز شد.") else failed("${app.label} باز نشد.")
    }

    private fun installedApps(): List<Installed> {
        val packages = context.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return packages.queryIntentActivities(launcher, 0)
            .filter { it.activityInfo.packageName != context.packageName }
            .map { Installed(it.loadLabel(packages).toString(), ComponentName(it.activityInfo.packageName, it.activityInfo.name)) }
    }

    private companion object {
        const val MAX_OPTIONS = 8
        const val SAME_NAME = 0.95
    }
}
