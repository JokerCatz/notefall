package pro.ox1ab.notefall.update

import java.io.IOException
import java.io.InputStream
import java.net.URI
import org.json.JSONObject

data class Version(val major: Int, val minor: Int, val patch: Int) : Comparable<Version> {
    override fun compareTo(other: Version): Int =
        compareValuesBy(this, other, Version::major, Version::minor, Version::patch)

    override fun toString() = "$major.$minor.$patch"

    companion object {
        private val NUMBERS = Regex("""(\d{1,9})\.(\d{1,9})\.(\d{1,9})""")

        /** From `X.Y.Z`; null for anything else. */
        fun of(text: String): Version? {
            val (major, minor, patch) = NUMBERS.matchEntire(text)?.destructured ?: return null
            return Version(major.toInt(), minor.toInt(), patch.toInt())
        }

        /** From a release tag `vX.Y.Z`; null for anything else. */
        fun ofTag(tag: String): Version? = if (tag.startsWith("v")) of(tag.drop(1)) else null
    }
}

/** A published version and its APK, of [size] bytes. */
data class Release(val version: Version, val url: String, val size: Long) {
    /** Whether this is a later version than [running], a `versionName`. */
    fun isNewerThan(running: String): Boolean = Version.of(running)?.let { version > it } ?: false
}

/**
 * The release in GitHub's answer for one: null if its tag is not a version or it has no APK to
 * download. Throws [org.json.JSONException] for something that is not JSON.
 */
fun parseRelease(json: String): Release? {
    val release = JSONObject(json)
    val version = Version.ofTag(release.optString("tag_name")) ?: return null
    val assets = release.optJSONArray("assets") ?: return null
    for (i in 0 until assets.length()) {
        val asset = assets.optJSONObject(i) ?: continue
        val url = asset.optString("browser_download_url")
        val size = asset.optLong("size")
        if (asset.optString("name").endsWith(".apk") && isDownloadable(url, size)) {
            return Release(version, url, size)
        }
    }
    return null
}

/** What an APK may weigh: anything outside this is not this app. */
private val APK_SIZES = (1L shl 20)..(100L shl 20)

/**
 * Whether an asset is one to download: of a likely size, and on GitHub over https. GitHub redirects
 * from there to its file hosts, which the HTTP client follows; what arrives is verified.
 */
fun isDownloadable(url: String, size: Long): Boolean {
    if (size !in APK_SIZES) return false
    val uri = runCatching { URI(url) }.getOrNull() ?: return false
    return uri.scheme == "https" && uri.rawAuthority == "github.com"
}

/** All of the stream as UTF-8 text; throws if that is more than [maxBytes]. */
fun InputStream.readText(maxBytes: Int): String {
    val bytes = ByteArray(maxBytes + 1)
    var length = 0
    while (length < bytes.size) {
        val count = read(bytes, length, bytes.size - length)
        if (count < 0) return bytes.decodeToString(0, length)
        length += count
    }
    throw IOException("more than $maxBytes bytes")
}

/** What tells an APK apart: its package, its signing certificates and its versionCode. */
data class ApkIdentity(val packageName: String, val signers: Set<String>, val versionCode: Long)

/** Whether [archive] (null if it could not be read) is a later build of [running], by the same signers. */
fun isUpdateOf(archive: ApkIdentity?, running: ApkIdentity): Boolean =
    archive != null &&
        archive.packageName == running.packageName &&
        running.signers.isNotEmpty() &&
        archive.signers == running.signers &&
        archive.versionCode > running.versionCode

private const val CHECK_EVERY_MS = 24 * 60 * 60 * 1000L

/** Whether the automatic check is due, [last] being when one last ran (0 for never). */
fun checkDue(last: Long, now: Long): Boolean = now - last >= CHECK_EVERY_MS || last > now
