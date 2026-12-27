package app.crate.player.updates

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.crate.player.settings.Settings
import app.crate.player.ui.answer
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class UpdatesTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val settings = Settings(context.getSharedPreferences("settings", Context.MODE_PRIVATE))
    private val app = "new app".toByteArray()
    private val sum = "sha256:" + MessageDigest.getInstance("SHA-256").digest(app).joinToString("") { "%02x".format(it) }
    private var latest: String? = answer("0.14", sum, app.size)
    /** Only in the list of all releases. */
    private var tests = emptyArray<String>()
    private var asked = 0
    private var time = 1_000_000_000_000L
    private val installed = mutableListOf<File>()
    private val folder by lazy { File(temp.root, "updates") }

    private val web = object : Web {
        override suspend fun text(address: String): String {
            asked++
            if (!address.endsWith("/latest")) return "[${listOfNotNull(latest, *tests).joinToString()}]"
            return latest ?: throw IOException("offline")
        }

        override suspend fun download(address: String, to: File, onProgress: (Long) -> Unit) {
            assertEquals("https://example.com/crate.apk", address)
            to.writeBytes(app)
            onProgress(app.size.toLong())
        }
    }

    private fun updates(version: String = "0.13") = Updates(
        CoroutineScope(Dispatchers.Unconfined + Job()), settings, context.getSharedPreferences("updates", Context.MODE_PRIVATE),
        folder, version, web, installed::add, { "## 0.14 (today)\n**Hello.**\n## 0.13 (before)\n**Hi.**" }, { time },
    )

    private fun Updates.waitFor(condition: (UpdateState) -> Boolean) = runBlocking { withTimeout(5000) { state.first(condition) } }

    @Test
    fun versionsAreComparedByTheirNumbers() {
        assertTrue(isNewer("0.13", than = "0.9"))
        assertTrue(isNewer("1.0", than = "0.13"))
        assertTrue(isNewer("0.13.1", than = "0.13"))
        assertFalse(isNewer("0.13", than = "0.13"))
        assertFalse(isNewer("0.13.0", than = "0.13"))
        assertFalse(isNewer("0.12.9", than = "0.13"))
    }

    @Test
    fun onlyAReleaseWithAnAppCounts() {
        assertEquals("0.14", parseRelease(answer("0.14"))!!.version)
        assertNull(parseRelease("""{"message":"Not Found"}"""))
        assertNull(parseRelease("<html>"))
        assertNull(parseRelease("""{"tag_name":"v1.0","html_url":"x","assets":[]}"""))
        assertNull(parseRelease(answer("../../1.0")))
    }

    @Test
    fun whatIsNewShowsOnceAfterAnUpdate() {
        // Just installed for the first time, then opened again.
        assertNull(updates("0.13").state.value.arrived)
        assertNull(updates("0.13").state.value.arrived)
        val updated = updates("0.14")
        assertEquals("Hello.", updated.state.value.arrived!!.headline)
        // Stays until it is closed.
        assertEquals("0.14", updates("0.14").state.value.arrived!!.version)
        updated.seen()
        assertNull(updated.state.value.arrived)
        assertNull(updates("0.14").state.value.arrived)
        // A version that the changelog doesn't have.
        assertNull(updates("0.14.1").state.value.arrived)
        assertEquals(listOf("0.13"), updates("0.13").changelog.map { it.version })
    }

    @Test
    fun whatIsNewAlsoShowsComingFromAVersionThatDidNotKeepTrack() {
        context.getSharedPreferences("updates", Context.MODE_PRIVATE).edit().putLong("checked", 1).commit()
        assertEquals("0.14", updates("0.14").state.value.arrived!!.version)
    }

    @Test
    fun looksNowAndThenUnlessSwitchedOff() {
        settings.changeBehaviour { copy(checkForUpdates = false) }
        val updates = updates()
        updates.checkIfDue()
        assertEquals(0, asked)
        settings.changeBehaviour { copy(checkForUpdates = true) }
        updates.checkIfDue()
        updates.checkIfDue()
        assertEquals(1, asked)
        assertEquals("0.14", updates.state.value.release!!.version)
        time += 59 * 60 * 1000L
        updates.checkIfDue()
        assertEquals(1, asked)
        time += 60 * 1000L
        updates.checkIfDue()
        assertEquals(2, asked)
        // It is still known the next time, without asking again.
        assertEquals("0.14", updates().state.value.release!!.version)
        assertEquals(2, asked)
        // Until it is installed.
        assertNull(updates("0.14").state.value.release)
    }

    @Test
    fun testVersionsAreOnlyForThoseWhoAskForThem() {
        tests = arrayOf(answer("0.99.9", test = true), answer("0.99.11", test = true), answer("0.99.10", test = true))
        val updates = updates("0.14")
        updates.checkNow()
        assertNull(updates.state.value.release)
        // Looks by itself.
        updates.offerTestVersions(true)
        assertEquals("0.99.11", updates.state.value.release!!.version)
        assertTrue(updates.state.value.release!!.test)
        assertEquals("0.99.11", updates("0.14").state.value.release!!.version)
        // A normal version that is newer goes first.
        latest = answer("1.0", sum, app.size)
        updates.checkNow()
        assertEquals("1.0", updates.state.value.release!!.version)
        assertFalse(updates.state.value.release!!.test)

        latest = answer("0.14")
        updates.checkNow()
        assertEquals("0.99.11", updates.state.value.release!!.version)
        updates.offerTestVersions(false)
        assertNull(updates.state.value.release)
        assertNull(updates("0.14").state.value.release)
    }

    @Test
    fun choosingTestVersionsKeepsCrateOffline() {
        settings.changeBehaviour { copy(checkForUpdates = false) }
        updates().offerTestVersions(true)
        assertEquals(0, asked)
    }

    @Test
    fun laterLastsUntilTheNextVersion() {
        val updates = updates()
        updates.checkNow()
        updates.later()
        assertTrue(updates().state.value.later)
        latest = answer("0.15", sum, app.size)
        updates.checkNow()
        assertFalse(updates.state.value.later)
    }

    @Test
    fun saysWhatHappenedOnlyWhenAsked() = runBlocking {
        latest = null
        val updates = updates()
        updates.checkIfDue()
        updates.checkNow()
        assertEquals("GitHub can't be reached right now", withTimeout(5000) { updates.notices.first() })
        assertEquals(0L, updates.state.value.checkedAt)
        latest = answer("0.13")
        updates.checkNow()
        assertEquals("You have the newest version", withTimeout(5000) { updates.notices.first() })
    }

    @Test
    fun downloadsAndInstalls() {
        val updates = updates()
        updates.checkNow()
        updates.download()
        updates.waitFor { it.step == Step.Downloaded }
        assertEquals("new app", installed.single().readText())
        // It doesn't have to come down again.
        assertEquals(Step.Downloaded, updates().state.value.step)
        updates.install()
        assertEquals(2, installed.size)
    }

    @Test
    fun aFileThatDoesNotAddUpIsNeverInstalled() {
        latest = answer("0.14", "sha256:" + "0".repeat(64), app.size)
        val updates = updates()
        updates.checkNow()
        updates.download()
        updates.waitFor { it.step == Step.Out }
        assertEquals("The download didn't work, try again later", runBlocking { withTimeout(5000) { updates.notices.first() } })
        assertTrue(installed.isEmpty())
    }
}
