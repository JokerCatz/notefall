package pro.ox1ab.notefall.update

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pro.ox1ab.notefall.BuildConfig

/** Where the releases are. The app uses the network for this and nothing else. */
private const val RELEASES_API = "https://api.github.com/repos/JokerCatz/notefall"

private const val TAG = "Updates"
private const val APK_TYPE = "application/vnd.android.package-archive"
private const val PREF_AUTO = "auto"
private const val PREF_LAST = "lastCheck"
private const val PREF_VERSION = "version"
private const val PREF_URL = "url"
private const val PREF_SIZE = "size"
private const val JSON_LIMIT = 1 shl 20

sealed interface UpdateStatus {
    /** Nothing to say: not asked yet. */
    data object Idle : UpdateStatus

    data object Checking : UpdateStatus

    data object Current : UpdateStatus

    data object CheckFailed : UpdateStatus

    /** A newer version, and what stopped the last try at installing it, if anything did. */
    data class Available(val release: Release, val problem: Problem? = null) : UpdateStatus

    data class Downloading(val release: Release, val percent: Int) : UpdateStatus

    enum class Problem { CHECK_FAILED, UPDATE_FAILED, NOT_ALLOWED }
}

/**
 * Looks for a newer release, downloads its APK and, once it has checked that the file is a later
 * build of this app signed with the same key, hands it to the system's installer, which asks the
 * user. The installer alone would also take another app's APK. All calls are on the main thread.
 */
class Updates(context: Context) {
    private val context = context.applicationContext
    private val prefs = this.context.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private val folder = File(this.context.cacheDir, "updates")
    private val scope = MainScope()

    /** Compose state. */
    var status: UpdateStatus by mutableStateOf(UpdateStatus.Idle)
        private set

    /** The newer version to tell of, if one is known. Compose state. */
    val newer: Version?
        get() = when (val now = status) {
            is UpdateStatus.Available -> now.release.version
            is UpdateStatus.Downloading -> now.release.version
            else -> null
        }

    private var autoState by mutableStateOf(prefs.getBoolean(PREF_AUTO, true))

    /** Whether to check at app start. Compose state. */
    var auto: Boolean
        get() = autoState
        set(value) {
            autoState = value
            prefs.edit().putBoolean(PREF_AUTO, value).apply()
        }

    private var checking = false

    /** Whether the user waits for the check under way: only then is a failure reported. */
    private var asked = false

    /** At app start: recalls a newer version found before, and looks again if a day has passed. */
    fun start() {
        val found = stored()
        if (found == null) {
            folder.deleteRecursively() // an installed update's APK is of no more use
        } else if (auto) {
            status = UpdateStatus.Available(found)
        }
        if (auto && checkDue(prefs.getLong(PREF_LAST, 0), System.currentTimeMillis())) check(byUser = false)
    }

    fun check(byUser: Boolean = true) {
        if (status is UpdateStatus.Downloading) return
        if (byUser) {
            asked = true
            status = UpdateStatus.Checking
        }
        if (checking) return
        checking = true
        prefs.edit().putLong(PREF_LAST, System.currentTimeMillis()).apply()
        scope.launch {
            val answer = withContext(Dispatchers.IO) { runCatching(::latest) }
            checking = false
            val loud = asked
            asked = false
            answer.onSuccess { release ->
                val found = release?.takeIf { it.isNewerThan(BuildConfig.VERSION_NAME) }
                store(found)
                // A download begun meanwhile is left alone.
                if (status !is UpdateStatus.Downloading) {
                    status = if (found == null) UpdateStatus.Current else UpdateStatus.Available(found)
                }
            }.onFailure {
                Log.w(TAG, "check failed: ${it.javaClass.simpleName}: ${it.message}")
                if (!loud) return@onFailure
                // A version found before is still to be had.
                status = stored()?.let { found -> UpdateStatus.Available(found, UpdateStatus.Problem.CHECK_FAILED) }
                    ?: UpdateStatus.CheckFailed
            }
        }
    }

    /**
     * Downloads [release] unless it is here already, then opens the installer if [mayInterrupt]
     * still says so; if not, the next call does.
     */
    fun install(release: Release, mayInterrupt: () -> Boolean) {
        if (status is UpdateStatus.Downloading) return
        if (!context.packageManager.canRequestPackageInstalls()) {
            status = UpdateStatus.Available(release, UpdateStatus.Problem.NOT_ALLOWED)
            open(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
            return
        }
        status = UpdateStatus.Downloading(release, 0)
        scope.launch {
            val apk = withContext(Dispatchers.IO) {
                runCatching {
                    download(release) { status = UpdateStatus.Downloading(release, it) }.also(::verify)
                }
            }
            apk.onSuccess {
                status = UpdateStatus.Available(release)
                if (mayInterrupt() && !openInstaller(it)) {
                    it.delete()
                    status = UpdateStatus.Available(release, UpdateStatus.Problem.UPDATE_FAILED)
                }
            }.onFailure {
                Log.w(TAG, "update failed: ${it.javaClass.simpleName}: ${it.message}")
                status = UpdateStatus.Available(release, UpdateStatus.Problem.UPDATE_FAILED)
            }
        }
    }

    /** On a background thread. Deletes [apk] and throws unless it is an update of this app. */
    private fun verify(apk: File) {
        // Android 9 and 10 read an archive's certificates only when asked the old way as well.
        @Suppress("DEPRECATION")
        val flags = PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES
        val manager = context.packageManager
        val running = identity(manager.getPackageInfo(context.packageName, flags))
        val archive = manager.getPackageArchiveInfo(apk.path, flags)?.let(::identity)
        if (running == null || !isUpdateOf(archive, running)) {
            apk.delete()
            throw IOException("not an update of this app: ${archive?.packageName} ${archive?.versionCode}")
        }
    }

    private fun identity(info: PackageInfo): ApkIdentity? {
        val signers = info.signingInfo?.apkContentsSigners ?: return null
        return ApkIdentity(info.packageName, signers.mapTo(HashSet()) { it.toCharsString() }, info.longVersionCode)
    }

    /** False if the installer could not be opened. */
    private fun openInstaller(apk: File): Boolean {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
        return open(Intent(Intent.ACTION_VIEW).setDataAndType(uri, APK_TYPE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }

    private fun open(intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: ActivityNotFoundException) {
        Log.w(TAG, "nothing handles ${intent.action}")
        false
    } catch (e: SecurityException) {
        Log.w(TAG, "${intent.action} refused: ${e.message}")
        false
    }

    private fun connect(url: String): HttpURLConnection {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 20_000
        // Android's own would tell the device's model and system.
        connection.setRequestProperty("User-Agent", "notefall")
        if (connection.responseCode != HttpURLConnection.HTTP_OK) {
            val code = connection.responseCode
            connection.disconnect()
            throw IOException("HTTP $code")
        }
        return connection
    }

    /** On a background thread. Throws if there is no good answer. */
    private fun latest(): Release? {
        val connection = connect("$RELEASES_API/releases/latest")
        try {
            return parseRelease(connection.inputStream.use { it.readText(JSON_LIMIT) })
        } finally {
            connection.disconnect()
        }
    }

    /** On a background thread. The file has its name only once all of it has arrived. */
    private fun download(release: Release, progress: (Int) -> Unit): File {
        val apk = File(folder, "notefall-${release.version}.apk")
        if (apk.length() == release.size) return apk
        folder.deleteRecursively()
        if (!folder.mkdirs()) throw IOException("no folder for the download")
        val part = File(folder, "${apk.name}.part")
        val connection = connect(release.url)
        try {
            var done = 0L
            var percent = 0
            connection.inputStream.use { from ->
                part.outputStream().use { to ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = from.read(buffer)
                        if (count < 0) break
                        done += count
                        if (done > release.size) throw IOException("more than the ${release.size} bytes declared")
                        to.write(buffer, 0, count)
                        val now = (done * 100 / release.size).toInt()
                        if (now != percent) {
                            percent = now
                            progress(now)
                        }
                    }
                }
            }
            if (done != release.size) throw IOException("got $done of ${release.size} bytes")
            if (!part.renameTo(apk)) throw IOException("could not keep the download")
            return apk
        } finally {
            connection.disconnect()
            part.delete()
        }
    }

    /** The newer version found by an earlier check, if it is still newer than this one. */
    private fun stored(): Release? {
        val version = Version.of(prefs.getString(PREF_VERSION, null).orEmpty()) ?: return null
        val url = prefs.getString(PREF_URL, null) ?: return null
        val size = prefs.getLong(PREF_SIZE, 0)
        if (!isDownloadable(url, size)) return null
        return Release(version, url, size).takeIf { it.isNewerThan(BuildConfig.VERSION_NAME) }
    }

    private fun store(release: Release?) {
        prefs.edit()
            .putString(PREF_VERSION, release?.version?.toString())
            .putString(PREF_URL, release?.url)
            .putLong(PREF_SIZE, release?.size ?: 0)
            .apply()
    }
}
