package ua.wristhub.core.svitlo

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import ua.wristhub.core.Envelope
import ua.wristhub.core.FakeTransport
import ua.wristhub.core.HttpRelay
import ua.wristhub.core.HubContext
import ua.wristhub.core.InMemoryResponseCache
import ua.wristhub.core.Router
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MemSettings(var value: SvitloSettings?) : SettingsStore {
    override fun get() = value
    override fun set(s: SvitloSettings?) { value = s }
}

class SvitloModuleTest {
    private val fixture = javaClass.getResource("/by-queue-6.2.json")!!.readText()

    private fun refresh(settings: SvitloSettings?, t: FakeTransport): JsonObject {
        val router = Router(listOf(SvitloModule(MemSettings(settings))), HubContext(HttpRelay(t, InMemoryResponseCache()) { 777L }))
        val out = mutableListOf<String>()
        router.dispatch("""{"v":1,"app":"svitlo","id":"5","type":"svitlo.refresh","payload":{}}""") { out += it }
        val env = Envelope.parse(out.single())!!
        assertEquals("svitlo.refresh.res", env.type)
        return env.payload
    }

    @Test fun queueModeRequestAndPassthrough() {
        val t = FakeTransport(200 to fixture)
        val p = refresh(SvitloSettings("queue", "6.2", null), t)
        val req = t.calls.single()
        assertEquals("GET", req.method)
        assertEquals("https://be-svitlo.oe.if.ua/schedule-by-queue?queue=6.2", req.url)
        assertEquals(200, p["code"]!!.jsonPrimitive.int)
        assertEquals(fixture, p["body"]!!.jsonPrimitive.content)
        assertEquals(777L, p["fetchedAt"]!!.jsonPrimitive.long)
        assertEquals(false, p["fromCache"]!!.jsonPrimitive.boolean)
        val s = p["settings"]!!.jsonObject
        assertEquals("queue", s["mode"]!!.jsonPrimitive.content)
        assertEquals("6.2", s["queue"]!!.jsonPrimitive.content)
    }

    @Test fun accountModePost() {
        val t = FakeTransport(200 to "{}")
        val p = refresh(SvitloSettings("account", null, "12345678"), t)
        val req = t.calls.single()
        assertEquals("POST", req.method)
        assertEquals("https://be-svitlo.oe.if.ua/schedule-by-search", req.url)
        assertEquals("application/x-www-form-urlencoded", req.headers["Content-Type"])
        assertEquals("accountNumber=12345678&userSearchChoice=pob&address=", req.body)
        assertEquals("12345678", p["settings"]!!.jsonObject["account"]!!.jsonPrimitive.content)
    }

    @Test fun noSettings() {
        val t = FakeTransport()
        val p = refresh(null, t)
        assertEquals(JsonNull, p["settings"])
        assertTrue(t.calls.isEmpty())
    }

    @Test fun networkErrorPassesThroughWithSettings() {
        val p = refresh(SvitloSettings("queue", "6.2", null), FakeTransport(null))
        assertEquals("network", p["error"]!!.jsonPrimitive.content)
        assertEquals("6.2", p["settings"]!!.jsonObject["queue"]!!.jsonPrimitive.content)
    }

    @Test fun validation() {
        assertTrue(SvitloSettings.isValidAccount("12345678"))
        assertTrue(!SvitloSettings.isValidAccount("2602412a"))
        assertTrue(!SvitloSettings.isValidAccount("2602412"))
    }

    @Test fun `fromInput validates the form for each mode`() {
        assertEquals(SvitloSettings("queue", "6.2", null), SvitloSettings.fromInput("queue", " 6.2 "))
        assertEquals(SvitloSettings("queue", "12.1", null), SvitloSettings.fromInput("queue", "12.1"))
        assertEquals(SvitloSettings("account", null, "12345678"), SvitloSettings.fromInput("account", "12345678"))
        for (bad in listOf("", "6", "6.", "6.22", "123.1", "6,2", "a.b")) assertEquals(null, SvitloSettings.fromInput("queue", bad), bad)
        for (bad in listOf("", "1234567", "123456789", "1234567a")) assertEquals(null, SvitloSettings.fromInput("account", bad), bad)
        assertEquals(null, SvitloSettings.fromInput("other", "6.2"))
    }
}
