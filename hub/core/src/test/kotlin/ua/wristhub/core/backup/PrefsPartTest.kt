package ua.wristhub.core.backup

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class PrefsPartTest {
    @Test fun secretsNeverPass() = assertEquals(JsonObject(emptyMap()), PrefsPart.encode("boxes", mapOf("email" to "x", "password" to "y", "consumer" to "z")))

    @Test fun unknownKeysDropped() =
        assertEquals(setOf("mode"), PrefsPart.encode("svitlo", mapOf("mode" to "q", "days" to "…", "fetchedAt" to 1L)).keys)

    @Test fun typedRoundTrip() {
        val m = mapOf("kolesa" to true, "order" to "a,b")
        assertEquals(m, PrefsPart.decode(PrefsPart.encode("lab", m)))
        val r = PrefsPart.decode(PrefsPart.encode("calendar", mapOf("reminder" to 30, "enabled" to false)))!!
        assertIs<Int>(r["reminder"]); assertEquals(30, r["reminder"]); assertEquals(false, r["enabled"])
        val big = PrefsPart.decode(PrefsPart.encode("tarify", mapOf("meters" to 5_000_000_000L)))!!["meters"]
        assertIs<Long>(big); assertEquals(5_000_000_000L, big)
    }

    @Test fun nullsSkipped() = assertEquals(emptySet(), PrefsPart.encode("svitlo", mapOf("queue" to null)).keys)

    @Test fun brokenIsNull() {
        assertNull(PrefsPart.decode(JsonPrimitive("x")))
        assertNull(PrefsPart.decode(JsonObject(mapOf("k" to JsonPrimitive(1)))))
    }
}
