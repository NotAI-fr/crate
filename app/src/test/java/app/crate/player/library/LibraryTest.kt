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

    private fun newLibrary() = Library(
        scope,
        database.songs(),
        covers,
        context.getSharedPreferences("test", Context.MODE_PRIVATE),
        reader = { file ->
            opened += file.name
            FileTags(mapOf("TITLE" to listOf("Title of ${file.nameWithoutExtension}")), durationMs = 1000)
        },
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
}
