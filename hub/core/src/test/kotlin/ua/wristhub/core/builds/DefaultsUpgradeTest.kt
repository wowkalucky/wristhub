package ua.wristhub.core.builds

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class DefaultsUpgradeTest {
    @Test fun newDataHasForeman() {
        val ids = Defaults.categories().map { it.id }
        assertTrue("foreman" in ids)
        assertEquals(ids.indexOf("design") + 1, ids.indexOf("foreman"))
        assertEquals("Виконроб", Defaults.categories().first { it.id == "foreman" }.name)
    }

    @Test fun oldDataGetsForemanAfterDesign() {
        val old = Defaults.empty().let { it.copy(categories = it.categories.filter { c -> c.id != "foreman" }) }
        val up = Defaults.upgrade(old)
        val ids = up.categories.map { it.id }
        assertEquals(ids.indexOf("design") + 1, ids.indexOf("foreman"))
        assertEquals(old.categories.size + 1, up.categories.size)
    }

    @Test fun hiddenForemanStaysHidden() {
        val r = Defaults.empty().let { it.copy(categories = it.categories.map { c -> if (c.id == "foreman") c.copy(hidden = true) else c }) }
        assertSame(r, Defaults.upgrade(r))
    }

    @Test fun withoutDesignAppended() {
        val r = Defaults.empty().copy(categories = listOf(Category("work", "Робота")))
        assertEquals(listOf("work", "foreman"), Defaults.upgrade(r).categories.map { it.id })
    }
}
