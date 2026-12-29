package app.farman.ui.info

import androidx.annotation.ArrayRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.farman.R
import app.farman.ui.Note
import app.farman.ui.Page
import app.farman.ui.Panel
import app.farman.ui.SectionTitle

/** Tapping an example puts it in the text field of the main screen; it is not carried out. */
@Composable
fun HelpScreen(onBack: () -> Unit, onExample: (String) -> Unit) = Page(stringResource(R.string.help_title), onBack) {
    Text(stringResource(R.string.help_intro), style = MaterialTheme.typography.bodyLarge)
    Examples(stringResource(R.string.help_calls), R.array.help_calls_items, onExample)
    Examples(stringResource(R.string.help_messages), R.array.help_messages_items, onExample)
    Examples(stringResource(R.string.help_time), R.array.help_time_items, onExample)
    Examples(stringResource(R.string.help_phone), R.array.help_phone_items, onExample)
    Examples(stringResource(R.string.help_apps), R.array.help_apps_items, onExample)
    Examples(stringResource(R.string.help_home), R.array.help_home_items, onExample)
    Note(stringResource(R.string.help_home_note))
    SectionTitle(stringResource(R.string.help_answers))
    Text(stringResource(R.string.help_answers_body), style = MaterialTheme.typography.bodyLarge)
}

@Composable
private fun Examples(title: String, @ArrayRes items: Int, onExample: (String) -> Unit) {
    val action = stringResource(R.string.example_action)
    SectionTitle(title)
    Panel {
        stringArrayResource(items).forEachIndexed { index, item ->
            if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)
            Text(
                item,
                Modifier
                    .fillMaxWidth()
                    .clickable(onClickLabel = action, role = Role.Button) { onExample(item) }
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 20.dp, vertical = 10.dp)
                    .wrapContentHeight(Alignment.CenterVertically),
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }
}
