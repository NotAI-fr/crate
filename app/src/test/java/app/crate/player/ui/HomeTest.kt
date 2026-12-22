package app.crate.player.ui

import android.content.Context
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
        fun album(path: String, count: Int, daysAgo: Int) = List(count) {
            val file = File(music, "$path/$it.mp3").apply { parentFile!!.mkdirs(); writeText("x") }
            Song(
                file.path, file.length(), file.lastModified(), "Song $it",
                artist = "Ossia", durationMs = 180_000, added = now - daysAgo * day,
            )
        }
        return album("Released/Green Room", 9, 1) + album("Released/Half Measures", 11, 0) +
            album("Released/Plain Text", 8, 40) + album("Leaks", 14, 20)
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
        screen.onNodeWithText("11 songs, added today").assertIsDisplayed()
        screen.onNodeWithText("9 songs, added yesterday").assertIsDisplayed()
        save("home-no-pins")

        tap("Shuffle all 46 songs")
        assertEquals(46, queue.state.value!!.entries.size)
        screen.onNodeWithText("Music on shuffle, 45 left").assertIsDisplayed()
        tap("Undo")
        screen.onNodeWithText("Night Ferry, 1 left").assertIsDisplayed()

        button("Play Half Measures").performClick()
        assertEquals(11, queue.state.value!!.entries.size)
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
        // Not a second time under the new ones.
        screen.onAllNodesWithText("Leaks").assertCountEquals(1)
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
        tap("Bottom bar")
        save("bottom-bar")
        button("Drag Queue").performTouchInput { down(center); repeat(20) { moveBy(Offset(0f, -8f), 30) }; advanceEventTime(300); up() }
        screen.waitForIdle()
        assertEquals(listOf(Tab.Home, Tab.Folders, Tab.Queue, Tab.Library), settings.tabs.value)
        assertEquals(settings.tabs.value, Settings(context.getSharedPreferences("ui", Context.MODE_PRIVATE)).tabs.value)

        button("Hide Home").performClick()
        screen.waitForIdle()
        save("bottom-bar-hidden")
        assertEquals(listOf(Tab.Folders, Tab.Queue, Tab.Library), settings.tabs.value)
        button("Hide Folders").performClick()
        screen.waitForIdle()
        button("Hide Library").performClick()
        screen.waitForIdle()
        // The last one stays.
        screen.onAllNodesWithContentDescription("Hide Queue").assertCountEquals(0)

        // The settings can always be found again.
        tab("Queue").performClick()
        screen.waitForIdle()
        screen.onNodeWithText("Playing now").assertIsDisplayed()
        button("Settings").performClick()
        tap("Bottom bar")
        button("Show Home").performClick()
        screen.waitForIdle()
        tab("Home").performClick()
        screen.waitForIdle()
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
