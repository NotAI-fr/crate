package app.crate.player.library

import android.content.Context
import android.graphics.Bitmap
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Collections
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class LibraryTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(Dispatchers.Default + Job())
    private val opened: MutableList<String> = Collections.synchronizedList(mutableListOf())
    private var access = true
    private lateinit var database: SongDatabase
    private lateinit var covers: Covers
    private lateinit var library: Library

    private val music get() = File(temp.root, "Music")

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(context, SongDatabase::class.java).build()
        covers = Covers(File(temp.root, "covers"))
        library = newLibrary()
    }

    @After
    fun tearDown() {
        scope.cancel()
        database.close()
    }

    private var today = 5000L

    private fun newLibrary() = Library(
        scope,
        database.songs(),
        covers,
        context.getSharedPreferences("test", Context.MODE_PRIVATE),
        reader = { file ->
            opened += file.name
            FileTags(mapOf("TITLE" to listOf("Title of ${file.nameWithoutExtension}")), durationMs = 1000)
        },
        arrivalOf = { today },
        hasAccess = { access },
    )

    private fun file(path: String, text: String = "x") = File(temp.root, path).apply {
        parentFile!!.mkdirs()
        writeText(text)
    }

    private fun waitForNames(vararg names: String) = runBlocking {
        withTimeout(10_000) {
            library.songs.first { songs -> songs?.values?.map { it.fileName }?.toSet() == names.toSet() }
            library.scan.first { it == ScanState.Idle }
        }
    }

    @Test
    fun onlyLooksInsideTheChosenFolder() {
        file("Music/A/one.mp3")
        file("Music/two.FLAC")
        file("Music/cover.jpg")
        file("Music/.stversions/old.mp3")
        file("Music/.syncthing.new.mp3")
        file("Ringtones/ring.mp3")

        library.addRoot(music.path)

        waitForNames("one.mp3", "two.FLAC")
    }

    @Test
    fun onlyOpensFilesThatAreNewOrChangedAndForgetsDeletedOnes() {
        file("Music/one.mp3")
        val two = file("Music/two.mp3")
        val three = file("Music/three.mp3")
        library.addRoot(music.path)
        waitForNames("one.mp3", "two.mp3", "three.mp3")

        opened.clear()
        two.writeText("longer now")
        three.delete()
        file("Music/four.mp3")
        library.rescan()

        waitForNames("one.mp3", "two.mp3", "four.mp3")
        assertEquals(setOf("two.mp3", "four.mp3"), opened.toSet())
    }

    @Test
    fun remembersFoldersAndSongsAfterARestart() {
        file("Music/one.mp3")
        library.addRoot(music.path)
        waitForNames("one.mp3")
        opened.clear()

        library = newLibrary()

        assertEquals(listOf(music.path), library.roots.value)
        waitForNames("one.mp3")
        assertTrue(opened.isEmpty())
    }

    @Test
    fun losingAccessOrTheSdCardDoesNotForgetTheSongs() {
        file("Music/one.mp3")
        library.addRoot(music.path)
        waitForNames("one.mp3")

        access = false
        library.rescan()
        waitForNames("one.mp3")

        access = true
        music.renameTo(File(temp.root, "elsewhere"))
        library.rescan()
        waitForNames("one.mp3")
    }

    @Test
    fun removingAMusicFolderRemovesItsSongs() {
        file("Music/one.mp3")
        file("More/two.mp3")
        library.addRoot(music.path)
        library.addRoot(File(temp.root, "More").path)
        waitForNames("one.mp3", "two.mp3")

        library.removeRoot(music.path)

        waitForNames("two.mp3")
    }

    @Test
    fun ignoredFoldersAreSkippedAndComeBackWithoutReadingThemAgain() {
        file("Music/A/one.mp3")
        val two = file("Music/Old/B/two.mp3")
        file("Music/Older/three.mp3")
        library.addRoot(music.path)
        waitForNames("one.mp3", "two.mp3", "three.mp3")
        val old = File(music, "Old").path

        library.ignore(old)
        waitForNames("one.mp3", "three.mp3")
        assertTrue("A queue can still have it", two.path in library.known.value!!)

        opened.clear()
        file("Music/Old/B/four.mp3")
        library = newLibrary()
        assertEquals(listOf(old), library.ignored.value)
        library.rescan()
        waitForNames("one.mp3", "three.mp3")
        assertTrue(opened.isEmpty())

        library.stopIgnoring(old)
        waitForNames("one.mp3", "two.mp3", "three.mp3", "four.mp3")
        assertEquals(listOf("four.mp3"), opened)
    }

    @Test
    fun choosingAnIgnoredFolderAsAMusicFolderUsesItAgain() {
        file("Music/one.mp3")
        file("Music/Old/two.mp3")
        val old = File(music, "Old").path
        library.addRoot(music.path)
        library.ignore(old)
        waitForNames("one.mp3")

        library.addRoot(old)

        waitForNames("one.mp3", "two.mp3")
        assertEquals(listOf(music.path), library.roots.value)
        assertTrue(library.ignored.value.isEmpty())
    }

    @Test
    fun ignoringAFolderCoversTheIgnoredOnesInside() {
        library.ignore("/m/A/B")
        library.ignore("/m/A")
        library.ignore("/m/A/C")
        assertEquals(listOf("/m/A"), library.ignored.value)
    }

    @Test
    fun readsTagsAndLeavesOutWhatIsMissing() {
        fun read(tags: Map<String, List<String>>) =
            readSong(File("/m/File name.mp3"), 1, 1, { FileTags(tags) }) { _, _ -> null }

        val full = read(
            mapOf(
                "TITLE" to listOf("Salt"),
                "ARTIST" to listOf("Mara Quill", "Ossia"),
                "TRACKNUMBER" to listOf("03/12"),
                "DISCNUMBER" to listOf("1/2"),
                "DATE" to listOf("2024-05-01"),
            ),
        )
        assertEquals("Salt", full.title)
        assertEquals("Mara Quill, Ossia", full.artist)
        assertEquals(listOf(3, 12, 1, 2024), listOf(full.track, full.trackTotal, full.disc, full.year))

        val bare = read(mapOf("ARTIST" to listOf(" ")))
        assertEquals("File name", bare.title)
        assertNull(bare.artist)
        assertNull(bare.album)

        val broken = readSong(File("/m/Broken.mp3"), 1, 1, { error("bad file") }) { _, _ -> null }
        assertEquals("Broken", broken.title)
    }

    @Test
    fun savesACoverOnceAndFallsBackToThePictureInTheFolder() {
        val picture = ByteArrayOutputStream().also {
            Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)
        }.toByteArray()
        val song = file("Music/A/one.mp3")

        assertNull(covers.save(song, null))
        val embedded = covers.save(song, picture)
        assertNotNull(embedded)
        File(song.parentFile, "Cover.png").writeBytes(picture)
        assertEquals(embedded, covers.save(song, null))
        assertTrue(covers.small(embedded!!).exists() && covers.large(embedded).exists())

        covers.deleteExcept(emptySet())
        assertTrue(!covers.small(embedded).exists())
    }

    @Test
    fun remembersWhenSongsWereAddedAlsoAfterTheyChange() {
        val one = file("Music/one.mp3")
        library.addRoot(music.path)
        waitForNames("one.mp3")

        today = 9000
        one.writeText("new tags")
        file("Music/two.mp3")
        library.rescan()

        waitForNames("one.mp3", "two.mp3")
        assertEquals(mapOf("one.mp3" to 5000L, "two.mp3" to 9000L), library.songs.value!!.values.associate { it.fileName to it.added })
    }

    /** The queue is lost when the songs are, so an update of Crate must keep them. */
    @Test
    fun anUpdateKeepsTheSongsAndFindsOutWhenTheyWereAdded() {
        val one = file("Music/one.mp3")
        val old = context.openOrCreateDatabase("library.db", Context.MODE_PRIVATE, null)
        old.execSQL(
            "CREATE TABLE songs (path TEXT NOT NULL, size INTEGER NOT NULL, modified INTEGER NOT NULL, title TEXT NOT NULL, " +
                "artist TEXT, album TEXT, albumArtist TEXT, disc INTEGER, track INTEGER, trackTotal INTEGER, year INTEGER, " +
                "durationMs INTEGER NOT NULL, bitrate INTEGER, sampleRate INTEGER, cover TEXT, PRIMARY KEY(path))",
        )
        old.execSQL(
            "INSERT INTO songs (path, size, modified, title, durationMs) VALUES (?, ?, ?, 'Kept', 1)",
            arrayOf<Any>(one.path, one.length(), one.lastModified()),
        )
        old.version = 1
        old.close()

        // Closing it while it is still being read would end everything else as well.
        runBlocking { library.songs.first { it != null } }
        database.close()
        database = SongDatabase.open(context)
        library = newLibrary()
        library.addRoot(music.path)

        runBlocking { withTimeout(10_000) { library.songs.first { it?.values?.singleOrNull()?.added == 5000L } } }
        assertEquals("Kept", library.songs.value!!.values.single().title)
        assertTrue(opened.isEmpty())
    }
}
