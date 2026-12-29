package app.farman

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.farman.core.Command
import app.farman.nlu.PersianCommandParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The app must not suggest a sentence it does not understand. */
@RunWith(RobolectricTestRunner::class)
class ExamplesTest {
    private val resources = ApplicationProvider.getApplicationContext<Context>().resources
    private val parser = PersianCommandParser()

    private fun commands(array: Int) = resources.getStringArray(array).associateWith { parser.parse(it).commands }

    @Test fun everyExampleIsUnderstoodAsItsCategory() {
        val expected = mapOf<Int, (Command) -> Boolean>(
            R.array.examples to { true },
            R.array.help_calls_items to { it is Command.Call },
            R.array.help_messages_items to { it is Command.SendMessage },
            R.array.help_time_items to {
                it is Command.SetAlarm || it is Command.SetTimer || it is Command.Ask || it is Command.Remind ||
                    it is Command.ShowAlarms
            },
            R.array.help_phone_items to { it !is Command.Device && it !is Command.OpenApp && it !is Command.WebSearch },
            R.array.help_apps_items to { it is Command.OpenApp || it is Command.Navigate || it is Command.WebSearch },
            R.array.help_home_items to { it is Command.AirConditioner || it is Command.Device },
        )
        val wrong = expected.flatMap { (array, fits) ->
            commands(array).filterValues { found ->
                // "به علی و مریم پیامک بده" is one message for each of them.
                found.isEmpty() || found.any { it is Command.Unknown || !fits(it) } ||
                    (found.size > 1 && found.any { it !is Command.SendMessage })
            }.map { "${it.key}: ${it.value}" }
        }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    @Test fun theSentenceWithTwoCommandsHoldsTwo() {
        val sentence = resources.getString(R.string.help_intro).substringAfter('«').substringBefore('»')
        val found = parser.parse(sentence).commands
        assertEquals(found.toString(), 2, found.size)
        assertTrue(found.toString(), found.none { it is Command.Unknown })
    }
}
