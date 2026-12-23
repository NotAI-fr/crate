package app.crate.player.library

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class PlaylistsTest {
    private val scope = CoroutineScope(Dispatchers.Main + Job())
    private lateinit var database: PlaylistDatabase
    private lateinit var playlists: Playlists

    private val cast = song("/m/a/Cast Off.flac", "Cast Off")
    private val low = song("/m/a/Low Water.flac", "Low Water")
    private val salt = song("/m/a/Salt.flac", "Salt")
    private val library = MutableStateFlow<Map<String, Song>?>(null)
    private val complete = MutableStateFlow(true)
    private val ignored = MutableStateFlow(emptyList<String>())

    private fun song(path: String, title: String, length: Long = 200_000) =
        Song(path, 1, 1, title, "Mara Quill", "Night Ferry", durationMs = length)

    private fun has(vararg songs: Song) {
        library.value = songs.associateBy { it.path }
    }

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), PlaylistDatabase::class.java)
            .allowMainThreadQueries().build()
        has(cast, low, salt)
        open()
    }

    private fun open() {
        playlists = Playlists(scope, database.playlists(), library, complete, ignored)
        waitUntil { playlists.all.value != null }
    }

    @After
    fun tearDown() {
        scope.cancel()
        database.close()
    }

    private fun waitUntil(condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 5000
        while (true) {
            shadowOf(android.os.Looper.getMainLooper()).idle()
            if (condition()) return
            check(System.currentTimeMillis() < end) { "Waited too long: ${titles()}" }
            Thread.sleep(5)
        }
    }

    private fun titles() = playlists.all.value?.let { all -> (listOf(all.liked) + all.own).associate { it.name to it.songs.map(Song::title) } }

    private fun shows(name: String, vararg titles: String) = waitUntil { titles()?.get(name) == titles.toList() }

    /** Even with the same song elsewhere, which would take the place of one that is gone. */
    @Test
    fun songsInAnIgnoredFolderKeepTheirPlaces() {
        playlists.toggleLiked(cast)
        playlists.create("Rain", listOf(cast, low, salt))
        shows("Liked songs", "Cast Off")
        shows("Rain", "Cast Off", "Low Water", "Salt")
        // Saving happens in the background.
        waitUntil { savedPaths().size == 4 }
        val saved = savedPaths()

        ignored.value = listOf("/m/a")
        has(song("/m/b/Cast Off.flac", "Cast Off"))
        shows("Liked songs")
        shows("Rain")
        assertEquals(saved, savedPaths())

        ignored.value = emptyList()
        has(song("/m/b/Cast Off.flac", "Cast Off"), cast, low, salt)
        shows("Liked songs", "Cast Off")
        shows("Rain", "Cast Off", "Low Water", "Salt")
        assertEquals(cast.path, playlists.all.value!!.liked.songs.single().path)
    }

    private fun savedPaths() = runBlocking { database.playlists().entries().map { it.path } }

    @Test
    fun likesAreLatestFirstAndSurviveARestart() {
        playlists.toggleLiked(cast)
        playlists.toggleLiked(low)
        playlists.toggleLiked(salt)
        playlists.toggleLiked(low)
        shows("Liked songs", "Salt", "Cast Off")
        waitUntil { savedPaths() == listOf(salt.path, cast.path) }

        open()
        shows("Liked songs", "Salt", "Cast Off")
    }

    @Test
    fun playlistsCanBeMadeChangedAndDeletedWithAWayBack() {
        val id = playlists.create("Gym", listOf(cast, low, cast))
        shows("Gym", "Cast Off", "Low Water")
        assertEquals(1, playlists.countNew(id, listOf(low, salt)))
        val undoAdd = playlists.add(id, listOf(low, salt))
        shows("Gym", "Cast Off", "Low Water", "Salt")
        undoAdd()
        shows("Gym", "Cast Off", "Low Water")

        playlists.add(id, listOf(salt))
        playlists.moveAfter(id, salt, null)
        shows("Gym", "Salt", "Cast Off", "Low Water")
        playlists.moveAfter(id, salt, cast)
        shows("Gym", "Cast Off", "Salt", "Low Water")
        playlists.remove(id, cast)
        playlists.rename(id, "Bus")
        shows("Bus", "Salt", "Low Water")

        val undoDelete = playlists.delete(id)
        val other = playlists.create("Rainy")
        assert(other != id)
        waitUntil { titles()?.keys == setOf("Liked songs", "Rainy") }
        undoDelete()
        shows("Bus", "Salt", "Low Water")
        waitUntil { savedPaths() == listOf(salt.path, low.path) }
        open()
        shows("Bus", "Salt", "Low Water")
    }

    @Test
    fun aSongThatIsGoneComesBackInItsPlace() {
        val id = playlists.create("Gym", listOf(cast, low, salt))
        shows("Gym", "Cast Off", "Low Water", "Salt")
        has(cast, salt)
        shows("Gym", "Cast Off", "Salt")
        playlists.moveAfter(id, salt, null)
        shows("Gym", "Salt", "Cast Off")
        has(cast, low, salt)
        shows("Gym", "Salt", "Cast Off", "Low Water")
    }

    @Test
    fun aSongThatMovedKeepsItsLike() {
        playlists.toggleLiked(cast)
        shows("Liked songs", "Cast Off")

        // Halfway through a scan the old file is gone and a different version was found first.
        complete.value = false
        val live = song("/m/live/Cast Off.flac", "Cast Off", length = 300_000)
        has(low, live)
        shows("Liked songs")
        val moved = cast.copy(path = "/m/Released/Cast Off.flac")
        has(low, live, moved)
        complete.value = true

        shows("Liked songs", "Cast Off")
        assertEquals(moved.path, playlists.all.value!!.liked.songs.single().path)
        waitUntil { savedPaths() == listOf(moved.path) }
    }

    @Test
    fun correctedTagsAreRememberedForALaterMove() {
        playlists.toggleLiked(cast)
        shows("Liked songs", "Cast Off")
        val corrected = cast.copy(title = "Cast-Off", modified = 2)
        has(corrected)
        shows("Liked songs", "Cast-Off")
        has(corrected.copy(path = "/m/b/Cast Off.flac"))
        shows("Liked songs", "Cast-Off")
    }
}
