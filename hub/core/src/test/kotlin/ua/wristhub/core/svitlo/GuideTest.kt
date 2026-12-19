package ua.wristhub.core.svitlo

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import ua.wristhub.core.svitlo.GuideTarget.*

class GuideTest {
    @Test fun stepsInSpecOrder() {
        assertEquals(listOf(RING, LEGEND, TODAY, TOMORROW, REFRESH, SETTINGS, CALENDAR, SHORTCUT, HELP), Guide.steps.map { it.target })
    }

    @Test fun everyStepHasTextAndValidHelpLink() {
        val ids = Guide.help.map { it.id }.toSet()
        Guide.steps.forEach {
            assertTrue(it.title.isNotBlank() && it.body.isNotBlank(), it.target.name)
            assertTrue(it.helpId in ids, "${it.target} → ${it.helpId}")
        }
    }

    @Test fun helpSectionsInOrder() {
        assertEquals(listOf("about", "setup", "ring", "days", "refresh", "watch", "calendar", "shortcut", "trouble"), Guide.help.map { it.id })
        assertEquals("ring", Guide.help.single { it.id == "ring" }.illustration)
        assertEquals("rows", Guide.help.single { it.id == "days" }.illustration)
        Guide.help.forEach { assertTrue(it.title.isNotBlank() && it.paragraphs.isNotEmpty() && it.paragraphs.all { p -> p.isNotBlank() }, it.id) }
    }

    @Test fun troubleCoversErrorTexts() {
        val text = Guide.help.single { it.id == "trouble" }.paragraphs.joinToString("\n")
        listOf("not-found", "network", "http", "nodata").forEach { assertTrue(ScreenModel.errorText(it)!! in text, it) }
    }

    @Test fun autoShowRule() {
        assertTrue(Guide.shouldAutoShow(0))
        assertFalse(Guide.shouldAutoShow(Guide.VERSION))
        assertFalse(Guide.shouldAutoShow(Guide.VERSION + 1))
    }

    @Test fun demoHasPastFutureWithTailAndOpenTomorrow() {
        listOf(LocalDate.of(2026, 12, 15), LocalDate.of(2027, 3, 28)).forEach { d ->
            val days = Guide.demoDays(d)
            assertEquals(listOf(d.toString(), d.plusDays(1).toString()), days.map { it.date })
            val today = days[0]
            assertTrue(today.outages.any { it.to <= Guide.DEMO_NOW_MIN }, "past")
            assertTrue(today.outages.any { it.from > Guide.DEMO_NOW_MIN && today.tailEnd(it) > it.to }, "future with tail")
            days.forEach { day -> day.maybe.forEach { m -> assertTrue(day.outages.none { it.from < m.to && m.from < it.to }, "overlap") } }
            val rows = DayPlan.rows(days[1].outages, days[1].maybe)
            assertTrue(rows.last().openEnded && rows.last().lightMinutes > 0, "open tomorrow")
        }
    }
}
