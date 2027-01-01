package ua.wristhub.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class ReorderTest {
    @Test fun movesDownAndUp() {
        assertEquals(listOf("b", "c", "a"), Reorder.moveTo(listOf("a", "b", "c"), 0, 2))
        assertEquals(listOf("c", "a", "b"), Reorder.moveTo(listOf("a", "b", "c"), 2, 0))
    }
    @Test fun clampsAndKeepsWhenSame() {
        val l = listOf("a", "b")
        assertEquals(listOf("b", "a"), Reorder.moveTo(l, 0, 9))
        assertSame(l, Reorder.moveTo(l, 1, 1))
        assertSame(l, Reorder.moveTo(l, -1, 0))
    }
}
