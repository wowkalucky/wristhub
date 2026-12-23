package ua.wristhub.core.backup

import ua.wristhub.core.HttpReq
import ua.wristhub.core.HttpTransport
import java.net.URLDecoder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DriveRestTest {
    private class Fake(vararg replies: Pair<Int, String>) : HttpTransport {
        val reqs = mutableListOf<HttpReq>()
        private val q = ArrayDeque(replies.toList())
        override fun execute(req: HttpReq): Pair<Int, String> { reqs += req; return q.removeFirst() }
    }

    private fun drive(f: Fake) = DriveRest(f) { "t" }
    private fun url(r: HttpReq) = URLDecoder.decode(r.url, "UTF-8")

    @Test fun folderFoundByName() {
        val f = Fake(200 to """{"files":[{"id":"F1","name":"WristHub"},{"id":"F2","name":"WristHub"}]}""")
        assertEquals("F1", drive(f).folder("WristHub"))
        val r = f.reqs.single()
        assertEquals("GET", r.method)
        assertTrue(r.url.startsWith("https://www.googleapis.com/drive/v3/files?"))
        assertTrue("name='WristHub' and mimeType='application/vnd.google-apps.folder' and trashed=false" in url(r), url(r))
        assertEquals("Bearer t", r.headers["Authorization"])
    }

    @Test fun folderCreatedWhenMissing() {
        val f = Fake(200 to """{"files":[]}""", 200 to """{"id":"NEW"}""")
        assertEquals("NEW", drive(f).folder("WristHub"))
        val r = f.reqs[1]
        assertEquals("POST", r.method); assertTrue(r.url.startsWith("https://www.googleapis.com/drive/v3/files"))
        assertEquals("""{"name":"WristHub","mimeType":"application/vnd.google-apps.folder"}""", r.body)
        assertEquals("application/json; charset=UTF-8", r.headers["Content-Type"])
    }

    @Test fun listInFolder() {
        val f = Fake(200 to """{"files":[{"id":"a","name":"wristhub-2026-12-23.json","size":"1234"},{"id":"b","name":"x"}]}""")
        assertEquals(listOf(DriveFile("a", "wristhub-2026-12-23.json", 1234), DriveFile("b", "x", null)), drive(f).list("F"))
        val u = url(f.reqs.single())
        assertTrue("'F' in parents and trashed=false" in u, u)
        assertTrue("fields=files(id,name,size)" in u, u); assertTrue("pageSize=1000" in u, u)
    }

    @Test fun createMultipart() {
        val f = Fake(200 to """{"id":"X"}""")
        assertEquals("X", drive(f).create("F", "wristhub-2026-12-23.json", "{\"a\":1}"))
        val r = f.reqs.single()
        assertEquals("POST", r.method)
        assertEquals("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id", r.url)
        val ct = r.headers["Content-Type"]!!
        assertTrue(ct.startsWith("multipart/related; boundary="))
        val b = ct.substringAfter("boundary=")
        val body = r.body!!
        assertTrue("--$b" in body && body.trimEnd().endsWith("--$b--"))
        assertTrue("\"parents\":[\"F\"]" in body); assertTrue("\"name\":\"wristhub-2026-12-23.json\"" in body); assertTrue("{\"a\":1}" in body)
    }

    @Test fun updateUsesOverride() {
        val f = Fake(200 to """{"id":"ID"}""")
        drive(f).update("ID", "txt")
        val r = f.reqs.single()
        assertEquals("POST", r.method); assertEquals("https://www.googleapis.com/upload/drive/v3/files/ID?uploadType=media", r.url)
        assertEquals("PATCH", r.headers["X-HTTP-Method-Override"]); assertEquals("txt", r.body)
    }

    @Test fun downloadMedia() {
        val f = Fake(200 to "content")
        assertEquals("content", drive(f).download("ID"))
        assertEquals("https://www.googleapis.com/drive/v3/files/ID?alt=media", f.reqs.single().url)
    }

    @Test fun deleteFile() {
        val f = Fake(204 to "")
        drive(f).delete("ID")
        assertEquals("DELETE", f.reqs.single().method); assertEquals("https://www.googleapis.com/drive/v3/files/ID", f.reqs.single().url)
    }

    @Test fun accountEmail() {
        val f = Fake(200 to """{"user":{"emailAddress":"a@x"}}""")
        assertEquals("a@x", drive(f).account())
        assertTrue("fields=user(emailAddress)" in url(f.reqs.single()))
        assertNull(drive(Fake(500 to "")).account())
    }

    @Test fun authErrors() {
        assertTrue(assertFailsWith<DriveError> { drive(Fake(401 to "")).list("F") }.auth)
        assertTrue(!assertFailsWith<DriveError> { drive(Fake(500 to "")).list("F") }.auth)
        assertTrue(assertFailsWith<DriveError> { drive(Fake(403 to """{"error":{"message":"Request had insufficient authentication scopes."}}""")).list("F") }.auth)
        assertTrue(!assertFailsWith<DriveError> { drive(Fake(403 to """{"error":{"message":"rate limit"}}""")).list("F") }.auth)
    }
}
