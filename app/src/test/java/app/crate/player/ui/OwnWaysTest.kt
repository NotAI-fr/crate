package app.crate.player.ui

import android.content.Context
import android.content.Intent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import app.crate.player.library.Song
import app.crate.player.settings.Arranged
import app.crate.player.settings.HomeLayout
import app.crate.player.settings.HomePart
import app.crate.player.settings.PlayerButton
import app.crate.player.settings.RecentAs
import app.crate.player.settings.Settings
import app.crate.player.settings.SongSwipe
import app.crate.player.settings.SongTap
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf

/** What a tap and a swipe do, what is on Home, grids, and new versions: all as the user likes it. */
class OwnWaysTest : ScreenTest() {
    override fun moreSongs(music: File): List<Song> {
        val now = System.currentTimeMillis()
        return listOf("Green Room" to "Lena Voss", "Half Measures" to "Ossia", "Plain Text" to "Typeface").flatMapIndexed { nth, (album, artist) ->
            List(3) {
                val file = File(music, "$album/$it.mp3").apply { parentFile!!.mkdirs(); writeText("x") }
                file.setLastModified(now - (nth * 10 + it) * 60_000L)
                Song(
                    file.path, file.length(), file.lastModified(), "$album ${it + 1}", artist = artist, album = album,
                    durationMs = 180_000, cover = coverOf(album), added = now,
                )
            }
        }
    }

    private fun shows(text: String) = screen.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()

    private fun tap(text: String) {
        screen.onNodeWithText(text).performClick()
        screen.waitForIdle()
    }

    private fun tab(name: String) {
        screen.onNode(hasText(name) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).performClick()
        screen.waitForIdle()
    }

    private fun scrollTo(text: String) {
        screen.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText(text))
        screen.waitForIdle()
    }

    private val queued get() = queue.state.value!!.entries.map { it.song.title }
    private val now get() = queue.state.value!!.current?.song?.title

    @Test
    fun aTapDoesWhatWasChosen() {
        tab("Folders")
        tap("Green Room")
        settings.changeDetails { copy(songTap = SongTap.AddToQueue) }
        screen.waitForIdle()
        tap("Green Room 2")
        assertEquals("Green Room 2", queued.last())
        assertEquals("Harbour Lights", now)
        settings.changeDetails { copy(songTap = SongTap.PlayNext) }
        screen.waitForIdle()
        tap("Green Room 3")
        assertEquals("Green Room 3", queued[queued.indexOf("Harbour Lights") + 1])
        // With nothing on, waiting would be silly.
        queue.clear()
        screen.waitForIdle()
        tap("Green Room 1")
        assertEquals("Green Room 1", now)
        settings.changeDetails { copy(songTap = SongTap.PlayFromThere) }
        screen.waitForIdle()
        tap("Green Room 2")
        assertEquals(3, queued.size)
        assertEquals("Green Room 2", now)
    }

    @Test
    fun aSwipeDoesWhatWasChosen() {
        tab("Folders")
        tap("Green Room")
        settings.changeDetails { copy(swipeRight = SongSwipe.Like, swipeLeft = SongSwipe.Off) }
        screen.waitForIdle()
        val before = queued
        screen.onNodeWithText("Green Room 2").performTouchInput { swipeRight(startX = 100f, endX = 400f) }
        screen.waitForIdle()
        screen.waitUntil(5000) { playlists.all.value!!.liked.songs.size == 1 }
        screen.onNodeWithText("Green Room 1").performTouchInput { swipeLeft(startX = 300f, endX = 0f) }
        screen.waitForIdle()
        assertEquals(before, queued)
        assertEquals(1, playlists.all.value!!.liked.songs.size)
    }

    @Test
    fun hiddenButtonsMoveToTheThreeDots() {
        settings.changeDetails { copy(hiddenButtons = setOf(PlayerButton.Shuffle, PlayerButton.Lyrics, PlayerButton.Queue)) }
        screen.onNode(SemanticsMatcher("mini") { it.config.getOrNull(SemanticsActions.OnClick)?.label == "Open now playing" }).performClick()
        screen.waitForIdle()
        save("own-few-buttons")
        assertTrue(screen.onAllNodes(hasContentDescription("Shuffle")).fetchSemanticsNodes().isEmpty())
        fun menu(entry: String) {
            button("More for Harbour Lights").performClick()
            screen.waitForIdle()
            save("own-menu-$entry")
            screen.onNodeWithText(entry).performScrollTo().performClick()
            screen.waitForIdle()
        }
        menu("Shuffle")
        assertTrue(queue.state.value!!.shuffled)
        menu("Lyrics")
        screen.waitUntil(5000) { shows("The harbour lights are out") }
        menu("Queue")
        assertTrue(shows("Playing now") || shows("Harbour Lights"))
        settings.changeDetails { copy(hiddenButtons = PlayerButton.entries.toSet()) }
        screen.waitForIdle()
        save("own-no-buttons")
    }

    @Test
    fun gridsShowCoversAndMenus() {
        settings.changeDetails { copy(folders = Arranged.Grid, library = Arranged.Grid) }
        tab("Folders")
        save("own-folders-grid")
        screen.onNodeWithText("Half Measures").performTouchInput { longClick() }
        screen.waitForIdle()
        save("own-folder-menu")
        tap("Pin to Home")
        button("Pinned to Home").assertIsDisplayed()
        tap("Half Measures")
        screen.onNodeWithText("Songs in this folder (3)").assertIsDisplayed()
        back()
        tab("Library")
        save("own-library-grid")
        tap("Ossia")
        assertTrue(shows("Half Measures"))
    }

    @Test
    fun addingToHomeLeavesThePageWhereItIs() {
        button("Settings").performClick()
        tap("Home & tabs")
        button("Show Playlists").performScrollTo()
        fun place() = screen.onNodeWithText("Pinned folders").fetchSemanticsNode().positionInRoot.y
        for (part in listOf("Liked songs", "Playlists")) {
            val before = place()
            button("Show $part").performClick()
            screen.waitForIdle()
            assertEquals(before, place(), 1f)
        }
    }

    @Test
    fun homeHoldsWhatWasChosen() {
        button("Settings").performClick()
        tap("Home & tabs")
        button("Hide Shuffle all").performClick()
        screen.waitForIdle()
        button("Show Liked songs").performScrollTo().performClick()
        screen.waitForIdle()
        button("Show Playlists").performScrollTo().performClick()
        screen.waitForIdle()
        tap("Recently added songs")
        tap("Button")
        save("own-home-settings")
        tap("Recently added songs")
        tap("Recently added albums")
        tap("Dropdown")
        val wanted = HomeLayout(
            listOf(HomePart.CarryOn, HomePart.Pinned, HomePart.RecentSongs, HomePart.RecentAlbums, HomePart.Liked, HomePart.Playlists),
            RecentAs.Button, RecentAs.Dropdown,
        )
        assertEquals(wanted, settings.home.value)
        // Down with a finger, and up without one.
        button("Drag Carry on listening").performScrollTo()
            .performTouchInput { down(center); repeat(20) { moveBy(Offset(0f, 7f), 30) }; advanceEventTime(300); up() }
        screen.waitForIdle()
        assertEquals(HomePart.Pinned, settings.home.value.parts.first())
        val moveUp = screen.onNode(hasText("Carry on listening") and SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions))
            .fetchSemanticsNode().config[SemanticsActions.CustomActions].first { it.label == "Move up" }
        screen.runOnUiThread { moveUp.action() }
        screen.waitForIdle()
        assertEquals(wanted, settings.home.value)
        assertEquals(wanted, Settings(context.getSharedPreferences("ui", Context.MODE_PRIVATE)).home.value)

        playlists.create("Night drive", songs)
        back()
        back()
        assertFalse(shows("Shuffle all 13 songs"))
        save("own-home")
        tap("Recently added songs")
        assertTrue(shows("Green Room 1"))
        save("own-recent-songs")
        back()
        tap("Recently added albums")
        assertTrue(shows("Ossia"))
        save("own-home-open")
        scrollTo("Night drive")
        tap("Night drive")
        assertTrue(shows("4 songs, 15 min"))
        back()
        scrollTo("Liked songs")
        tap("Liked songs")
        back()
        assertTrue(shows("Home"))

        settings.changeHome { copy(albums = RecentAs.Button) }
        screen.waitForIdle()
        scrollTo("Recently added albums")
        tap("Recently added albums")
        save("own-recent-albums")
        tap("Half Measures")
        back()
        // Back on the page the album was opened from.
        assertTrue(shows("Green Room") && shows("Plain Text"))
        back()
        settings.changeHome { copy(parts = emptyList()) }
        screen.waitForIdle()
        save("own-home-nothing")
        button("Settings").assertIsDisplayed()
    }

    @Test
    fun aNewVersionIsOfferedAndInstalled() {
        latest = answer("0.14")
        updates.checkNow()
        screen.waitUntil(5000) { shows("Crate 0.14 is out") }
        save("own-update-home")
        tap("What's new")
        assertEquals(Intent.ACTION_VIEW, shadowOf(activity).nextStartedActivity.action)
        // This time it says what is new, so there is no need for the browser.
        latest = answer("0.14", notes = "**Hello.**\\n\\n- **New:** Something nice.")
        updates.checkNow()
        screen.waitForIdle()
        tap("What's new")
        assertTrue(shows("What's new in 0.14") && shows("New Something nice."))
        save("own-update-notes")
        back()
        tap("Later")
        assertFalse(shows("Crate 0.14 is out"))
        button("Settings").performClick()
        screen.waitForIdle()
        save("own-update-settings")
        assertFalse(shows("Later"))
        tap("Update")
        screen.waitUntil(5000) { shows("Downloading, 1 of 8 MB") }
        save("own-update-downloading")
        tap("Cancel")
        assertTrue(shows("You have 0.13"))
    }
}

/** What GitHub says about a version whose file holds "new app". */
fun answer(version: String, sum: String = "sha256:0", size: Int = 7_940_645, notes: String = "") = """
    {"tag_name":"v$version","body":"$notes","html_url":"https://github.com/NotAI-fr/crate/releases/tag/v$version","assets":[
    {"name":"notes.txt","size":3,"browser_download_url":"https://example.com/notes.txt"},
    {"name":"crate.apk","size":$size,"digest":"$sum","browser_download_url":"https://example.com/crate.apk"}]}
"""
