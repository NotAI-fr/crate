package app.crate.player.library

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class)
class ArtistPicturesTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private var scope = CoroutineScope(Dispatchers.Default + Job())
    private lateinit var database: SongDatabase
    private lateinit var covers: Covers
    private lateinit var library: Library
    private lateinit var pictures: ArtistPictures
    private lateinit var listener: FolderWatcher.Listener

    private val folder get() = File(temp.root, "Music/Mara Quill")

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(context, SongDatabase::class.java).build()
        covers = Covers(File(temp.root, "covers"))
        File(folder, "Night Ferry").mkdirs()
        File(folder, "Night Ferry/Cast Off.mp3").writeText("x")
        start()
        library.addRoot(File(temp.root, "Music").path)
        look()
    }

    @After
    fun tearDown() {
        scope.cancel()
        database.close()
    }

    private fun start() {
        library = Library(
            scope, database.songs(), covers, context.getSharedPreferences("test", Context.MODE_PRIVATE),
            reader = { FileTags(mapOf("ARTIST" to listOf("Mara Quill")), durationMs = 1000) },
            arrivalOf = { 1 },
            newWatcher = { heard ->
                listener = heard
                object : FolderWatcher {
                    override fun watch(folder: File) = Unit
                    override fun stop(which: (path: String) -> Boolean) = Unit
                }
            },
            hasAccess = { true },
        )
        pictures = ArtistPictures(scope, library, covers, context.getSharedPreferences("artists", Context.MODE_PRIVATE))
    }

    private fun picture(colour: Int) = ByteArrayOutputStream().also {
        Bitmap.createBitmap(300, 400, Bitmap.Config.ARGB_8888).apply { eraseColor(colour) }.compress(Bitmap.CompressFormat.JPEG, 90, it)
    }.toByteArray()

    private fun put(name: String, colour: Int, date: Long) =
        File(folder, name).apply { writeBytes(picture(colour)); setLastModified(date) }

    /** Looks through the folders, and waits until the pictures have followed. */
    private fun look() = runBlocking {
        val before = library.edits.value
        library.rescan()
        withTimeout(10_000) { pictures.followed.first { it > before } }
    }

    private val shown: Int?
        get() = pictures.keys.value["mara quill"]?.let { BitmapFactory.decodeFile(covers.small(it).path).getPixel(50, 50) }

    private fun assertShows(colour: Int) {
        val pixel = shown!!
        assertTrue(listOf<(Int) -> Int>(Color::red, Color::green, Color::blue).all { Math.abs(it(pixel) - it(colour)) < 12 })
    }

    @Test
    fun aPictureStaysWithoutItsFileAndANewFileReplacesIt() {
        assertNull(shown)
        val file = put(".artist.jpg", Color.RED, 1_000_000)
        look()
        assertShows(Color.RED)

        file.delete()
        look()
        assertShows(Color.RED)
        // Also when Crate is opened again, and covers that aren't used are cleaned up.
        scope.cancel()
        scope = CoroutineScope(Dispatchers.Default + Job())
        start()
        File(folder, "Night Ferry/Low Water.mp3").writeText("x")
        look()
        assertShows(Color.RED)

        put("artist.png", Color.BLUE, 2_000_000)
        look()
        assertShows(Color.BLUE)
        put(".artist.jpg", Color.GREEN, 3_000_000)
        look()
        assertShows(Color.GREEN)
    }

    @Test
    fun aFileDoesNotComeBackAfterItsPictureWasRemovedOrReplacedByHand() = runBlocking {
        val file = put(".artist.jpg", Color.RED, 1_000_000)
        look()
        val undo = pictures.remove("mara quill")
        look()
        assertNull(shown)
        undo()
        assertShows(Color.RED)

        assertTrue(pictures.choose("mara quill", picture(Color.BLUE)))
        File(folder, "Night Ferry/Low Water.mp3").writeText("x")
        look()
        assertShows(Color.BLUE)
        assertFalse(pictures.choose("mara quill", "no picture".toByteArray()))
        assertShows(Color.BLUE)

        // Deleted and put back by hand, it is meant to be used.
        file.delete()
        look()
        put(".artist.jpg", Color.RED, 1_000_000)
        look()
        assertShows(Color.RED)
    }

    @Test
    fun aBackupBringsThePictureBackAlsoWhenTheFileIsStillThere() = runBlocking {
        put(".artist.jpg", Color.RED, 1_000_000)
        look()
        assertTrue(pictures.choose("mara quill", picture(Color.BLUE)))
        val saved = pictures.export()

        // Crate is installed again.
        scope.cancel()
        scope = CoroutineScope(Dispatchers.Default + Job())
        context.getSharedPreferences("artists", Context.MODE_PRIVATE).edit().clear().commit()
        File(temp.root, "covers").deleteRecursively()
        start()
        assertNull(shown)
        pictures.restore(saved)
        look()
        assertShows(Color.BLUE)
    }

    @Test
    fun aNewFileIsNoticedAtOnce() = runBlocking {
        library.follow(true)
        look()
        val file = put(".artist.jpg", Color.RED, 1_000_000)
        listener.onChange(file.path, isFolder = false, gone = false)
        withTimeout(10_000) { pictures.keys.first { it.isNotEmpty() } }
        assertShows(Color.RED)
    }

    @Test
    fun aFolderBelongsToItsNameOrToMostOfItsSongs() {
        fun song(path: String, artist: String) = Song("/m/$path", 1, 1, path, artist, "Album of $artist")
        val artists = buildArtists(
            listOf(
                song("Ossia/1.mp3", "Ossia"), song("Ossia/Guests/1.mp3", "Lena Voss"), song("Ossia/Guests/2.mp3", "Lena Voss"),
                song("mq/1.mp3", "Mara Quill"), song("mq/2.mp3", "Mara Quill"), song("mq/3.mp3", "Typeface"),
                song("Mixed/1.mp3", "Duo Tone"), song("Mixed/2.mp3", "Typeface"),
            ),
        )
        fun owner(folder: String) = artistOfFolder("/m/$folder", artists)?.name
        assertEquals("Ossia", owner("Ossia"))
        assertEquals("Mara Quill", owner("mq"))
        assertNull(owner("Mixed"))
        assertNull(owner("Empty"))
    }
}
