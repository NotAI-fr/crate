package app.crate.player.ui

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import java.io.ByteArrayOutputStream
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf

class PlaylistsAndBackupTest : ScreenTest() {
    private fun shows(text: String) = screen.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(text: String) = screen.waitUntil(10_000) { shows(text) }

    /** The lists follow a moment after the message about them. */
    private fun waitForGym() = screen.waitUntil(10_000) {
        screen.waitForIdle()
        playlists.all.value!!.own.map { it.name } == listOf("Gym")
    }

    private fun tap(text: String) {
        waitFor(text)
        val target = screen.onNodeWithText(text)
        if (!runCatching { target.assertIsDisplayed() }.isSuccess) target.performScrollTo()
        target.performClick()
        screen.waitForIdle()
    }

    /** Android's own file picker comes back with [file]. */
    private fun answer(file: Uri) = answer(Intent().setData(file))

    private fun answer(chosen: List<Uri>) = answer(
        Intent().apply {
            clipData = ClipData.newRawUri(null, chosen.first()).apply { chosen.drop(1).forEach { addItem(ClipData.Item(it)) } }
        },
    )

    private fun answer(result: Intent) {
        val asked = shadowOf(activity).nextStartedActivityForResult
        screen.runOnUiThread { shadowOf(activity).receiveResult(asked.intent, Activity.RESULT_OK, result) }
        screen.waitForIdle()
    }

    private val files get() = shadowOf(context.contentResolver)

    @Test
    fun aPlaylistFolderCanBeUsed() {
        val folder = temp.newFolder("Playlists")
        File(folder, "Rainy evening.m3u").writeText("../Music/Night Ferry/Cast Off.flac\n")
        playlists.create("Gym", songs)
        button("Settings").performClick()
        save("settings-with-playlists")
        tap("Music & backup")
        save("playlists-and-backup")
        tap("Playlist folder")
        waitFor("Choose your playlist folder")
        save("playlist-folder-picker")
        tap("Cancel")
        playlistFiles.choose(folder.path)
        waitFor(folder.path)
        save("playlists-and-backup-folder")
        screen.waitUntil(10_000) {
            // Reading and writing the files goes on in between.
            screen.waitForIdle()
            File(folder, "Gym.m3u8").exists() && playlists.all.value!!.own.size == 2
        }
        button("Stop using ${folder.path}").performClick()
        waitFor("Keeps your playlists as .m3u files")
        assertEquals(2, playlists.all.value!!.own.size)
    }

    private fun file(name: String, text: String): Uri =
        Uri.parse("content://somewhere/$name").also { files.registerInputStream(it, text.byteInputStream()) }

    @Test
    fun severalFilesCanBeImportedAtOnce() {
        val castOff = "/home/me/Music/Night Ferry/Cast Off.flac\n"
        button("Settings").performClick()
        tap("Music & backup")
        tap("Import playlists")
        assertTrue(shadowOf(activity).peekNextStartedActivityForResult().intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false))
        answer(listOf(file("Gym.m3u", castOff), file("Bus.m3u8", castOff + "/home/me/Music/Night Ferry/Low Water.flac\n")))
        waitFor("Imported 2 playlists, 3 songs")
        // Not on one of them, but where all of them are.
        waitFor("Your playlists")
        assertEquals(listOf("Bus", "Gym"), playlists.all.value!!.own.map { it.name }.sorted())

        tap("Import playlists")
        answer(
            listOf(
                file("Rainy evening.m3u", castOff + "/home/me/No/Such/Song.mp3\n"),
                file("Old phone.m3u", "/home/me/Nothing/Here.mp3\n"),
                file("Holiday.jpg", "a picture"),
                file("Sunday.m3u", castOff),
            ),
        )
        waitFor("Imported 2 of 4 playlists")
        assertTrue(shows("2 of 3 songs found"))
        assertTrue(shows("Old phone.m3u") && shows("None of its songs were found"))
        assertTrue(shows("Holiday.jpg") && shows("Not an .m3u or .m3u8 playlist"))
        assertTrue(shows("from Rainy evening") && !shows("from Sunday"))
        save("imported-several")
        assertEquals(4, playlists.all.value!!.own.size)
    }

    @Test
    fun aFileCanBeImportedAndABackupRestored() {
        button("Settings").performClick()
        tap("Music & backup")
        tap("Import playlists")
        val list = Uri.parse("content://somewhere/Gym.m3u")
        files.registerInputStream(list, "/home/me/Music/Night Ferry/Cast Off.flac\n/home/me/No/Such/Song.mp3\n".byteInputStream())
        answer(list)
        waitFor("Imported Gym")
        assertTrue(shows("1 of 2 songs found") && shows("This song isn't in your music folders:"))
        screen.onNodeWithText("Song").assertIsDisplayed()
        save("imported-playlist")
        screen.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss)).performSemanticsAction(SemanticsActions.Dismiss)
        screen.waitUntil(5000) { !shows("This song isn't in your music folders:") }
        waitForGym()

        back()
        tap("Playlists")
        waitFor("Import playlists")
        save("library-import")
        back()
        button("Settings").performClick()
        tap("Music & backup")
        tap("Back up now")
        waitFor("Choose what to save")
        save("back-up")
        tap("Look, tabs, chosen folders and the rest")
        tap("Choose where to save")
        val place = Uri.parse("content://somewhere/backup.zip")
        val written = ByteArrayOutputStream()
        files.registerOutputStream(place, written)
        answer(place)
        waitFor("Backup saved")

        playlists.delete(playlists.all.value!!.own.single().id)
        tap("Restore a backup")
        files.registerInputStream(place, written.toByteArray().inputStream())
        answer(place)
        waitFor("Restore this backup?")
        assertTrue(shows("1 playlist") && !shows("Look, tabs, chosen folders"))
        save("restore-backup")
        tap("Restore")
        waitFor("Backup restored")
        waitForGym()
    }
}
