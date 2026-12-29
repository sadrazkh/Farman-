package app.farman.nlu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NameMatcherTest {
    private val matcher = NameMatcher()
    private fun names(query: String, vararg names: String) = matcher.rank(query, names.toList()).map { it.name }
    private fun score(query: String, name: String) = matcher.rank(query, listOf(name)).firstOrNull()?.score ?: 0.0

    @Test fun `exact is one and comes first`() {
        val hits = matcher.rank("علی", listOf("علیرضا", "علی رضایی", "علی", "مریم"))
        assertEquals("علی", hits[0].name)
        assertEquals(2, hits[0].index)
        assertEquals(1.0, hits[0].score, 0.0)
        assertEquals(listOf("علی", "علی رضایی", "علیرضا"), hits.map { it.name })
    }

    @Test fun `Arabic letters and ZWNJ do not matter`() {
        assertEquals(1.0, score("علی", "علي"), 0.0)
        assertTrue(score("علی رضا", "علیرضا") > 0.9)
        assertTrue(score("امیرحسین", "امیر‌حسین") > 0.9)
    }

    @Test fun `spelling confusions`() {
        for ((q, n) in listOf("سابر" to "صابر", "رظا" to "رضا", "تاهره" to "طاهره", "قلامی" to "غلامی", "ارش" to "آرش", "رضائی" to "رضایی"))
            assertTrue("$q $n", score(q, n) > 0.9)
    }

    @Test fun `titles and possessives`() {
        assertTrue(score("آقای رضایی", "رضایی") > 0.9)
        assertTrue(score("رضایی", "مهندس رضایی") > 0.9)
        assertTrue(score("علی جان", "علی") > 0.9)
        assertTrue(score("دکتر احمدی", "Dr. احمدی") > 0.9)
        assertTrue(score("مامانم", "مامان") > 0.9)
        assertTrue(score("بابام", "بابا ❤️") > 0.9)
        assertTrue(score("مامان", "مادر") > 0.8)
        assertEquals("only the title is known", "دکتر", names("دکتر", "دکتر احمدی", "دکتر").first())
    }

    @Test fun `other script`() {
        for ((q, n) in listOf(
            "علی" to "Ali", "رضا" to "Reza", "مریم" to "Maryam", "محمد" to "Mohammad", "حسین" to "Hossein", "حسن" to "Hassan",
            "فاطمه" to "Fatemeh", "زهرا" to "Zahra", "سارا" to "Sara", "شیرین" to "Shirin", "مهدی" to "Mehdi", "یوسف" to "Yousef",
            "نوید" to "Navid", "قاسم" to "Ghasem", "خسرو" to "Khosro", "امید" to "Omid", "مسعود" to "Masoud", "آرش" to "Arash",
            "علی رضایی" to "Ali Rezaei", "سعید" to "saeed", "داوود" to "Davood", "مژگان" to "Mozhgan", "چنگیز" to "Changiz",
            "اصغر" to "Asghar", "کاوه" to "Kaveh", "پریسا" to "Parisa", "وحید" to "Vahid", "یاسمن" to "Yasaman",
        )) {
            assertTrue("$q $n ${score(q, n)}", score(q, n) >= 0.8)
            assertTrue("$n $q", score(n, q) >= 0.8)
        }
    }

    @Test fun `script tells Hassan from Hossein`() {
        assertEquals("Hossein", names("حسین", "Hassan", "Hossein").first())
        assertEquals("Hassan", names("حسن", "Hossein", "Hassan").first())
    }

    @Test fun `different people are dropped`() {
        for ((q, n) in listOf(
            "علی" to "رضا", "علی رضایی" to "علی محمدی", "حسن" to "حسین", "احمد" to "حمید", "محمد" to "محمود", "احمدی" to "محمدی",
            "رضا" to "علیرضا", "علی" to "Lily", "علی" to "Reza", "سارا" to "Sahar", "مریم" to "Karim", "علی" to "",
        )) assertEquals("$q $n", 0.0, score(q, n), 0.0)
    }

    @Test fun `small mistakes and beginnings are guesses`() {
        assertTrue(score("کریمیی", "کریمی") in 0.5..0.8)
        assertTrue(score("ابراهمی", "ابراهیمی") in 0.5..0.8)
        assertTrue(score("محمد", "محمدحسین") in 0.5..0.8)
        assertTrue("less than the name asked for", score("علی رضایی", "علی") in 0.5..0.8)
    }

    @Test fun `devices and rooms`() {
        assertEquals("چراغ آشپزخانه", names("چراغ آشپزخونه", "چراغ حیاط", "چراغ آشپزخانه").first())
        assertTrue(score("چراغ‌ها", "چراغ") > 0.9)
        assertEquals(emptyList<String>(), names("چراغ حیاط", "چراغ آشپزخانه"))
    }

    @Test fun `ranker for the other modules`() {
        val rank: (String, List<String>) -> List<Pair<Int, Double>> = matcher.asRanker()
        assertEquals(listOf(1 to 1.0), rank("مریم", listOf("علی", "مریم")))
        assertEquals(emptyList<Pair<Int, Double>>(), rank("", listOf("علی")))
        assertEquals(emptyList<Pair<Int, Double>>(), rank("مریم", emptyList()))
    }
}
