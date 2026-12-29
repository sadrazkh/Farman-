package app.farman.nlu

import org.junit.Assert.assertTrue
import org.junit.Test

class HeldOutTest {
    @Test fun first() = check(HeldOut.cases)
    @Test fun second() = check(HeldOut.second)
    @Test fun third() = check(HeldOut.third)
    @Test fun fourth() = check(HeldOut.fourth)

    private fun check(cases: List<Case>) {
        val wrong = failures(cases)
        assertTrue("${wrong.size} of ${cases.size} wrong:\n" + wrong.joinToString("\n"), wrong.isEmpty())
    }
}
