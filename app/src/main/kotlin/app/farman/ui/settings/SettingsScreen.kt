package app.farman.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.farman.R
import app.farman.data.Settings
import app.farman.ui.LinkRow
import app.farman.ui.Page
import app.farman.ui.Panel
import app.farman.ui.SectionTitle
import app.farman.ui.SwitchRow

@Composable
fun SettingsScreen(
    settings: Settings,
    voiceAvailable: Boolean,
    onChange: ((Settings) -> Settings) -> Unit,
    onHome: () -> Unit,
    onHelp: () -> Unit,
    onAbout: () -> Unit,
    onBack: () -> Unit,
) = Page(stringResource(R.string.settings_title), onBack) {
    SectionTitle(stringResource(R.string.settings_commands))
    Panel {
        SwitchRow(
            stringResource(R.string.confirm_calls), stringResource(R.string.confirm_calls_body),
            settings.confirmCalls, { on -> onChange { it.copy(confirmCalls = on) } },
        )
        SwitchRow(
            stringResource(R.string.spoken_replies),
            stringResource(if (voiceAvailable) R.string.spoken_replies_body else R.string.spoken_replies_missing),
            settings.spokenReplies && voiceAvailable, { on -> onChange { it.copy(spokenReplies = on) } },
            enabled = voiceAvailable,
        )
        SwitchRow(
            stringResource(R.string.listen_on_open), stringResource(R.string.listen_on_open_body),
            settings.listenOnOpen, { on -> onChange { it.copy(listenOnOpen = on) } },
        )
    }
    SectionTitle(stringResource(R.string.settings_home))
    Panel {
        LinkRow(stringResource(R.string.settings_home_row), stringResource(R.string.settings_home_row_body), onHome)
    }
    SectionTitle(stringResource(R.string.settings_more))
    Panel {
        LinkRow(stringResource(R.string.settings_help), null, onHelp)
        LinkRow(stringResource(R.string.settings_about), null, onAbout)
    }
}
