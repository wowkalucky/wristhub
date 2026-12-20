package ua.wristhub.core.remonty

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame

/** Objects as tabs: hidden ones leave the tabs (data stays), the order is the owner's. */
class ObjectsTest {
    private val r = Remonty(objects = listOf(Obj("a", "Квартира"), Obj("b", "Комора"), Obj("c", "Паркінг")), categories = Defaults.categories())

    @Test fun oldFilesHaveEveryObjectShown() {
        val old = RemontyCodec.encode(r).replace(",\"hidden\":false", "").replace("\"hidden\":false,", "")
        assertFalse(RemontyCodec.decode(old)!!.objects.any { it.hidden })
    }

    @Test fun hiddenObjectLeavesTheTabsAndTheScope() {
        val h = Objects.setHidden(r, "a", true)!!
        assertEquals(listOf("b", "c"), Objects.tabs(h).map { it.id })
        assertEquals(3, h.objects.size, "the data stays")
        assertEquals("b", RemontyScope.current(h, "a"), "a hidden remembered object gives way to the first shown")
        assertEquals("c", RemontyScope.current(h, "c"))
    }

    @Test fun theLastShownObjectCannotBeHidden() {
        val two = Objects.setHidden(Objects.setHidden(r, "a", true)!!, "b", true)!!
        assertNull(Objects.setHidden(two, "c", true))
        assertEquals(listOf("c"), Objects.tabs(two).map { it.id })
        assertEquals(listOf("a", "c"), Objects.tabs(Objects.setHidden(two, "a", false)!!).map { it.id })
    }

    @Test fun moveUpAndDown() {
        assertEquals(listOf("b", "a", "c"), Objects.move(r, "b", -1).objects.map { it.id })
        assertEquals(listOf("a", "c", "b"), Objects.move(r, "b", +1).objects.map { it.id })
        assertSame(r, Objects.move(r, "a", -1), "already first")
        assertSame(r, Objects.move(r, "c", +1), "already last")
    }

    @Test fun dragToAPlace() {
        assertEquals(listOf("c", "a", "b"), Objects.moveTo(r, "c", 0).objects.map { it.id })
        assertEquals(listOf("b", "c", "a"), Objects.moveTo(r, "a", 2).objects.map { it.id })
        assertEquals(listOf("b", "c", "a"), Objects.moveTo(r, "a", 9).objects.map { it.id }, "past the end — last")
        assertSame(r, Objects.moveTo(r, "b", 1))
    }
}
