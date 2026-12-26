package ua.wristhub.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TourTest {
    private val apps = mapOf(
        "kolesa" to (ua.wristhub.core.kolesa.KolesaGuide.tour to ua.wristhub.core.kolesa.KolesaGuide.help),
        "koshel" to (ua.wristhub.core.koshel.KoshelGuide.tour to ua.wristhub.core.koshel.KoshelGuide.help),
        "oseli" to (ua.wristhub.core.oseli.OseliGuide.tour to ua.wristhub.core.oseli.OseliGuide.help),
        "builds" to (ua.wristhub.core.builds.BuildsGuide.tour to ua.wristhub.core.builds.BuildsGuide.help),
        "boxes" to (ua.wristhub.core.boxes.BoxesGuide.tour to ua.wristhub.core.boxes.BoxesGuide.help),
        "tarify" to (ua.wristhub.core.tarify.TarifyGuide.tour to ua.wristhub.core.tarify.TarifyGuide.help),
        "kursy" to (ua.wristhub.core.kursy.KursyGuide.tour to ua.wristhub.core.kursy.KursyGuide.help),
    )

    @Test fun everyStepOpensAnExistingHelpSection() = apps.forEach { (app, th) ->
        val ids = th.second.map { it.id }.toSet()
        th.first.forEach { s -> assertTrue(s.helpId in ids, "$app: ${s.target} → ${s.helpId}") }
    }
    @Test fun targetsAreUniqueAndGuidesEndWithHelp() = apps.forEach { (app, th) ->
        assertEquals(th.first.size, th.first.map { it.target }.toSet().size, app)
        assertEquals("help", th.first.last().target, app)
    }
}
