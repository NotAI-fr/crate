package app.crate.player.ui

import android.app.AppOpsManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Process
import androidx.annotation.OptIn
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.media3.common.util.UnstableApi
import androidx.media3.test.utils.TestExoPlayerBuilder
import androidx.media3.test.utils.robolectric.RobolectricUtil
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.crate.player.library.Covers
import app.crate.player.library.FileTags
import app.crate.player.library.Library
import app.crate.player.library.Song
import app.crate.player.library.SongDatabase
import app.crate.player.playback.PlayQueue
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowEnvironment

/** Goes through the real screens with made-up songs, on a screen the size of the Redmi A5's. */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, qualifiers = "w360dp-h820dp-night-xhdpi")
class NowPlayingTest {
    @get:Rule
    val temp = TemporaryFolder()

    @get:Rule
    val screen = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(Dispatchers.Main + Job())
    private lateinit var database: SongDatabase
    private lateinit var queue: PlayQueue
    private lateinit var songs: List<Song>

    private val current get() = queue.state.value?.current?.song?.title

    @Before
    fun setUp() {
        ShadowEnvironment.addExternalDir("phone")
        shadowOf(context.getSystemService(AppOpsManager::class.java)).setMode(
            "android:manage_external_storage", Process.myUid(), context.packageName, AppOpsManager.MODE_ALLOWED,
        )
        // The simulated phone crashes when its first picture files are opened by several threads at once.
        BitmapFactory.decodeFile(temp.newFile().path)
        val folder = temp.newFolder("Music", "Night Ferry")
        val covers = Covers(temp.newFolder("covers"))
        songs = listOf("Cast Off", "Low Water", "Harbour Lights", "Last Boat Out").mapIndexed { index, title ->
            val file = File(folder, "$title.flac").apply { writeBytes(silence) }
            // The library for reading tags and lyrics inside songs only works on a phone.
            File(folder, "$title.lrc").writeText("Words of $title")
            Song(
                file.path, file.length(), file.lastModified(), title,
                artist = "Mara Quill", album = "Night Ferry", year = 2024, track = index + 1, trackTotal = 12,
                durationMs = 231_000, bitrate = 1012, sampleRate = 44_100,
                cover = covers.save(file, picture(index)),
            )
        }
        File(folder, "Harbour Lights.lrc").writeText(
            listOf(
                "The engine hums below the floor", "We left the radio on the shore", "And every light along the bay",
                "Is counting down the miles for me", "I'll write it all another day", "When there is less of it to see",
                "", "The harbour lights are out again", "The harbour lights are out",
            ).mapIndexed { index, line -> "[00:%02d.00]%s".format(index * 5 + 5, line) }.joinToString("\n"),
        )
        database = Room.inMemoryDatabaseBuilder(context, SongDatabase::class.java).allowMainThreadQueries().build()
        runBlocking { database.songs().save(songs) }
        val library = Library(
            scope, database.songs(), covers, context.getSharedPreferences("ui", Context.MODE_PRIVATE),
            reader = { FileTags() }, hasAccess = { true },
        )
        library.addRoot(folder.parent!!)
        val player = TestExoPlayerBuilder(context).build()
        queue = PlayQueue(player, scope, File(temp.root, "queue.json"))
        scope.launch { queue.restore(songs.associateBy { it.path }) }
        RobolectricUtil.runMainLooperUntil { queue.state.value != null }
        queue.play(songs, startAt = 2)
        queue.togglePlaying()

        screen.setContent { CrateTheme { CrateScreen(library, queue, covers) } }
        screen.waitUntil(10_000) {
            screen.onAllNodes(hasText("Harbour Lights")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @After
    fun tearDown() {
        scope.cancel()
        queue.player.release()
        database.close()
    }

    /** A quiet WAV file as long as the songs say they are. */
    private val silence: ByteArray by lazy {
        val rate = 8000
        val sound = rate * 231
        ByteBuffer.allocate(44 + sound).order(ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray()).putInt(36 + sound).put("WAVEfmt ".toByteArray()).putInt(16)
            .putShort(1).putShort(1).putInt(rate).putInt(rate).putShort(1).putShort(8)
            .put("data".toByteArray()).putInt(sound)
            .array().apply { fill(128.toByte(), fromIndex = 44) }
    }

    private fun picture(index: Int): ByteArray {
        val size = 720
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(listOf(Color.rgb(90, 30, 90), Color.WHITE, Color.rgb(24, 48, 76), Color.rgb(60, 120, 60))[index])
        canvas.drawCircle(500f, 300f, 130f, Paint().apply { color = Color.rgb(243, 166, 92) })
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    /** Saves a picture to look at when SCREENS names a folder. */
    private fun save(name: String) {
        screen.waitForIdle()
        val folder = System.getenv("SCREENS") ?: return
        val picture = screen.onAllNodes(isRoot()).onFirst().captureToImage().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, true)
        // A sheet is a window of its own on top.
        ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }?.window?.decorView?.draw(Canvas(picture))
        File(folder, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun button(name: String) = screen.onNodeWithContentDescription(name)

    private fun open() {
        screen.onNode(SemanticsMatcher("opens now playing") {
            it.config.getOrNull(SemanticsActions.OnClick)?.label == "Open now playing"
        }).performClick()
        button("Cover").assertIsDisplayed()
    }

    private fun isClosed() = screen.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Lyrics")))
        .fetchSemanticsNodes().isEmpty()

    @Test
    fun showsTheSongAndItsDetails() {
        open()
        screen.onNodeWithText("Mara Quill").assertIsDisplayed()
        screen.onNodeWithText("Night Ferry, 2024, track 3 of 12").assertIsDisplayed()
        screen.onNodeWithText("FLAC, 1012 kbps, 44.1 kHz").assertIsDisplayed()
        queue.toggleConsume()
        queue.seekTo(84_000)
        queue.togglePlaying()
        screen.mainClock.advanceTimeBy(1000)
        save("now-playing")
    }

    @Test
    fun swipingTheCoverChangesTheSong() {
        open()
        button("Cover").performTouchInput { swipeLeft() }
        screen.waitForIdle()
        assertEquals("Last Boat Out", current)
        button("Cover").performTouchInput { swipeRight() }
        screen.waitForIdle()
        button("Cover").performTouchInput { swipeRight() }
        screen.waitForIdle()
        assertEquals("Low Water", current)
        // A small nudge does nothing.
        button("Cover").performTouchInput { swipeLeft(startX = centerX, endX = centerX - 60, durationMillis = 1000) }
        screen.waitForIdle()
        assertEquals("Low Water", current)
        save("after-swiping")
    }

    @Test
    fun tappingTheCoverShowsLyricsAndTappingThoseGoesBack() {
        open()
        queue.seekTo(16_000)
        button("Cover").performClick()
        screen.waitUntil(10_000) {
            screen.onAllNodes(hasText("And every light along the bay"), useUnmergedTree = true).fetchSemanticsNodes().any {
                it.config.getOrNull(SemanticsProperties.Selected) == true
            }
        }
        screen.mainClock.advanceTimeBy(2000)
        save("lyrics")
        screen.onNodeWithText("And every light along the bay", useUnmergedTree = true).performTouchInput { down(center); up() }
        button("Cover").assertIsDisplayed()

        queue.next()
        button("Lyrics").performClick()
        screen.waitUntil(10_000) { screen.onAllNodes(hasText("Words of Last Boat Out")).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun aTapLeavesTheLyricsEvenWhileTheyScroll() {
        open()
        queue.seekTo(1_000)
        button("Lyrics").performClick()
        screen.waitUntil(10_000) { screen.onAllNodes(hasText("And every light along the bay")).fetchSemanticsNodes().isNotEmpty() }
        screen.waitForIdle()
        screen.mainClock.autoAdvance = false
        queue.seekTo(41_000)
        // Long enough to notice the jump and start scrolling, not long enough to arrive.
        screen.mainClock.advanceTimeBy(350)
        screen.onRoot().performTouchInput { down(center); up() }
        screen.mainClock.autoAdvance = true
        screen.waitForIdle()
        button("Cover").assertIsDisplayed()
    }

    @Test
    fun draggingTheBarMovesTheSong() {
        open()
        screen.onNode(SemanticsMatcher("bar") { it.config.getOrNull(SemanticsProperties.ProgressBarRangeInfo) is ProgressBarRangeInfo })
            .performTouchInput { down(center.copy(x = width * 0.1f)); moveTo(center); moveTo(center.copy(x = width * 0.75f)); up() }
        screen.waitForIdle()
        assertTrue("${queue.positionMs}", queue.positionMs in 160_000..185_000)
    }

    @Test
    fun swipingDownClosesAndUpSlidesTheQueueInPlace() {
        open()
        screen.onNodeWithText("Mara Quill").performTouchInput { swipeDown(endY = 900f) }
        screen.waitForIdle()
        assertTrue(isClosed())

        screen.onNodeWithContentDescription("Next song").performTouchInput { swipeUp(endY = -900f) }
        screen.waitForIdle()
        button("Cover").assertIsDisplayed()

        val queueButton = button("Queue").fetchSemanticsNode().boundsInRoot
        screen.onNodeWithText("Mara Quill").performTouchInput { swipeUp(endY = -900f) }
        screen.onNodeWithText("Next songs (1)").assertIsDisplayed()
        save("queue-panel")
        assertEquals(queueButton, button("Queue").fetchSemanticsNode().boundsInRoot)
        // Pulling down closes the queue first.
        screen.onNodeWithText("Last Boat Out").performTouchInput { swipeDown(endY = 700f) }
        button("Cover").assertIsDisplayed()
        button("Queue").performClick()
        screen.onNodeWithText("Next songs (1)").assertIsDisplayed()
        button("Lyrics").performClick()
        screen.waitForIdle()
        assertEquals(queueButton, button("Queue").fetchSemanticsNode().boundsInRoot)
    }

    @Test
    fun pushingTheMiniPlayerDownStopsAndTheQueueCanCarryOn() {
        val mini = SemanticsMatcher("mini") { it.config.getOrNull(SemanticsActions.OnClick)?.label == "Open now playing" }
        // The tab, not the button on the folder.
        screen.onNode(hasText("Queue") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).performClick()
        screen.waitForIdle()
        save("queue")
        // On the Queue tab as well, in its usual place.
        screen.onNode(mini).performTouchInput { swipeDown(startY = 10f, endY = 150f) }
        screen.waitForIdle()
        assertTrue(queue.state.value!!.stopped)
        assertEquals(0, screen.onAllNodes(mini).fetchSemanticsNodes().size)
        save("stopped")

        button("Play").performClick()
        screen.waitForIdle()
        screen.onNode(mini).assertIsDisplayed()
        assertEquals("Harbour Lights", current)
    }

    @Test
    fun theMenuOffersWhatHasNoButton() {
        open()
        button("More for Harbour Lights").performClick()
        listOf("Go to folder", "Stop after this song", "Sleep timer", "Song details", "Stop").forEach {
            screen.onNodeWithText(it).assertIsDisplayed()
        }
        save("menu")
        screen.onNodeWithText("Sleep timer").performClick()
        screen.onNodeWithText("30 minutes").performClick()
        screen.waitForIdle()
        assertTrue(queue.state.value!!.sleepAt != null)
        button("More for Harbour Lights").performClick()
        screen.onNodeWithText("Stop").performClick()
        screen.waitForIdle()
        assertTrue(isClosed())
        assertTrue(queue.state.value!!.stopped)
    }

    /** The next swipe can begin while the cover of the last one is still sliding. */
    @Test
    fun everyFastSwipeCounts() {
        queue.play(List(3) { songs }.flatten())
        open()
        screen.mainClock.autoAdvance = false
        val finger = screen.onNode(isRoot())
        repeat(6) {
            finger.performTouchInput { down(Offset(centerX + 150, 400f)) }
            repeat(7) {
                screen.mainClock.advanceTimeByFrame()
                finger.performTouchInput { moveBy(Offset(-43f, 0f), delayMillis = 16) }
            }
            finger.performTouchInput { up() }
            screen.mainClock.advanceTimeBy(100)
        }
        screen.mainClock.autoAdvance = true
        screen.waitForIdle()
        assertEquals(6, queue.state.value!!.index)
    }

    @Test
    fun theQueueInNowPlayingOpensAtTheNextSong() {
        queue.play(List(8) { songs }.flatten(), startAt = 6)
        open()
        button("Queue").performClick()
        screen.waitForIdle()
        button("Queue").performClick()
        screen.waitForIdle()
        queue.previousSong()
        button("Queue").performClick()
        screen.waitForIdle()
        val top = screen.onNodeWithText("Next songs (26)").fetchSemanticsNode().boundsInRoot.bottom
        // The song that was playing before is the next one again.
        val first = screen.onAllNodesWithContentDescription("Remove Harbour Lights").onFirst().fetchSemanticsNode().boundsInRoot
        val second = screen.onAllNodesWithContentDescription("Remove Last Boat Out").onFirst().fetchSemanticsNode().boundsInRoot
        assertTrue(first.top >= top && first.top < second.top)
    }

    @Test
    fun swipingTheMiniPlayerChangesTheSong() {
        save("mini-player")
        screen.onNode(SemanticsMatcher("mini") {
            it.config.getOrNull(SemanticsActions.OnClick)?.label == "Open now playing"
        }).performTouchInput { swipeLeft(startX = width * 0.6f, endX = 20f) }
        screen.waitForIdle()
        assertEquals("Last Boat Out", current)
        assertTrue(isClosed())
    }
}
