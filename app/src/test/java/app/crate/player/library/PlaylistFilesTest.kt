package app.crate.player.library

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.crate.player.history.Ended
import app.crate.player.history.History
import app.crate.player.history.Play
import app.crate.player.history.PlayDatabase
import app.crate.player.history.Scrobble
import app.crate.player.settings.Backup
import app.crate.player.settings.Part
import app.crate.player.settings.Behaviour
import app.crate.player.settings.Mode
import app.crate.player.settings.Settings
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class PlaylistFilesTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val saved = context.getSharedPreferences("test", Context.MODE_PRIVATE)
    private var scope = CoroutineScope(Dispatchers.Main + Job())
    private lateinit var database: PlaylistDatabase
    private lateinit var playlists: Playlists
    private lateinit var files: PlaylistFiles
    private lateinit var folder: File
    private lateinit var cast: Song
    private lateinit var low: Song
    private lateinit var salt: Song
    private val library = MutableStateFlow<Map<String, Song>?>(null)
    private val complete = MutableStateFlow(true)
    private val ignored = MutableStateFlow(emptyList<String>())
    private val notices = mutableListOf<String>()

    private fun song(title: String) =
        Song("${temp.root}/Music/Night Ferry/$title.flac", 1, 1, title, "Mara Quill", "Night Ferry", durationMs = 200_000)

    @Before
    fun setUp() {
        folder = temp.newFolder("Playlists")
        cast = song("Cast Off")
        low = song("Low Water")
        salt = song("Salt")
        library.value = listOf(cast, low, salt).associateBy { it.path }
        database = Room.inMemoryDatabaseBuilder(context, PlaylistDatabase::class.java).allowMainThreadQueries().build()
        open()
    }

    private fun open() {
        scope.cancel()
        scope = CoroutineScope(Dispatchers.Main + Job())
        playlists = Playlists(scope, database.playlists(), library, complete, ignored)
        files = PlaylistFiles(
            scope, playlists, database.playlists(), library, complete, MutableStateFlow(listOf("${temp.root}/Music")), ignored, saved,
        ) { true }
        scope.launch { files.notices.collect { notices += it } }
        settle()
    }

    @After
    fun tearDown() {
        scope.cancel()
        database.close()
    }

    /** Until nothing has happened for a while. */
    private fun settle() {
        var quiet = 0
        val end = System.currentTimeMillis() + 10_000
        while (quiet < 15) {
            shadowOf(android.os.Looper.getMainLooper()).idle()
            quiet = if (files.busy.value || playlists.all.value == null) 0 else quiet + 1
            check(System.currentTimeMillis() < end) { "Never quiet" }
            Thread.sleep(4)
        }
    }

    private fun look() {
        files.refresh()
        settle()
    }

    private fun use() {
        files.choose(folder.path)
        settle()
    }

    private fun file(name: String, text: String) = File(folder, name).apply { writeText(text) }

    private fun shown() = playlists.all.value!!.own.associate { it.name to it.songs.map(Song::title) }

    private fun idOf(name: String) = playlists.all.value!!.own.single { it.name == name }.id

    private fun names() = folder.list()!!.sorted()

    private fun line(song: Song) = "../Music/Night Ferry/${song.fileName}"

    private fun full(song: Song) = "#EXTINF:200,Mara Quill - ${song.title}\n${line(song)}\n"

    @Test
    fun playlistsAndFilesComeTogether() {
        playlists.create("Mine", listOf(cast, low))
        val theirs = file("Gym.m3u", "${line(salt)}\n${line(cast)}\n")
        val notes = file("notes.txt", "a.mp3")
        settle()
        assertEquals(listOf("Gym.m3u", "notes.txt"), names())
        use()
        assertEquals(mapOf("Gym" to listOf("Salt", "Cast Off"), "Mine" to listOf("Cast Off", "Low Water")), shown())
        assertEquals("#EXTM3U\n${full(cast)}${full(low)}", File(folder, "Mine.m3u8").readText())
        // Only reading them changes nothing.
        assertEquals("${line(salt)}\n${line(cast)}\n", theirs.readText())
        assertEquals("a.mp3", notes.readText())

        // Nor does doing all of it again.
        val times = folder.listFiles()!!.associate { it.setLastModified(1000); it.name to it.lastModified() }
        open()
        look()
        assertEquals(2, shown().size)
        assertEquals(times, folder.listFiles()!!.associate { it.name to it.lastModified() })
    }

    @Test
    fun aChangeInCrateKeepsEverythingElseInTheFile() {
        val gym = file("Gym.m3u", "#EXTM3U\r\n#EXTENC:x\r\n#EXTINF:9,Radio\r\nhttp://radio.example/\r\n${line(cast)}\r\nGone/Away.mp3\r\n${line(low)}\r\n${line(cast)}\r\n")
        val before = gym.readText()
        use()
        assertEquals(listOf("Cast Off", "Low Water"), shown()["Gym"])
        val undo = playlists.add(idOf("Gym"), listOf(salt))
        settle()
        assertEquals(before + full(salt).replace("\n", "\r\n"), gym.readText())
        undo()
        settle()
        assertEquals(before, gym.readText())
        playlists.remove(idOf("Gym"), low)
        settle()
        assertEquals(before.replace("${line(low)}\r\n", ""), gym.readText())
        assertEquals(listOf("Gym.m3u"), names())
    }

    @Test
    fun changesFromElsewhereShowUp() {
        val gym = file("Gym.m3u8", "${line(cast)}\n")
        use()
        val id = idOf("Gym")
        gym.writeText("${line(low)}\n${line(salt)}\n")
        look()
        assertEquals(mapOf("Gym" to listOf("Low Water", "Salt")), shown())
        gym.renameTo(File(folder, "Bus.m3u8"))
        look()
        assertEquals(mapOf("Bus" to listOf("Low Water", "Salt")), shown())
        assertEquals(id, idOf("Bus"))
        file("Other.m3u", "${line(cast)}\n")
        look()
        File(folder, "Bus.m3u8").delete()
        look()
        assertEquals(setOf("Other"), shown().keys)
        assertEquals(listOf("Other.m3u"), names())
    }

    @Test
    fun whenBothChangedBothAreKept() {
        val gym = file("Gym.m3u8", "${line(cast)}\n")
        use()
        gym.writeText("${line(low)}\n")
        playlists.add(idOf("Gym"), listOf(salt))
        settle()
        assertEquals(mapOf("Gym" to listOf("Low Water"), "Gym (Crate)" to listOf("Cast Off", "Salt")), shown())
        assertEquals("${line(low)}\n", gym.readText())
        assertEquals(listOf("Gym (Crate).m3u8", "Gym.m3u8"), names())
        assertEquals(1, notices.size)
    }

    @Test
    fun aFolderThatIsGoneOrEmptiedTakesNothingAway() {
        file("Gym.m3u8", "${line(cast)}\n")
        file("Bus.m3u8", "${line(low)}\n")
        use()
        val away = File(temp.root, "away")
        folder.renameTo(away)
        look()
        assertEquals(2, shown().size)
        folder.mkdir()
        look()
        assertEquals(2, shown().size)
        folder.delete()
        away.renameTo(folder)
        look()
        assertEquals(listOf("Bus.m3u8", "Gym.m3u8"), names())
        assertEquals(2, shown().size)
    }

    @Test
    fun deletingAndRenamingIncludeTheFile() {
        val text = "#mine\n${line(cast)}\n#end\n"
        file("Gym.m3u", text)
        use()
        val undo = playlists.delete(idOf("Gym"))
        settle()
        assertEquals(emptyList<String>(), names())
        undo()
        settle()
        assertEquals(text, File(folder, "Gym.m3u").readText())
        playlists.rename(idOf("Gym"), "AC/DC")
        settle()
        assertEquals(listOf("AC_DC.m3u"), names())
        open()
        look()
        assertEquals(setOf("AC/DC"), shown().keys)
        playlists.create("ac_dc", listOf(low))
        settle()
        assertEquals(listOf("AC_DC.m3u", "ac_dc 2.m3u8"), names())
        assertEquals(setOf("AC/DC", "ac_dc 2"), shown().keys)

        files.choose(null)
        settle()
        playlists.delete(idOf("AC/DC"))
        settle()
        assertEquals(listOf("AC_DC.m3u", "ac_dc 2.m3u8"), names())
    }

    @Test
    fun nothingIsLookedUpDuringAScan() {
        complete.value = false
        library.value = emptyMap()
        val gym = file("Gym.m3u", "${line(cast)}\n")
        use()
        assertEquals(emptyMap<String, Any>(), shown())
        library.value = listOf(low).associateBy { it.path }
        complete.value = true
        settle()
        assertEquals(mapOf("Gym" to emptyList<String>()), shown())
        // Arrives later, in another folder.
        val moved = cast.copy(path = cast.path.replace("Night Ferry", "New"))
        gym.writeText("#EXTM3U\n${full(cast)}")
        look()
        library.value = listOf(low, moved).associateBy { it.path }
        settle()
        assertEquals(mapOf("Gym" to listOf("Cast Off")), shown())
        assertEquals("#EXTM3U\n${full(cast)}", gym.readText())
    }

    @Test
    fun aFileThatCannotBeWrittenIsTriedAgain() {
        use()
        folder.delete()
        folder.writeText("not a folder")
        playlists.create("Gym", listOf(cast))
        settle()
        assertEquals(setOf("Gym"), shown().keys)
        folder.delete()
        folder.mkdir()
        open()
        assertEquals(listOf("Gym.m3u8"), names())
    }

    private fun <T : Any> run(action: suspend () -> T): T {
        val result = scope.async { action() }
        while (!result.isCompleted) {
            shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(2)
        }
        settle()
        @Suppress("OPT_IN_USAGE")
        return result.getCompleted()
    }

    @Test
    fun aSingleFileCanBeImported() {
        val text = "#EXTM3U\n/home/me/Music/Night Ferry/Cast Off.flac\n/home/me/Music/No/Such/Song.flac\n"
        val done = run { files.import("Gym.m3u", text.toByteArray(), null) } as Import.Done
        assertEquals(2, done.total)
        assertEquals(listOf("Song"), done.missing)
        assertEquals(mapOf("Gym" to listOf("Cast Off")), shown())
        assertTrue(run { files.import("a.m3u", "x/y.mp3".toByteArray(), null) } is Import.NothingFound)
        assertTrue(run { files.import("a.txt", "x/y.mp3".toByteArray(), null) } is Import.NotAPlaylist)
        use()
        assertEquals("#EXTM3U\n${full(cast)}#EXTINF:-1,Song\n/home/me/Music/No/Such/Song.flac\n", File(folder, "Gym.m3u8").readText())
        assertTrue(run { files.import("Gym.m3u8", text.toByteArray(), folder.path) } is Import.AlreadyThere)
    }

    @Test
    fun aBackupBringsEverythingBackAndRemovesNothing() {
        val settings = Settings(saved)
        val covers = Covers(temp.newFolder("covers"))
        val music = Library(scope, noSongs, covers, saved, hasAccess = { false })
        val pictures = ArtistPictures(scope, music, covers, context.getSharedPreferences("artists", Context.MODE_PRIVATE))
        music.addRoot(temp.newFolder("Music").path)
        fun openHistory() = Room.inMemoryDatabaseBuilder(context, PlayDatabase::class.java).build().let { it to History(scope, it.plays()) }
        val (firstPlays, firstHistory) = openHistory()
        val (otherPlays, otherHistory) = openHistory()
        var history = firstHistory
        fun backup() = Backup(music, playlists, files, settings, history, pictures)
        val everything = Part.entries.toSet()
        val noted = Play(0, 1_766_572_523_000, cast.title, cast.artist, cast.album, cast.path, 200_000, 9_000, Ended.Skipped)
        val replayed = noted.copy(startedAt = noted.startedAt + 10_000, heardMs = 200_000, ended = Ended.Finished)
        val imported = Play(startedAt = 1_766_000_000_000, title = "Undertow", artist = "Ossia", album = null)
        run { history.add(listOf(noted, replayed, imported)) }
        playlists.toggleLiked(cast)
        playlists.create("Gym", listOf(cast, low))
        playlists.create("Bus", listOf(low))
        settings.change { copy(mode = Mode.Dark) }
        settings.changeBehaviour { copy(messages = false) }
        use()
        val file = run { ByteArrayOutputStream().also { backup().write(it, everything) } }.toByteArray()
        // Backups used to be only this text.
        val text = ZipInputStream(file.inputStream()).apply { nextEntry }.readBytes().decodeToString()

        playlists.toggleLiked(cast)
        playlists.toggleLiked(salt)
        playlists.remove(idOf("Gym"), low)
        playlists.delete(idOf("Bus"))
        settings.change { copy(mode = Mode.Light, pureBlack = true) }
        settings.changeBehaviour { Behaviour() }
        settle()
        // On another phone, where Last.fm had already told about one of the plays.
        history = otherHistory
        run { history.import(listOf(Scrobble(noted.startedAt - 23_000, "Cast Off", "Mara Quill", null))) }
        val content = backup().read(file)!!
        repeat(2) { assertTrue(run { backup().restore(content, everything) }) }
        assertEquals(
            mapOf("Bus" to listOf("Low Water"), "Gym" to listOf("Cast Off"), "Gym (backup)" to listOf("Cast Off", "Low Water")), shown(),
        )
        assertEquals(listOf("Salt", "Cast Off"), playlists.all.value!!.liked.songs.map { it.title })
        assertEquals(Mode.Dark, settings.appearance.value.mode)
        assertFalse(settings.appearance.value.pureBlack)
        assertFalse(settings.behaviour.value.messages)
        assertEquals(folder.path, files.folder.value)
        assertEquals(1, music.roots.value.size)
        assertEquals(listOf(imported, noted, replayed), run { history.all() }.map { it.copy(id = 0) })

        // Only what was chosen, on either side.
        playlists.toggleLiked(cast)
        playlists.delete(idOf("Bus"))
        settings.change { copy(mode = Mode.Light) }
        settle()
        assertTrue(run { backup().restore(content, setOf(Part.Likes)) })
        assertEquals(2, playlists.all.value!!.liked.songs.size)
        assertFalse("Bus" in shown())
        assertEquals(Mode.Light, settings.appearance.value.mode)
        val few = run { ByteArrayOutputStream().also { backup().write(it, setOf(Part.Playlists, Part.History)) } }.toByteArray()
        assertEquals(mapOf(Part.Playlists to 2, Part.History to 3), backup().read(few)!!.sizes)

        // Backups from before 0.15 have no history, and leave this one alone.
        val old = backup().read(JSONObject(text).apply { remove("history") }.toString().toByteArray())!!
        assertTrue(run { backup().restore(old, everything) })
        assertEquals(3, run { history.all() }.size)

        assertNull(backup().read("{}".toByteArray()))
        assertNull(backup().read("hello".toByteArray()))
        // A damaged one must not leave settings that can't be read.
        val damaged = backup().read(text.replace("\"mode\": \"Dark\"", "\"mode\": true").toByteArray())!!
        assertFalse(run { backup().restore(damaged, everything) })
        assertEquals(Mode.Dark, Settings(saved).appearance.value.mode)
        firstPlays.close()
        otherPlays.close()
    }

    @Test
    fun playlistsFromBeforeFilesSurviveTheUpdate() {
        val path = temp.root.path + "/old.db"
        android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(path, null).use {
            it.execSQL("CREATE TABLE playlists (id INTEGER NOT NULL, name TEXT NOT NULL, PRIMARY KEY(id))")
            it.execSQL(
                "CREATE TABLE entries (playlist INTEGER NOT NULL, place INTEGER NOT NULL, path TEXT NOT NULL, title TEXT NOT NULL, " +
                    "artist TEXT, album TEXT, durationMs INTEGER NOT NULL, PRIMARY KEY(playlist, path))",
            )
            it.execSQL("INSERT INTO playlists VALUES (7, 'Gym')")
            it.execSQL("INSERT INTO entries VALUES (7, 0, ?, 'Cast Off', 'Mara Quill', 'Night Ferry', 200000)", arrayOf(cast.path))
            it.version = 1
        }
        database.close()
        database = PlaylistDatabase.open(context, path)
        open()
        assertEquals(mapOf("Gym" to listOf("Cast Off")), shown())
        use()
        assertEquals(listOf("Gym.m3u8"), names())
    }

    private val noSongs = object : SongDao {
        override suspend fun all() = emptyList<Song>()
        override suspend fun save(songs: List<Song>) = Unit
        override suspend fun delete(paths: List<String>) = Unit
    }
}
