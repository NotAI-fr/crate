package app.crate.player.ui

import android.content.Context
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import app.crate.player.library.Song
import app.crate.player.settings.Colours
import app.crate.player.settings.Mode
import app.crate.player.settings.Settings
import app.crate.player.settings.Tab
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/** Home, pinning folders, and choosing the tabs. */
class HomeTest : ScreenTest() {
    private val day = 24 * 60 * 60 * 1000L

    override fun moreSongs(music: File): List<Song> {
        val now = System.currentTimeMillis()
        fun album(path: String, artist: String, count: Int, daysAgo: Int, vararg titles: String) = List(count) {
            val file = File(music, "$path/$it.mp3").apply { parentFile!!.mkdirs(); writeText("x") }
            // The first songs have the latest dates of their own.
            file.setLastModified(now + (if (it < titles.size) 60 - it else -60) * 60_000L)
            Song(
                file.path, file.length(), file.lastModified(), titles.getOrElse(it) { _ -> "Song $it" },
                artist = artist, album = path.substringAfterLast('/'), durationMs = 180_000,
                cover = coverOf(path), added = now - daysAgo * day,
            )
        }
        return album("Released/Green Room", "Lena Voss", 9, 1) +
            album("Released/Half Measures", "Ossia", 11, 0, "Understudy", "Fire Door") +
            album("Released/Plain Text", "Typeface", 8, 40) + album("Leaks", "Duo Tone", 14, 20)
    }

    private fun tab(name: String) =
        screen.onNode(hasText(name) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))

    private fun tap(text: String) {
        screen.onNodeWithText(text).performClick()
        screen.waitForIdle()
    }

    @Test
    fun showsWhereToGoOn() {
        screen.onNodeWithText("Night Ferry, 1 left").assertIsDisplayed()
        screen.onNodeWithText("Pinned folders").assertIsDisplayed()
        screen.onNodeWithText("Recently added songs").assertIsDisplayed()
        // The songs of Night Ferry are new too, once the first look at the folders has noted when they came.
        screen.waitUntil(10_000) { screen.onAllNodesWithText("Ossia, added today").fetchSemanticsNodes().size == 2 }
        save("home-no-pins")

        tap("Shuffle all 46 songs")
        assertEquals(46, queue.state.value!!.entries.size)
        screen.onNodeWithText("Music on shuffle, 45 left").assertIsDisplayed()
        tap("Undo")
        screen.onNodeWithText("Night Ferry, 1 left").assertIsDisplayed()

        tap("Fire Door")
        assertEquals(5, queue.state.value!!.entries.size)
        queue.clear()
        screen.waitForIdle()
        screen.onAllNodesWithText("Carry on listening").assertCountEquals(0)
        save("home-empty-queue")
    }

    @Test
    fun foldersCanBePinnedAndUnpinned() {
        tab("Folders").performClick()
        screen.waitForIdle()
        screen.onNodeWithText("Leaks").performTouchInput { swipeLeft(startX = 300f, endX = 0f) }
        screen.waitForIdle()
        button("Pinned to Home").assertIsDisplayed()
        save("folders-pinned")
        button("More for Released").performClick()
        screen.waitForIdle()
        save("folder-menu")
        tap("Pin to Home")
        assertEquals(listOf("Leaks", "Released"), settings.pinned.value.map { it.substringAfterLast('/') })
        assertEquals(settings.pinned.value, Settings(context.getSharedPreferences("ui", Context.MODE_PRIVATE)).pinned.value)

        tab("Home").performClick()
        screen.mainClock.advanceTimeBy(5000)
        screen.waitForIdle()
        save("home")
        screen.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText("Recently added albums"))
        screen.waitForIdle()
        save("home-albums")
        screen.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText("Carry on listening"))
        for (colours in Colours.entries) for (mode in listOf(Mode.Dark, Mode.Light)) {
            settings.change { copy(colours = colours, mode = mode) }
            screen.mainClock.advanceTimeBy(1000)
            save("home-$colours-$mode")
        }

        screen.onNodeWithText("Leaks").performTouchInput { swipeLeft(startX = 300f, endX = 0f) }
        screen.waitForIdle()
        assertEquals(1, settings.pinned.value.size)
        tap("Undo")
        assertEquals(listOf("Leaks", "Released"), settings.pinned.value.map { it.substringAfterLast('/') })
        screen.onNodeWithText("Leaks").performTouchInput { swipeRight(startX = 100f, endX = 400f) }
        screen.waitForIdle()
        assertEquals(18, queue.state.value!!.entries.size)
    }

    @Test
    fun goingBackLeadsWhereYouCameFrom() {
        pinHalfMeasures()
        tap("Half Measures")
        screen.onNodeWithText("Songs in this folder (11)").assertIsDisplayed()
        back()
        screen.onNodeWithText("Carry on listening").assertIsDisplayed()

        // Up and out of it first, once it was left for the folder above.
        tap("Half Measures")
        tap("Released")
        back()
        screen.onNodeWithText("Folders (3)").assertIsDisplayed()
        back()
        screen.onNodeWithText("Carry on listening").assertIsDisplayed()
    }

    @Test
    fun albumsOpenFromHomeAndLeadBack() {
        fun openAlbum() {
            screen.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText("Recently added albums"))
            tap("Half Measures")
            screen.onNodeWithText("11 songs").assertIsDisplayed()
        }
        openAlbum()
        back()
        screen.onNodeWithText("Recently added albums").assertIsDisplayed()

        // By way of the artist, back goes on through the Library.
        openAlbum()
        screen.onAllNodesWithText("Ossia").onFirst().performClick()
        screen.waitForIdle()
        back()
        screen.onNodeWithText("Album artists").assertIsDisplayed()
        back()
        screen.onNodeWithText("Recently added albums").assertIsDisplayed()
    }

    @Test
    fun homeShowsAsManyAsChosenAndTheRestIsBehindShowAll() {
        fun scrollTo(text: String) {
            screen.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText(text))
            screen.waitForIdle()
        }
        scrollTo("Recently added albums")
        screen.onAllNodesWithText(", added today", substring = true).assertCountEquals(5)
        save("recent-home")
        button("Show all recently added songs").performClick()
        screen.waitForIdle()
        screen.onNodeWithText("Today").assertIsDisplayed()
        save("recent-all-songs")
        scrollTo("Yesterday")
        save("recent-all-songs-lower")
        // Counted from the top of the page, not of the day: 11 came today.
        val second = library.songs.value!!.values.filter { it.album == "Green Room" }.sortedByDescending { it.modified }
        screen.onAllNodesWithText("Lena Voss, 3:00").onFirst().performClick()
        screen.waitForIdle()
        assertEquals("Green Room", queue.state.value!!.current!!.song.album)
        assertEquals(second.size + 8 + 14 - 1, queue.state.value!!.next.size)
        back()
        scrollTo("Recently added albums")
        button("Show all recently added albums").performClick()
        screen.waitForIdle()
        // The message about what plays now goes away.
        screen.mainClock.advanceTimeBy(10_000)
        save("recent-all-albums")
        back()

        button("Settings").performClick()
        tap("Home & tabs")
        tap("Recently added songs")
        save("recent-settings")
        screen.onNode(hasContentDescription("Songs on Home") and hasSetProgress).performSemanticsAction(SemanticsActions.SetProgress) { it(17f) }
        screen.waitForIdle()
        assertEquals(20, settings.home.value.songCount)
        assertEquals(settings.home.value, Settings(context.getSharedPreferences("ui", Context.MODE_PRIVATE)).home.value)
        tap("Button")
        screen.mainClock.advanceTimeBy(1000)
        screen.onAllNodesWithText("Songs on Home").assertCountEquals(0)
    }

    private val hasSetProgress = SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress)

    private fun pinHalfMeasures() {
        settings.changePinned { this + File(songs.first().path).parentFile!!.resolveSibling("Released/Half Measures").path }
        screen.waitForIdle()
    }

    @Test
    fun swipingAlongTheTabsMovesOneTab() {
        fun swipe(by: Float) {
            tab("Folders").performTouchInput { down(center); repeat(6) { moveBy(Offset(by / 6, 0f)) }; up() }
            screen.waitForIdle()
        }
        swipe(-200f)
        screen.onNodeWithText("Folders (3)").assertIsDisplayed()
        swipe(-200f)
        screen.onNodeWithText("Album artists").assertIsDisplayed()
        swipe(-200f)
        screen.onNodeWithText("Playing now").assertIsDisplayed()
        swipe(-200f)
        screen.onNodeWithText("Playing now").assertIsDisplayed()
        swipe(200f)
        swipe(200f)
        screen.onNodeWithText("Folders (3)").assertIsDisplayed()
    }

    @Test
    fun tabsCanBeHiddenShownAndMoved() {
        button("Settings").performClick()
        tap("Home & tabs")
        save("bottom-bar")
        button("Drag Queue").performScrollTo().performTouchInput { drag(-160f, hold = false) }
        screen.waitForIdle()
        assertEquals(Tab.Queue, settings.tabs.value.last())
        button("Drag Queue").performScrollTo().performTouchInput { drag(-120f) }
        screen.waitForIdle()
        assertEquals(listOf(Tab.Home, Tab.Folders, Tab.Queue, Tab.Library), settings.tabs.value)
        assertEquals(settings.tabs.value, Settings(context.getSharedPreferences("ui", Context.MODE_PRIVATE)).tabs.value)

        button("Hide Home").performScrollTo().performClick()
        screen.waitForIdle()
        save("bottom-bar-hidden")
        assertEquals(listOf(Tab.Folders, Tab.Queue, Tab.Library), settings.tabs.value)
        button("Hide Folders").performScrollTo().performClick()
        screen.waitForIdle()
        button("Hide Library").performScrollTo().performClick()
        screen.waitForIdle()
        // The last one stays.
        screen.onAllNodesWithContentDescription("Hide Queue").assertCountEquals(0)

        // The settings can always be found again.
        tab("Queue").performClick()
        screen.waitForIdle()
        screen.onNodeWithText("Playing now").assertIsDisplayed()
        button("Settings").performClick()
        tap("Home & tabs")
        button("Show Home").performScrollTo().performClick()
        screen.waitForIdle()
        tab("Home").performClick()
        screen.waitForIdle()
        pinHalfMeasures()
        // Folders open from Home without a tab of their own.
        tap("Half Measures")
        screen.onNodeWithText("Songs in this folder (11)").assertIsDisplayed()
        back()
        screen.onNodeWithText("Carry on listening").assertIsDisplayed()
    }

    @Test
    fun withoutHomeThereIsNothingToPinTo() {
        tab("Folders").performClick()
        settings.changeTabs { this - Tab.Home }
        screen.waitForIdle()
        button("More for Released").performClick()
        screen.waitForIdle()
        screen.onAllNodesWithText("Pin to Home").assertCountEquals(0)
    }
}
