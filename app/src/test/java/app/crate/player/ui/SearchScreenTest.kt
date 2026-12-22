package app.crate.player.ui

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import app.crate.player.library.Song
import app.crate.player.settings.Colours
import app.crate.player.settings.Mode
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/** Searching, and the way to what was found and back. */
class SearchScreenTest : ScreenTest() {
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
            album("Typeface", "Late night", 2018, "Footnotes") +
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

    private val box get() = screen.onNode(hasSetTextAction())

    private fun type(text: String) {
        box.performTextReplacement(text)
        settle()
    }

    private val current get() = queue.state.value!!.current!!.song.title
    private val next get() = queue.state.value!!.next.map { it.song.title }

    @Test
    fun resultsLeadToWhatWasFoundAndBack() {
        press("Search")
        box.assertIsFocused()
        save("search-empty")
        type("night")
        waitFor("Mara Quill, 2024")
        see("In Typeface, 1 song")
        see("Lena Voss, 3:16")
        save("search")

        // Into the folder, further on in Folders, and all the way back.
        tap("In Typeface, 1 song")
        see("Songs in this folder (1)")
        back()
        waitFor("Mara Quill, 2024")
        tap("Mara Quill, 2024")
        see("2024, 4 songs")
        back()
        waitFor("Mara Quill, 2024")
        back()
        see("Carry on listening")

        // Starts empty again, and a tab leads away from it.
        press("Search")
        see("Search your music")
        tab("Folders")
        see("Folders (7)")
    }

    @Test
    fun closingTheSearchLeavesTheFolderThatWasOpen() {
        tab("Folders")
        tap("Ossia")
        press("Search")
        type("tidewrack")
        waitFor("In Mara Quill, 3 songs")
        tap("In Mara Quill, 3 songs")
        see("Songs in this folder (3)")
        back()
        waitFor("In Mara Quill, 3 songs")
        press("Close search")
        see("1 folder, 3 songs in total")
        // The usual way up still works.
        back()
        see("Folders (7)")
    }

    @Test
    fun aFoundSongPlaysAndTheQueueCarriesOn() {
        val before = next
        press("Search")
        type("two nights")
        waitFor("Duo Tone, 3:09")
        tap("Duo Tone, 3:09")
        assertEquals("Two Nights", current)
        assertEquals(before, next)
        see("Playing Two Nights, then the rest of the queue")
        save("search-played")
        tap("Undo")
        assertEquals("Harbour Lights", current)
        press("Add Two Nights to the queue")
        assertEquals(before + "Two Nights", next)
    }

    @Test
    fun longGroupsAreCutShort() {
        press("Search")
        type("a")
        waitFor("Show all 8 folders")
        save("search-many")
        screen.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText("Show all 8 folders"))
        tap("Show all 8 folders")
        screen.onAllNodesWithText("Show all 8 folders").fetchSemanticsNodes().let { assertEquals(0, it.size) }
        type("zzz")
        waitFor("Nothing found for \"zzz\".")
        save("search-nothing")
        press("Clear search")
        see("Search your music")
    }

    @Test
    fun inEveryColour() {
        playlists.toggleLiked(songs[2])
        press("Search")
        type("mara")
        for (colours in Colours.entries) for (mode in listOf(Mode.Dark, Mode.Light)) {
            settings.change { copy(colours = colours, mode = mode) }
            screen.mainClock.advanceTimeBy(1000)
            save("search-$colours-$mode")
        }
        tab("Library")
        save("search-button-library")
        tap("Ossia")
        save("search-button-artist")
        tab("Folders")
        save("search-button-folders")
        tab("Home")
        save("search-button-home")
    }
}
