package app.crate.player.ui

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import app.crate.player.library.Song
import app.crate.player.settings.Colours
import app.crate.player.settings.Mode
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/** The Library tab, its pages, liked songs and playlists. */
class LibraryScreenTest : ScreenTest() {
    override fun moreSongs(music: File): List<Song> {
        fun album(artist: String?, name: String?, year: Int?, vararg titles: String) = titles.mapIndexed { index, title ->
            val file = File(music, "${artist ?: "Loose"}/${name ?: "Loose"}/$title.mp3").apply { parentFile!!.mkdirs(); writeText("x") }
            Song(
                file.path, file.length(), file.lastModified(), title, artist, name,
                year = year, track = (index + 1).takeIf { name != null }, durationMs = 189_000 + index * 7000L, added = 1,
                cover = coverOf(name),
            )
        }
        return album("Mara Quill", "Small Hours", 2021, "Late Bus", "Second Wind") +
            album("Mara Quill", "Tidewrack", 2019, "Rope", "Salt Glass", "Undertow") +
            album("Duo Tone", "Split the Bill", 2023, "Two Nights", "Split the Bill", "Even") +
            album("Lena Voss", "Aisle or Window", 2022, "Aisle or Window", "Night Window") +
            album("Ossia", "Understudy", 2020, "Understudy", "Fire Door", "Paper Lantern") +
            album("Typeface", "Footnotes", 2018, "Footnotes") +
            album(null, null, null, "Recording 14")
    }

    private fun tab(name: String) {
        screen.onNode(hasText(name) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).performClick()
        screen.waitForIdle()
    }

    private fun tap(text: String) {
        screen.onNodeWithText(text).performClick()
        settle()
    }

    private fun press(description: String) {
        button(description).performClick()
        settle()
    }

    /** The lists are put together in the background. */
    private fun settle() {
        screen.waitForIdle()
        Thread.sleep(60)
        screen.waitForIdle()
    }

    private fun waitFor(text: String) = screen.waitUntil(5000) {
        screen.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun see(text: String) = screen.onNodeWithText(text).assertIsDisplayed()

    private fun titlesInQueue() = queue.state.value!!.entries.map { it.song.title }

    @Test
    fun artistsLeadToTheirAlbumsAndBack() {
        tab("Library")
        see("3 albums, 9 songs")
        see("No artist")
        save("library-artists")
        tap("3 albums, 9 songs")
        see("Albums (3)")
        see("Songs (9)")
        save("library-artist")

        tap("Play")
        assertEquals(
            listOf("Cast Off", "Low Water", "Harbour Lights", "Last Boat Out", "Late Bus", "Second Wind", "Rope", "Salt Glass", "Undertow"),
            titlesInQueue(),
        )
        tap("2024")
        see("2024, 4 songs")
        see("15 min, FLAC")
        playlists.toggleLiked(songs[1])
        playlists.toggleLiked(songs[2])
        queue.jumpTo(queue.state.value!!.entries[2].id)
        queue.togglePlaying()
        screen.mainClock.advanceTimeBy(5000)
        settle()
        save("library-album")

        back()
        see("Albums (3)")
        back()
        see("Duo Tone")
        back()
        see("Carry on listening")
        // The tab is where it was left, also deep inside.
        tab("Library")
        tap("Ossia")
        tab("Queue")
        tab("Library")
        see("Songs (3)")
        screen.onAllNodesWithText("Library").onFirst().performClick()
        settle()
        see("Duo Tone")

        screen.onNodeWithText("Typeface").performTouchInput { swipeRight(startX = 100f, endX = 400f) }
        settle()
        assertEquals("Footnotes", titlesInQueue().last())
    }

    @Test
    fun songsWithoutTagsCanBeFound() {
        tab("Library")
        tap("No artist")
        see("Recording 14")
        screen.onAllNodesWithText("Albums (0)").assertCountEquals(0)
        see("Songs (1)")
    }

    @Test
    fun songsCanBeLikedEverywhere() {
        tab("Library")
        tap("Playlists")
        tap("Liked songs")
        screen.onNodeWithText("Nothing here yet.", substring = true).assertIsDisplayed()
        save("library-liked-empty")
        tab("Queue")
        // Now playing: the heart, and holding the cover.
        screen.onAllNodesWithText(queue.state.value!!.current!!.song.title).onFirst().performClick()
        screen.waitForIdle()
        press("Like")
        val first = queue.state.value!!.current!!.song
        assertEquals(listOf(first.title), playlists.all.value!!.liked.songs.map { it.title })
        save("now-playing-liked")
        button("Cover").performTouchInput { longClick() }
        settle()
        assertEquals(emptyList<Song>(), playlists.all.value!!.liked.songs)
        screen.mainClock.autoAdvance = false
        button("Cover").performTouchInput { longClick() }
        screen.mainClock.advanceTimeBy(500)
        save("now-playing-held")
        screen.mainClock.autoAdvance = true
        settle()
        assertEquals(1, playlists.all.value!!.liked.songs.size)
        back()

        // From a menu in a list.
        tab("Folders")
        tap("Night Ferry")
        screen.onAllNodesWithContentDescription("Liked").assertCountEquals(1)
        press("More for Cast Off")
        save("song-menu")
        tap("Like")
        see("Added to Liked songs")
        screen.onAllNodesWithContentDescription("Liked").assertCountEquals(2)
        tab("Library")
        see("2 songs, 8 min")
        save("library-liked")
        press("More for Cast Off")
        tap("Unlike")
        screen.onAllNodesWithText("Cast Off").assertCountEquals(0)
        tap("Undo")
        see("Cast Off")
    }

    @Test
    fun playlistsCanBeMadeFilledAndDeleted() {
        tab("Library")
        tap("Playlists")
        tap("New playlist")
        save("playlist-name")
        screen.onNode(hasSetTextAction()).performTextReplacement(" Bus home ")
        tap("Create")
        waitFor("Bus home")
        see("0 songs")
        save("playlist-empty")
        back()
        tap("Album artists")
        press("More for Ossia")
        save("artist-menu")
        tap("Add to playlist")
        save("add-to-playlist")
        tap("Bus home")
        see("Added 3 songs to Bus home")
        press("More for Lena Voss")
        tap("Add to playlist")
        tap("New playlist")
        screen.onNode(hasSetTextAction()).performTextReplacement("Rainy")
        tap("Create")
        see("Added to Rainy")

        tap("Playlists")
        see("3 songs")
        screen.mainClock.advanceTimeBy(5000)
        settle()
        save("library-playlists")
        tap("Bus home")
        fun saved() = playlists.all.value!!.own.first().songs.map { it.title }
        // Without holding, it is only scrolling.
        val before = saved()
        button("Drag Paper Lantern").performTouchInput { drag(-160f, hold = false) }
        settle()
        assertEquals(before, saved())
        button("Drag Paper Lantern").performTouchInput { drag(-160f) }
        settle()
        assertEquals(3, saved().size)
        assert(saved().last() != "Paper Lantern")
        press("More for Fire Door")
        tap("Remove from Bus home")
        assertEquals(2, saved().size)
        tap("Undo")
        assertEquals(3, saved().size)
        screen.mainClock.advanceTimeBy(5000)
        save("playlist")

        press("More for Bus home")
        tap("Rename")
        screen.onNode(hasSetTextAction()).performTextReplacement("Bus")
        tap("Rename")
        see("Renamed to Bus")
        press("More for Bus")
        tap("Delete playlist")
        see("Deleted Bus")
        see("Your playlists")
        tap("Undo")
        waitFor("3 songs, 10 min")
    }

    @Test
    fun nowPlayingLeadsToTheAlbumAndArtist() {
        tab("Queue")
        screen.onAllNodesWithText("Harbour Lights").onFirst().performClick()
        screen.waitForIdle()
        save("now-playing")
        press("More for Harbour Lights")
        save("now-playing-menu")
        tap("Go to album")
        see("2024, 4 songs")

        tab("Queue")
        screen.onAllNodesWithText("Harbour Lights").onFirst().performClick()
        screen.waitForIdle()
        screen.onNodeWithText("Night Ferry, 2024, track 3 of 12").performClick()
        settle()
        see("2024, 4 songs")
        back()
        see("Albums (3)")
    }

    @Test
    fun inEveryColour() {
        songs.forEach { playlists.toggleLiked(it) }
        playlists.create("Bus home", songs.take(3))
        tab("Library")
        settle()
        for (colours in Colours.entries) for (mode in listOf(Mode.Dark, Mode.Light)) {
            settings.change { copy(colours = colours, mode = mode) }
            screen.mainClock.advanceTimeBy(1000)
            save("library-$colours-$mode")
            tap("Playlists")
            save("library-playlists-$colours-$mode")
            tap("Album artists")
        }
    }

    @Test
    fun tappingTheTabOnScreenLeadsBackToItsStart() {
        tab("Library")
        tap("Ossia")
        see("Fire Door")
        // Another tab in between changes nothing.
        tab("Queue")
        tab("Library")
        see("Fire Door")
        tab("Library")
        settle()
        see("Lena Voss")

        tab("Folders")
        val top = screen.onAllNodes(hasText("Music")).fetchSemanticsNodes().size
        tap("Night Ferry")
        see("Low Water")
        tab("Folders")
        settle()
        see("Night Ferry")
        assertEquals(top, screen.onAllNodes(hasText("Music")).fetchSemanticsNodes().size)
    }
}
