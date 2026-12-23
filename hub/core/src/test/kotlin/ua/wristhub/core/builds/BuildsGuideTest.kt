package ua.wristhub.core.builds

import ua.wristhub.core.boxes.BoxesGuide
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BuildsGuideTest {
    @Test fun sectionsInOrderAndFilled() {
        assertEquals(listOf("about", "plan", "expenses", "deals", "rates", "forecast", "calendar", "watch", "backup"), BuildsGuide.help.map { it.id })
        BuildsGuide.help.forEach { assertTrue(it.title.isNotBlank() && it.paragraphs.isNotEmpty() && it.paragraphs.all { p -> p.isNotBlank() }, it.id) }
    }

    @Test fun ratesAndForecastAreSpelledOut() {
        val all = BuildsGuide.help.flatMap { it.paragraphs }.joinToString(" ")
        assertTrue("НБУ" in all && "Франківськ" in all && "Коломия" in all && "≈" in all && "зекономлено" in all, all)
    }

    @Test fun noViberAnywhere() {
        val texts = (BuildsGuide.help + BoxesGuide.help).flatMap { listOf(it.title) + it.paragraphs }
        assertFalse(texts.any { it.contains("Viber", ignoreCase = true) }, texts.filter { it.contains("Viber") }.toString())
    }

    @Test fun guideCallsItBudovy() {
        val text = BuildsGuide.help.flatMap { listOf(it.title) + it.paragraphs }.joinToString(" ")
        assertTrue("Будови" in text, text); assertFalse("Ремонти" in text || "Ремонтів" in text || "Ремонтах" in text, text)
    }
}
