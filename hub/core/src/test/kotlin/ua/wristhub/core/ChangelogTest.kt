package ua.wristhub.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ChangelogTest {
    private val md = """
        # Changelog
        intro text

        ## 0.3.0 — 2026-12-20
        - C

        ## 0.2.1 — 2026-12-11
        - B1
        - B2

        ## 0.2.0
        - A
    """.trimIndent()

    @Test fun sectionOfOneVersion() {
        assertEquals("- B1\n- B2", Changelog.section(md, "0.2.1"))
        assertEquals("- A", Changelog.section(md, "0.2.0"))
        assertNull(Changelog.section(md, "0.9"))
    }

    @Test fun everythingNewerThanLastSeenUpToCurrent() {
        assertEquals(listOf("0.3.0" to "- C", "0.2.1" to "- B1\n- B2"), Changelog.between(md, "0.2.0", "0.3.0"))
        assertEquals(listOf("0.2.1" to "- B1\n- B2"), Changelog.between(md, "0.2.0", "0.2.1"))
        assertEquals(emptyList(), Changelog.between(md, "0.3.0", "0.3.0"))
    }
}
