package ua.wristhub.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UpdateCheckTest {
    private val json = """{"tag_name":"v0.3.0","html_url":"https://github.com/wowkalucky/wristhub/releases/tag/v0.3.0","body":"Віджет",
        "assets":[{"name":"notes.txt","browser_download_url":"https://github.com/x/notes.txt"},
                  {"name":"wristhub-0.3.0.apk","browser_download_url":"https://github.com/wowkalucky/wristhub/releases/download/v0.3.0/wristhub-0.3.0.apk"}]}"""

    @Test fun parsesLatestRelease() {
        val r = UpdateCheck.parse(json)!!
        assertEquals("0.3.0", r.version)
        assertEquals("https://github.com/wowkalucky/wristhub/releases/download/v0.3.0/wristhub-0.3.0.apk", r.apkUrl)
        assertEquals("Віджет", r.notes)
    }

    @Test fun rejectsReleaseWithoutApkOrForeignHost() {
        assertNull(UpdateCheck.parse("""{"tag_name":"v1.0","assets":[]}"""))
        assertNull(UpdateCheck.parse("""{"tag_name":"v1.0","assets":[{"name":"a.apk","browser_download_url":"https://evil.example/a.apk"}]}"""))
        assertNull(UpdateCheck.parse("""{"tag_name":"v1.0","assets":[{"name":"a.apk","browser_download_url":"http://github.com/a.apk"}]}"""))
        assertNull(UpdateCheck.parse("not json"))
        assertNull(UpdateCheck.parse("""{"tag_name":"latest","assets":[{"name":"a.apk","browser_download_url":"https://github.com/a.apk"}]}"""))
    }

    @Test fun comparesVersionsNumerically() {
        assertTrue(UpdateCheck.isNewer("0.10.0", "0.9.1"))
        assertTrue(UpdateCheck.isNewer("1.0", "0.9"))
        assertTrue(UpdateCheck.isNewer("0.2.1", "0.2"))
        assertFalse(UpdateCheck.isNewer("0.2.0", "0.2"))
        assertFalse(UpdateCheck.isNewer("0.1", "0.2"))
    }
}
