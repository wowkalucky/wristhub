package ua.wristhub.core.tarify

import kotlin.test.Test
import kotlin.test.assertTrue

class TarifyGuideTest {
    @Test fun sectionsFilled() = TarifyGuide.help.forEach { assertTrue(it.title.isNotBlank() && it.paragraphs.isNotEmpty() && it.paragraphs.all { p -> p.isNotBlank() }, it.id) }
    @Test fun explainsSourcesAndZones() {
        val all = TarifyGuide.help.flatMap { it.paragraphs }.joinToString(" ")
        assertTrue("pret.com.ua" in all && "двозонн" in all && "ПДВ" in all && "газ" in all, all)
    }
}
