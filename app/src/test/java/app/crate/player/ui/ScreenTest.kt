package app.crate.player.ui

import android.app.Activity
import android.app.AppOpsManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Process
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.annotation.OptIn
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.WindowInsets
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.then
import androidx.core.view.WindowInsetsCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.test.utils.TestExoPlayerBuilder
import androidx.media3.test.utils.robolectric.RobolectricUtil
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.crate.player.equaliser.Equaliser
import app.crate.player.equaliser.Output
import app.crate.player.equaliser.OutputKind
import app.crate.player.equaliser.Volume
import app.crate.player.history.History
import app.crate.player.history.PlayDatabase
import app.crate.player.library.ArtistPictures
import app.crate.player.library.Covers
import app.crate.player.library.FileTags
import app.crate.player.library.Library
import app.crate.player.library.PlaylistDatabase
import app.crate.player.library.PlaylistFiles
import app.crate.player.library.Playlists
import app.crate.player.library.ScanState
import app.crate.player.library.Song
import app.crate.player.library.SongDatabase
import app.crate.player.playback.PlayQueue
import app.crate.player.radio.Radio
import app.crate.player.radio.SoundDatabase
import app.crate.player.radio.Sounds
import app.crate.player.settings.Settings
import app.crate.player.updates.Updates
import app.crate.player.updates.Web
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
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
abstract class ScreenTest {
    @get:Rule
    val temp = TemporaryFolder()

    @get:Rule
    val screen = createComposeRule()

    protected val context: Context = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(Dispatchers.Main + Job())
    private lateinit var database: SongDatabase
    private lateinit var covers: Covers
    private lateinit var playlistDatabase: PlaylistDatabase
    protected lateinit var library: Library
    protected lateinit var artistPictures: ArtistPictures
    protected lateinit var playlists: Playlists
    protected lateinit var playlistFiles: PlaylistFiles
    private lateinit var playDatabase: PlayDatabase
    protected lateinit var history: History
    private lateinit var soundDatabase: SoundDatabase
    protected lateinit var sounds: Sounds
    protected lateinit var equaliser: Equaliser
    protected val output = MutableStateFlow(Output(OutputKind.Bluetooth, "Sony WF-C510"))
    protected val volume = MutableStateFlow<Volume?>(Volume(9, 15))
    protected lateinit var queue: PlayQueue
    protected lateinit var settings: Settings
    protected lateinit var updates: Updates

    /** What GitHub answers. Null is no connection. */
    protected var latest: String? = null
    /** A download is done once something is sent here. */
    protected val downloads = Channel<Unit>(Channel.UNLIMITED)
    protected val installed = mutableListOf<File>()
    /** The Crate that is installed. */
    protected open val version = "0.13"
    protected lateinit var songs: List<Song>
    protected lateinit var activity: Activity
        private set
    private lateinit var backButton: OnBackPressedDispatcher

    /** Moves a finger by [y] in small steps. With [hold], it first rests for a moment, which picks a row up. */
    protected fun TouchInjectionScope.drag(y: Float, hold: Boolean = true) {
        down(center)
        if (hold) advanceEventTime(350)
        repeat(20) { moveBy(Offset(0f, y / 20), 30) }
        advanceEventTime(300)
        up()
    }

    @Before
    fun setUp() {
        ShadowEnvironment.addExternalDir("phone")
        shadowOf(context.getSystemService(AppOpsManager::class.java)).setMode(
            "android:manage_external_storage", Process.myUid(), context.packageName, AppOpsManager.MODE_ALLOWED,
        )
        // The simulated phone crashes when its first picture files are opened by several threads at once.
        BitmapFactory.decodeFile(temp.newFile().path)
        val folder = temp.newFolder("Music", "Night Ferry")
        covers = Covers(temp.newFolder("covers"))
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
        runBlocking { database.songs().save(songs + moreSongs(folder.parentFile!!)) }
        library = Library(
            scope, database.songs(), covers, context.getSharedPreferences("ui", Context.MODE_PRIVATE),
            reader = { FileTags() }, hasAccess = { true },
        )
        library.addRoot(folder.parent!!)
        artistPictures = ArtistPictures(scope, library, covers, context.getSharedPreferences("artists", Context.MODE_PRIVATE))
        playlistDatabase = Room.inMemoryDatabaseBuilder(context, PlaylistDatabase::class.java).allowMainThreadQueries().build()
        playlists = Playlists(scope, playlistDatabase.playlists(), library.songs, library.scan.map { it == ScanState.Idle }, library.ignored)
        playlistFiles = PlaylistFiles(
            scope, playlists, playlistDatabase.playlists(), library.songs, library.scan.map { it == ScanState.Idle }, library.roots,
            library.ignored, context.getSharedPreferences("ui", Context.MODE_PRIVATE), hasAccess = { true },
        )
        val player = TestExoPlayerBuilder(context).build()
        queue = PlayQueue(player, scope, File(temp.root, "queue.json"))
        scope.launch { queue.restore(songs.associateBy { it.path }) }
        RobolectricUtil.runMainLooperUntil { queue.state.value != null }
        queue.play(songs, startAt = 2)
        queue.togglePlaying()

        playDatabase = Room.inMemoryDatabaseBuilder(context, PlayDatabase::class.java).build()
        history = History(scope, playDatabase.plays())
        soundDatabase = Room.inMemoryDatabaseBuilder(context, SoundDatabase::class.java).build()
        sounds = Sounds(scope, soundDatabase.sounds(), library.songs, ::soundOf, works = true, styles = stylesOf(library.songs))
        val radio = Radio(sounds, library.songs) { emptyMap() }
        settings = Settings(context.getSharedPreferences("ui", Context.MODE_PRIVATE))
        equaliser = Equaliser(scope, settings, output, volume, { volume.value = volume.value?.copy(now = it) }) { output.value = Output.speaker }
        updates = Updates(
            scope, settings, context.getSharedPreferences("updates", Context.MODE_PRIVATE), File(temp.root, "updates"), version,
            object : Web {
                override suspend fun text(address: String) = latest ?: throw IOException("offline")
                override suspend fun download(address: String, to: File, onProgress: (Long) -> Unit) {
                    onProgress(1_000_000)
                    downloads.receive()
                    to.writeText("new app")
                }
            },
            installed::add,
            { context.assets.open("changelog.md").bufferedReader().use { it.readText() } },
        )
        screen.setContent {
            activity = LocalActivity.current!!
            backButton = LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
            val appearance by settings.appearance.collectAsState()
            CrateTheme(appearance) {
                // The mark a touch leaves doesn't fade here, so it would be in every picture.
                CompositionLocalProvider(LocalRippleConfiguration provides null) {
                    val app = @Composable { CrateScreen(library, playlists, playlistFiles, history, queue, covers, artistPictures, settings, updates, sounds, radio, equaliser) }
                    if (insets == null && fontScale == 1f) {
                        app()
                    } else {
                        // Puts the app in a view of its own, where touches arrive a little differently.
                        val given = DeviceConfigurationOverride.WindowInsets(insets ?: WindowInsetsCompat.CONSUMED)
                        DeviceConfigurationOverride(given then DeviceConfigurationOverride.FontScale(fontScale), app)
                    }
                }
            }
        }
        screen.waitUntil(10_000) {
            screen.onAllNodes(hasText("Harbour Lights")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    /** Stands in for listening to a song. */
    protected open suspend fun soundOf(file: File): FloatArray = FloatArray(23) { file.name.hashCode() % (it + 5) / 10f }

    /** For tests of what comes after [soundOf]. */
    protected open fun stylesOf(songs: StateFlow<Map<String, Song>?>): Sounds? = null

    /** What the camera and Android's own bars take up along the edges. */
    protected open val insets: WindowInsetsCompat? = null

    /** How big the text is that the phone asks for. */
    protected open val fontScale = 1f

    /** Songs that are in the library but not in the queue. Their files must exist. */
    protected open fun moreSongs(music: File): List<Song> = emptyList()

    @After
    fun tearDown() {
        scope.cancel()
        queue.player.release()
        database.close()
        playlistDatabase.close()
        playDatabase.close()
        soundDatabase.close()
    }

    /** A made-up cover, always the same one for the same name. */
    protected fun coverOf(name: String?): String? = name?.let { covers.save(temp.root, picture(it.length % 4)) }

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
    protected fun save(name: String) {
        screen.waitForIdle()
        val folder = System.getenv("SCREENS") ?: return
        val picture = screen.onAllNodes(isRoot()).onFirst().captureToImage().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, true)
        // A sheet is a window of its own on top.
        ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }?.window?.decorView?.draw(Canvas(picture))
        File(folder, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    protected fun back() {
        screen.runOnUiThread { backButton.onBackPressed() }
        screen.waitForIdle()
    }

    protected fun button(name: String) = screen.onNodeWithContentDescription(name)
}
