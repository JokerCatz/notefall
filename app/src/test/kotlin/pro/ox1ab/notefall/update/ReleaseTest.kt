package pro.ox1ab.notefall.update

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseTest {
    private val mib = 1L shl 20

    private fun asset(name: String, size: Long = 3 * mib, url: String = "https://github.com/o/r/$name") =
        """{"name": "$name", "size": $size, "browser_download_url": "$url"}"""

    private fun release(tag: String, vararg assets: String) = """{"tag_name": "$tag", "assets": [${assets.joinToString()}]}"""

    @Test
    fun versionsAreReadFromTags() {
        assertEquals(Version(0, 1, 0), Version.ofTag("v0.1.0"))
        assertEquals(Version(12, 34, 56), Version.ofTag("v12.34.56"))
        for (junk in listOf("", "v", "0.1.0", "v0.1", "v0.1.0.1", "v0.1.0-rc1", "V0.1.0", "vx.y.z", "v-1.0.0", "v0.1.0 ", "v9999999999.0.0")) {
            assertNull(junk, Version.ofTag(junk))
        }
        assertEquals(Version(0, 1, 0), Version.of("0.1.0"))
    }

    @Test
    fun versionsCompareByNumber() {
        assertTrue(Version(0, 10, 0) > Version(0, 9, 3))
        assertTrue(Version(1, 0, 0) > Version(0, 99, 99))
        assertTrue(Version(0, 1, 1) > Version(0, 1, 0))
        assertFalse(Version(0, 1, 0) > Version(0, 1, 0))
        assertEquals("0.10.0", Version(0, 10, 0).toString())
    }

    @Test
    fun theApkAssetIsChosen() {
        val json = release("v0.2.0", asset("notefall-0.2.0.apk.sha256"), asset("notefall-0.2.0.apk", 2 * mib), asset("other.apk"))
        assertEquals(
            Release(Version(0, 2, 0), "https://github.com/o/r/notefall-0.2.0.apk", 2 * mib),
            parseRelease(json),
        )
    }

    @Test
    fun aReleaseWithoutAUsableApkDoesNotCount() {
        assertNull(parseRelease(release("v0.2.0")))
        assertNull(parseRelease(release("v0.2.0", asset("notes.txt"))))
        assertNull(parseRelease(release("v0.2.0", asset("a.apk", size = 0))))
        assertNull(parseRelease(release("v0.2.0", asset("a.apk", url = "http://github.com/o/r/a.apk"))))
        assertNull(parseRelease(release("nightly", asset("a.apk"))))
        assertNull(parseRelease("""{"tag_name": "v0.2.0"}"""))
        assertNull(parseRelease("""{"message": "Not Found"}"""))
    }

    @Test(expected = org.json.JSONException::class)
    fun somethingElseThanJsonIsAnError() {
        parseRelease("<html></html>")
    }

    @Test
    fun onlyAHigherVersionIsNewer() {
        val release = Release(Version(0, 2, 0), "https://example.invalid/a.apk", 1)
        assertTrue(release.isNewerThan("0.1.0"))
        assertFalse(release.isNewerThan("0.2.0"))
        assertFalse(release.isNewerThan("0.3.0"))
        assertFalse(release.isNewerThan("something"))
    }

    @Test
    fun onlyAnHttpsAssetOfGitHubIsDownloaded() {
        assertTrue(isDownloadable("https://github.com/o/r/releases/download/v1.0.0/a.apk", mib))
        for (url in listOf(
            "http://github.com/a.apk",
            "https://example.invalid/a.apk",
            "https://github.com.example.invalid/a.apk",
            "https://github.com@example.invalid/a.apk",
            "https://example.invalid@github.com/a.apk",
            "https://github.com:8443/a.apk",
            "https://example.invalid\\@github.com/a.apk",
            "file:///a.apk",
            "",
        )) {
            assertFalse(url, isDownloadable(url, mib))
        }
    }

    @Test
    fun theSizeHasBounds() {
        val url = "https://github.com/a.apk"
        assertTrue(isDownloadable(url, mib))
        assertTrue(isDownloadable(url, 100 * mib))
        for (size in listOf(-1, 0, mib - 1, 100 * mib + 1)) assertFalse("$size", isDownloadable(url, size))
    }

    @Test
    fun aTextIsReadUpToItsLimit() {
        assertEquals("abcd", "abcd".byteInputStream().readText(4))
        assertEquals("", "".byteInputStream().readText(4))
        assertThrows(IOException::class.java) { "abcde".byteInputStream().readText(4) }
    }

    @Test
    fun onlyALaterBuildBySameSignersIsAnUpdate() {
        val running = ApkIdentity("a.b", setOf("key"), 100)
        assertTrue(isUpdateOf(ApkIdentity("a.b", setOf("key"), 101), running))
        assertFalse(isUpdateOf(null, running))
        assertFalse(isUpdateOf(ApkIdentity("a.c", setOf("key"), 101), running))
        assertFalse(isUpdateOf(ApkIdentity("a.b", setOf("other"), 101), running))
        assertFalse(isUpdateOf(ApkIdentity("a.b", setOf("key", "other"), 101), running))
        assertFalse(isUpdateOf(ApkIdentity("a.b", emptySet(), 101), running.copy(signers = emptySet())))
        assertFalse(isUpdateOf(ApkIdentity("a.b", setOf("key"), 100), running))
        assertFalse(isUpdateOf(ApkIdentity("a.b", setOf("key"), 99), running))
    }

    @Test
    fun theAutomaticCheckRunsOnceADay() {
        val day = 24 * 60 * 60 * 1000L
        val now = 100 * day
        assertTrue(checkDue(last = 0, now = now))
        assertFalse(checkDue(last = now, now = now))
        assertFalse(checkDue(last = now - day + 1, now = now))
        assertTrue(checkDue(last = now - day, now = now))
        // The clock was set back since: do not wait for it to catch up.
        assertTrue(checkDue(last = now + 2 * day, now = now))
    }
}
