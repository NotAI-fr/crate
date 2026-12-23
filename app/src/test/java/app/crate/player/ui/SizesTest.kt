package app.crate.player.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeRight
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import app.crate.player.library.Song
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.Config

/** Goes through every screen of a library that is a bit bigger. */
abstract class SizesTests : ScreenTest() {
    override fun moreSongs(music: File): List<Song> {
        fun album(path: String, artist: String, count: Int) = List(count) {
            val file = File(music, "$path/$it.mp3").apply { parentFile!!.mkdirs(); writeText("x") }
            Song(
                file.path, file.length(), file.lastModified(), "Song ${it + 1}", artist = artist,
                album = path.substringAfterLast('/'), track = it + 1, durationMs = 180_000L + it * 7_000, cover = coverOf(path),
                added = System.currentTimeMillis(),
            )
        }
        return album("Released/Green Room", "Lena Voss", 9) + album("Released/Half Measures", "Ossia", 11) +
            album("Released/Plain Text", "Typeface", 8) + album("Leaks", "Duo Tone", 14) + album("Late night", "Marrow", 5)
    }

    // A camera on the left and Android's buttons on the right, as on a phone held sideways, plus a bar at the top.
    override val insets: WindowInsetsCompat =
        if (context.resources.configuration.run { screenWidthDp > screenHeightDp && screenHeightDp < 480 }) {
            WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.displayCutout(), Insets.of(60, 0, 0, 0))
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, 48, 0, 0))
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 96, 0))
                .build()
        } else {
            WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, 48, 0, 0))
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, 36))
                .build()
        }

    protected val mini = SemanticsMatcher("mini player") {
        it.config.getOrNull(SemanticsActions.OnClick)?.label == "Open now playing"
    }

    protected fun tab(name: String) {
        screen.onNode((hasText(name) or hasContentDescription(name)) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
            .assertIsDisplayed().performClick()
        screen.waitForIdle()
    }

    protected fun tap(text: String) {
        screen.onAllNodesWithText(text).onFirst().performClick()
        screen.waitForIdle()
    }

    /** In a list, which may have to be scrolled first. */
    protected fun open(row: String) {
        screen.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(row))
        screen.onNode(hasText(row) and hasAnyAncestor(hasScrollToNodeAction())).performClick()
        screen.waitForIdle()
    }

    protected fun everyTab(name: String) {
        queue.play(List(4) { songs }.flatten(), startAt = 2)
        tab("Home")
        save("$name-home")
        tab("Library")
        save("$name-library")
        open("Mara Quill")
        save("$name-artist")
        tab("Queue")
        save("$name-queue")
        button("Played (2)").performClick()
        screen.waitForIdle()
        save("$name-played")
        tab("Folders")
        open("Released")
        save("$name-folders")
        open("Half Measures")
        save("$name-songs")
        tab("Home")
        button("Settings").performClick()
        screen.waitForIdle()
        save("$name-settings-list")
        settingsPage("Home & tabs")
        save("$name-settings-home")
        settingsPage("Look")
        save("$name-settings")
        while (screen.onAllNodes(hasContentDescription("Back")).fetchSemanticsNodes().isNotEmpty()) back()
    }

    /** From the list of settings, which is on screen already where it stays open beside the page. */
    protected fun settingsPage(name: String) {
        val row = hasText(name) and hasClickAction()
        if (screen.onAllNodes(row).fetchSemanticsNodes().isEmpty()) back()
        screen.onAllNodes(row).onFirst().performScrollTo().performClick()
        screen.waitForIdle()
    }

    /** Everything on now playing can be reached, and the last line of its menu too. */
    protected fun fullPlayer(name: String) {
        screen.onNode(mini).performClick()
        screen.waitForIdle()
        for (button in listOf("Cover", "Previous song", "Shuffle", "Repeat", "Consume", "Like", "Lyrics", "Queue", "Next song")) {
            button(button).assertIsDisplayed()
        }
        val root = screen.onAllNodes(isRoot()).onFirst().fetchSemanticsNode().boundsInRoot
        if (root.width > root.height) {
            // The cover is in the middle from top to bottom, with as much room before it as after the buttons.
            val cover = button("Cover").fetchSemanticsNode().boundsInRoot
            // Its length is written at the very end of the progress bar.
            val length = screen.onNodeWithText("3:51").fetchSemanticsNode().boundsInRoot
            assertEquals(root.center.y, cover.center.y, 2f)
            assertEquals(cover.left, root.right - length.right, 3f)
        }
        save("$name-playing")
        button("Queue").performClick()
        screen.waitForIdle()
        save("$name-playing-queue")
        button("More for Harbour Lights").performClick()
        screen.waitForIdle()
        screen.onNodeWithText("Stop").performScrollTo().performClick()
        screen.waitForIdle()
        assertTrue(queue.state.value!!.stopped)
    }
}

/** The same screens on anything from a tiny phone to a big tablet. */
class SizesTest : SizesTests() {
    @Test
    @Config(qualifiers = "w820dp-h360dp-land-night-xhdpi")
    fun aPlaylistCanBeNamedAboveTheKeyboard() {
        tab("Library")
        tap("Playlists")
        open("New playlist")
        save("sideways-playlist-name")
        val field = screen.onNode(hasSetTextAction()).fetchSemanticsNode().boundsInRoot
        val create = screen.onNodeWithText("Create").fetchSemanticsNode().boundsInRoot
        assertTrue(create.left > field.right && create.bottom <= field.bottom)
    }

    @Test
    @Config(qualifiers = "w320dp-h480dp-night-xhdpi")
    fun smallPhone() {
        everyTab("small")
        fullPlayer("small")
    }

    @Test
    @Config(qualifiers = "w820dp-h360dp-land-night-xhdpi")
    fun phoneHeldSideways() {
        everyTab("sideways")
        fullPlayer("sideways")
    }

    @Test
    @Config(qualifiers = "w480dp-h320dp-land-night-xhdpi")
    fun smallPhoneHeldSideways() {
        everyTab("small-sideways")
        fullPlayer("small-sideways")
    }

    @Test
    @Config(qualifiers = "w600dp-h960dp-night-xhdpi")
    fun smallTablet() {
        everyTab("small-tablet")
        fullPlayer("small-tablet")
    }

    @Test
    @Config(qualifiers = "w800dp-h1280dp-night-xhdpi")
    fun uprightTablet() {
        everyTab("tablet")
        fullPlayer("tablet")
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-night-xhdpi")
    fun wideTablet() {
        everyTab("wide")
        // Now playing is there already, so there is no mini player.
        screen.onAllNodes(mini).assertCountEquals(0)
        button("Cover").assertIsDisplayed().performClick()
        screen.waitUntil(10_000) { screen.onAllNodes(hasText("And every light along the bay")).fetchSemanticsNodes().isNotEmpty() }
        screen.waitForIdle()
        save("wide-lyrics-beside")
        screen.onNode(hasContentDescription("Queue") and !SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).performClick()
        screen.waitForIdle()
        save("wide-queue-beside")
        // The cover comes back from under the queue and the lyrics.
        screen.onNode(hasContentDescription("Queue") and !SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).performClick()
        button("Lyrics").performClick()
        screen.waitForIdle()
        button("Cover").assertIsDisplayed()

        button("More for Harbour Lights").performClick()
        tap("Full screen")
        screen.onAllNodesWithContentDescription("Cover").assertCountEquals(1)
        save("wide-playing")
        back()

        button("More for Harbour Lights").performClick()
        tap("Stop")
        assertTrue(queue.state.value!!.stopped)
        screen.onAllNodesWithContentDescription("Cover").assertCountEquals(0)
        save("wide-stopped")
        tab("Queue")
        button("Play").performClick()
        screen.waitForIdle()
        button("Cover").assertIsDisplayed()
        queue.clear()
        screen.waitForIdle()
        screen.onAllNodesWithContentDescription("Cover").assertCountEquals(0)
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-night-xhdpi")
    fun pushingNowPlayingOffTheScreenStops() {
        val queueButton = hasContentDescription("Queue") and !SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
        screen.onNode(queueButton).performClick()
        screen.waitForIdle()
        screen.onNodeWithText("Next songs (1)").assertIsDisplayed()
        // A little isn't enough.
        val title = screen.onNodeWithText("Night Ferry, 2024, track 3 of 12")
        title.performTouchInput { swipe(center, center + Offset(80f, 0f), durationMillis = 800) }
        screen.waitForIdle()
        assertFalse(queue.state.value!!.stopped)
        title.performTouchInput { down(center); repeat(6) { moveBy(Offset(40f, 0f)) } }
        screen.waitForIdle()
        save("wide-pushing")
        title.performTouchInput { repeat(6) { moveBy(Offset(40f, 0f)) }; up() }
        screen.waitForIdle()
        assertTrue(queue.state.value!!.stopped)
        screen.onAllNodes(queueButton).assertCountEquals(0)

        // It comes back in its place, with the cover instead of the queue.
        queue.play(songs)
        screen.waitForIdle()
        button("Cover").assertIsDisplayed()
        screen.onAllNodes(hasText("Next songs (3)") and isShown).assertCountEquals(0)
        val right = screen.onAllNodes(isRoot()).onFirst().fetchSemanticsNode().boundsInRoot.right
        assertTrue(screen.onNode(queueButton).fetchSemanticsNode().boundsInRoot.right < right)
        save("wide-back")

        // Undo brings it back as well.
        button("Cover").performTouchInput { swipeRight() }
        screen.waitForIdle()
        assertFalse(queue.state.value!!.stopped)
        screen.onNodeWithText("Night Ferry, 2024, track 1 of 12").performTouchInput { swipeRight() }
        screen.waitForIdle()
        assertTrue(queue.state.value!!.stopped)
        tap("Undo")
        button("Cover").assertIsDisplayed()
    }

    private val isShown = SemanticsMatcher("is shown") { it.boundsInRoot.height > 0 && it.boundsInRoot.width > 0 }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-night-xhdpi")
    fun settingsFillAWideScreen() {
        val right = screen.onAllNodes(isRoot()).onFirst().fetchSemanticsNode().boundsInRoot.right
        queue.clear()
        button("Settings").performClick()
        screen.waitForIdle()
        save("wide-settings-all")
        for (page in listOf("Home & tabs", "Now playing", "Lyrics", "Playback", "Queue & gestures", "Music & backup", "Look")) {
            settingsPage(page)
            save("wide-settings-$page")
        }
        // Names on the left of the page, and what to choose at its right edge.
        val name = screen.onNodeWithText("Mode").fetchSemanticsNode().boundsInRoot
        val choice = screen.onNodeWithText("Follow phone").fetchSemanticsNode().boundsInRoot
        assertTrue(name.left < right / 2 && choice.right > right * 0.95f)
        tap("Custom")
        save("wide-settings-custom")
        back()
        screen.onNodeWithText("Mode").assertExists()
        // The list is beside every page, so there is nothing in between.
        back()
        screen.onNodeWithText("Mode").assertDoesNotExist()
    }
}

/** With the text half as big again, as someone with poor eyesight may have it. */
class LargeTextTest : SizesTests() {
    override val fontScale = 1.5f

    @Test
    fun phone() {
        everyTab("text")
        fullPlayer("text")
    }

    @Test
    @Config(qualifiers = "w820dp-h360dp-land-night-xhdpi")
    fun phoneHeldSideways() {
        everyTab("text-sideways")
        fullPlayer("text-sideways")
    }
}
