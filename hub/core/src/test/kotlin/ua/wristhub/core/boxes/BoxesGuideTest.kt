package ua.wristhub.core.boxes

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BoxesGuideTest {
    @Test fun sectionsInOrderAndFilled() {
        assertEquals(listOf("about", "month", "cabinet", "widget", "watch", "report", "trouble"), BoxesGuide.help.map { it.id })
        BoxesGuide.help.forEach { assertTrue(it.title.isNotBlank() && it.paragraphs.isNotEmpty() && it.paragraphs.all { p -> p.isNotBlank() }, it.id) }
    }

    @Test fun updateStrategyIsSpelledOut() {
        val all = BoxesGuide.help.flatMap { it.paragraphs }.joinToString(" ")
        // The numbers the help promises are the ones the code uses.
        assertTrue("6 годин" in all && "3 години" in all && "30 хвилин" in all, all)
    }
}
