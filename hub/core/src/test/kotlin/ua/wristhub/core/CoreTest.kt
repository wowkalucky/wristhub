package ua.wristhub.core

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FakeTransport(var result: Pair<Int, String>? = 200 to "ok") : HttpTransport {
    val calls = mutableListOf<HttpReq>()
    override fun execute(req: HttpReq): Pair<Int, String> {
        calls += req
        return result ?: throw IOException("offline")
    }
}

class EnvelopeTest {
    @Test fun roundTrip() {
        val e = Envelope(1, "svitlo", "7", "ping", buildJsonObject { put("a", 1) })
        val back = Envelope.parse(e.encode())!!
        assertEquals(e, back)
        assertEquals("ping.res", back.reply(JsonObject(emptyMap())).type)
        assertEquals("7", back.reply(JsonObject(emptyMap())).id)
    }

    @Test fun garbage() {
        assertNull(Envelope.parse("{bad"))
        assertNull(Envelope.parse(null))
        assertNull(Envelope.parse("""{"v":2,"app":"a","id":"1","type":"t","payload":{}}"""))
        assertNull(Envelope.parse("""{"v":1,"app":"a","type":"t","payload":{}}"""))
    }
}

class RelayTest {
    private val cache = InMemoryResponseCache()

    @Test fun deniedHostNeverHitsNetwork() {
        val t = FakeTransport()
        val res = HttpRelay(t, cache) { 1000L }.execute("svitlo", setOf("be-svitlo.oe.if.ua"), HttpReq("GET", "https://evil.example/x"))
        assertEquals("denied", res.error)
        assertTrue(t.calls.isEmpty())
    }

    @Test fun successIsCachedAndServedWhenOffline() {
        val t = FakeTransport(200 to "body1")
        var now = 1000L
        val relay = HttpRelay(t, cache) { now }
        val req = HttpReq("GET", "https://be-svitlo.oe.if.ua/x")
        val first = relay.execute("svitlo", setOf("be-svitlo.oe.if.ua"), req)
        assertEquals(HttpRes(200, "body1", 1000L, false, null), first)
        t.result = null
        now = 5000L
        val second = relay.execute("svitlo", setOf("be-svitlo.oe.if.ua"), req)
        assertEquals(HttpRes(200, "body1", 1000L, true, null), second)
    }

    @Test fun offlineWithoutCache() {
        val res = HttpRelay(FakeTransport(null), cache) { 1L }.execute("svitlo", setOf("be-svitlo.oe.if.ua"), HttpReq("GET", "https://be-svitlo.oe.if.ua/y"))
        assertEquals("network", res.error)
    }

    @Test fun serverErrorIsNotCached() {
        val t = FakeTransport(500 to "oops")
        val relay = HttpRelay(t, cache) { 1L }
        val req = HttpReq("GET", "https://be-svitlo.oe.if.ua/z")
        assertEquals(500, relay.execute("svitlo", setOf("be-svitlo.oe.if.ua"), req).code)
        t.result = null
        assertEquals("network", relay.execute("svitlo", setOf("be-svitlo.oe.if.ua"), req).error)
    }
}

class RouterTest {
    private class Echo : HubModule {
        override val app = "echo"
        override val allowedHosts = setOf("be-svitlo.oe.if.ua")
        override fun handle(env: Envelope, ctx: HubContext, reply: (JsonObject) -> Unit) = reply(env.payload)
    }

    private fun router(t: FakeTransport = FakeTransport()) =
        Router(listOf(Echo()), HubContext(HttpRelay(t, InMemoryResponseCache()) { 42L }))

    @Test fun dispatchesToModule() {
        val out = mutableListOf<String>()
        router().dispatch("""{"v":1,"app":"echo","id":"1","type":"echo","payload":{"n":3}}""") { out += it }
        val r = Envelope.parse(out.single())!!
        assertEquals("echo.res", r.type)
        assertEquals(3, r.payload["n"]!!.jsonPrimitive.int)
    }

    @Test fun envelopeAppMustMatchSendingWatchApp() {
        val out = mutableListOf<String>()
        // Wear Engine hands every message to every app's receiver: the one for "svitlo" must stay silent on an "echo" message
        // (its reply would beat the right one to the watch) and must not run it under its own allowlist.
        router().dispatch("""{"v":1,"app":"echo","id":"1","type":"http","payload":{"url":"https://be-svitlo.oe.if.ua/a"}}""", peerApp = "svitlo") { out += it }
        assertEquals(emptyList(), out)
        out.clear()
        router().dispatch("""{"v":1,"app":"echo","id":"2","type":"echo","payload":{"n":1}}""", peerApp = "echo") { out += it }
        assertEquals("echo.res", Envelope.parse(out.single())!!.type)
    }

    @Test fun unknownApp() {
        val out = mutableListOf<String>()
        router().dispatch("""{"v":1,"app":"nope","id":"1","type":"ping","payload":{}}""") { out += it }
        assertEquals("unknown-app", Envelope.parse(out.single())!!.payload["error"]!!.jsonPrimitive.content)
    }

    @Test fun garbageGetsNoReply() {
        val out = mutableListOf<String>()
        router().dispatch("{bad") { out += it }
        assertTrue(out.isEmpty())
    }

    @Test fun pingIsAnsweredForAnyKnownApp() {
        val out = mutableListOf<String>()
        router().dispatch("""{"v":1,"app":"echo","id":"9","type":"ping","payload":{"pad":"aaaa"}}""") { out += it }
        val r = Envelope.parse(out.single())!!
        assertEquals("ping.res", r.type)
        assertEquals(4, r.payload["received"]!!.jsonPrimitive.int)
    }

    @Test fun genericHttpUsesModuleAllowlist() {
        val t = FakeTransport(200 to "hello")
        val out = mutableListOf<String>()
        val r = router(t)
        r.dispatch("""{"v":1,"app":"echo","id":"2","type":"http","payload":{"method":"GET","url":"https://be-svitlo.oe.if.ua/a"}}""") { out += it }
        r.dispatch("""{"v":1,"app":"echo","id":"3","type":"http","payload":{"method":"GET","url":"https://other.host/a"}}""") { out += it }
        val ok = Envelope.parse(out[0])!!.payload
        assertEquals(200, ok["code"]!!.jsonPrimitive.int)
        assertEquals("hello", ok["body"]!!.jsonPrimitive.content)
        assertEquals("denied", Envelope.parse(out[1])!!.payload["error"]!!.jsonPrimitive.content)
        assertEquals(1, t.calls.size)
    }
}
