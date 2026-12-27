package app.crate.player.updates

import android.content.SharedPreferences
import androidx.core.content.edit
import app.crate.player.settings.Settings
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

private const val RELEASES = "https://api.github.com/repos/NotAI-fr/crate/releases"

/** The newest one that isn't a test version. */
private const val LATEST = "$RELEASES/latest"

/** The last few of all kinds. */
private const val RECENT = "$RELEASES?per_page=10"

/** Opening Crate again and again doesn't ask GitHub every time. */
private const val BETWEEN_CHECKS = 60 * 60 * 1000L

/** A version of Crate on GitHub. */
data class Release(
    val version: String,
    /** Where it says what is new. */
    val page: String,
    val file: String,
    val size: Long,
    /** What the file has to add up to, in SHA-256. */
    val sum: String?,
    /** What is new in it. Null when that can only be read on its page. */
    val notes: Changes? = null,
    /** What GitHub calls a pre-release. */
    val test: Boolean = false,
)

sealed interface Step {
    data object Out : Step
    data class Downloading(val bytes: Long) : Step
    data object Downloaded : Step
}

data class UpdateState(
    /** Null unless it is newer than the version that is installed. */
    val release: Release? = null,
    val step: Step = Step.Out,
    /** The user has seen it and would rather not be reminded on Home. */
    val later: Boolean = false,
    val checking: Boolean = false,
    /** 0 when that never worked. */
    val checkedAt: Long = 0,
    /** What came with the version that was just installed, until the user has closed it. */
    val arrived: Changes? = null,
)

/**
 * Looks on GitHub for a newer Crate, downloads it when asked to and hands it to Android, which only
 * installs a file that was signed with the same key. Sends nothing about the user. Main thread only.
 */
class Updates(
    private val scope: CoroutineScope,
    private val settings: Settings,
    private val saved: SharedPreferences,
    /** Only for the downloaded file. */
    private val folder: File,
    val installed: String,
    private val web: Web,
    /** Shows Android's own question whether to install the file. */
    private val installer: (File) -> Unit,
    /** Reads the changelog that came with this version. */
    private val readChangelog: () -> String = { "" },
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val _state = MutableStateFlow(UpdateState(checkedAt = saved.getLong(CHECKED, 0)))
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    private val _notices = Channel<String>(Channel.BUFFERED)

    /** What the user should know, one line each. */
    val notices: Flow<String> = _notices.receiveAsFlow()

    /** The installed version and those before it, the newest first. */
    val changelog: List<Changes> by lazy { parseChangelog(readChangelog()).filterNot { isNewer(it.version, installed) } }

    private var download: Job? = null

    init {
        val arrived = if (wasUpdated()) changelog.firstOrNull { it.version == installed } else null
        if (arrived == null) saved.edit { putString(SEEN, installed) } else _state.update { it.copy(arrived = arrived) }
        saved.getString(FOUND, null)?.let(::parseRelease)?.takeIf { !it.test || settings.behaviour.value.testVersions }?.let(::found)
        scope.launch(Dispatchers.IO) {
            // What was installed since then, or came down only in part.
            val keep = _state.value.release?.let(::fileOf)
            folder.listFiles().orEmpty().filter { it != keep }.forEach(File::delete)
        }
    }

    private fun wasUpdated(): Boolean {
        // Versions up to 0.15 didn't write down which one was seen, but did when they looked for a new one.
        val seen = saved.getString(SEEN, null) ?: return saved.contains(CHECKED)
        return isNewer(installed, seen)
    }

    /** The user has closed what is new in the installed version. */
    fun seen() {
        saved.edit { putString(SEEN, installed) }
        _state.update { it.copy(arrived = null) }
    }

    /** For when Crate is opened. Quiet when there is nothing new or no connection. */
    fun checkIfDue() {
        // A clock that was set back doesn't stop the checks for good.
        val recently = now() - _state.value.checkedAt in 0 until BETWEEN_CHECKS
        if (settings.behaviour.value.checkForUpdates && !recently) check(asked = false)
    }

    fun checkNow() = check(asked = true)

    /** Looks again straight away, unless Crate is to stay offline. */
    fun offerTestVersions(on: Boolean) {
        settings.changeBehaviour { copy(testVersions = on) }
        if (!on && _state.value.release?.test == true) {
            download?.cancel()
            saved.edit { remove(FOUND) }
            _state.update { it.copy(release = null, step = Step.Out) }
        }
        if (settings.behaviour.value.checkForUpdates) check(asked = false)
    }

    private fun check(asked: Boolean) {
        if (_state.value.checking) return
        _state.update { it.copy(checking = true) }
        val tests = settings.behaviour.value.testVersions
        scope.launch {
            val answer = try {
                if (tests) newestOf(web.text(RECENT)) else web.text(LATEST)
            } catch (e: IOException) {
                null
            }
            val release = answer?.let(::parseRelease)
            _state.update { it.copy(checking = false) }
            // Switched in the meantime, so this answers the wrong question.
            if (settings.behaviour.value.testVersions != tests) return@launch check(asked)
            if (release == null) {
                if (asked) _notices.trySend("GitHub can't be reached right now")
                return@launch
            }
            val time = now()
            saved.edit {
                putLong(CHECKED, time)
                putString(FOUND, answer)
            }
            _state.update { it.copy(checkedAt = time) }
            found(release)
            if (asked && _state.value.release == null) _notices.trySend("You have the newest version")
        }
    }

    private fun found(release: Release) {
        val current = _state.value
        if (!isNewer(release.version, installed)) {
            download?.cancel()
            return _state.update { it.copy(release = null, step = Step.Out) }
        }
        // The same one as before, perhaps on its way down already.
        if (current.release == release) return
        download?.cancel()
        _state.update {
            it.copy(
                release = release,
                step = if (fileOf(release).exists()) Step.Downloaded else Step.Out,
                later = saved.getString(LATER, null) == release.version,
            )
        }
    }

    fun later() {
        val release = _state.value.release ?: return
        saved.edit { putString(LATER, release.version) }
        _state.update { it.copy(later = true) }
    }

    fun download() {
        val release = _state.value.release ?: return
        if (_state.value.step != Step.Out) return
        _state.update { it.copy(step = Step.Downloading(0)) }
        download = scope.launch {
            val part = File(folder, "part")
            val complete = try {
                withContext(Dispatchers.IO) { folder.mkdirs() }
                web.download(release.file, part) { bytes -> _state.update { if (it.step is Step.Downloading) it.copy(step = Step.Downloading(bytes)) else it } }
                withContext(Dispatchers.IO) { fits(part, release) && part.renameTo(fileOf(release)) }
            } catch (e: IOException) {
                false
            }
            _state.update { it.copy(step = if (complete) Step.Downloaded else Step.Out) }
            if (complete) install() else _notices.trySend("The download didn't work, try again later")
        }
    }

    fun cancel() {
        download?.cancel()
        _state.update { it.copy(step = Step.Out) }
    }

    fun install() {
        val file = _state.value.release?.let(::fileOf) ?: return
        if (file.exists()) installer(file) else _state.update { it.copy(step = Step.Out) }
    }

    /** Named after the version, so that one from before is never taken for it. */
    private fun fileOf(release: Release) = File(folder, "crate-${release.version}.apk")

    private companion object {
        const val CHECKED = "checked"
        const val FOUND = "found"
        const val LATER = "later"
        const val SEEN = "seen"
    }
}

private fun fits(file: File, release: Release): Boolean {
    if (file.length() != release.size) return false
    val wanted = release.sum ?: return true
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) } == wanted
}

/** GitHub's answer, or null when there is no version in it that can be installed. */
fun parseRelease(answer: String): Release? = try {
    val release = JSONObject(answer)
    val assets = release.getJSONArray("assets")
    val file = (0 until assets.length()).map(assets::getJSONObject).firstOrNull { it.getString("name").endsWith(".apk") }
    val version = release.getString("tag_name").removePrefix("v")
    // It becomes part of a file name.
    if (file == null || !version.matches(Regex("""\d+(\.\d+)*"""))) null else Release(
        version = version,
        page = release.getString("html_url"),
        file = file.getString("browser_download_url"),
        size = file.getLong("size"),
        sum = file.optString("digest").takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:"),
        notes = parseNotes(version, release.optString("body")),
        test = release.optBoolean("prerelease"),
    )
} catch (e: JSONException) {
    null
}

/** The one with the highest version in GitHub's list, which is in the order they were made. */
fun newestOf(answer: String): String? = try {
    val releases = JSONArray(answer)
    (0 until releases.length()).map { releases.getJSONObject(it).toString() }
        .mapNotNull { text -> parseRelease(text)?.let { it.version to text } }
        .reduceOrNull { best, next -> if (isNewer(next.first, best.first)) next else best }?.second
} catch (e: JSONException) {
    null
}

/** Compares number by number, because 0.9 comes before 0.13. */
fun isNewer(version: String, than: String): Boolean {
    fun numbers(text: String) = text.split('.').map { part -> part.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
    val (new, old) = numbers(version) to numbers(than)
    for (index in 0 until maxOf(new.size, old.size)) {
        val difference = (new.getOrNull(index) ?: 0) - (old.getOrNull(index) ?: 0)
        if (difference != 0) return difference > 0
    }
    return false
}
