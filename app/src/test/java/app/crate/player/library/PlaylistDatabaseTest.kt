package app.crate.player.library

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PlaylistDatabaseTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    /** The first layout, as Crate 0.7 to 0.11 made it. */
    @Test
    fun playlistsAndLikesSurviveTheUpdateFromTheFirstLayout() = runBlocking {
        context.openOrCreateDatabase("old.db", Context.MODE_PRIVATE, null).use { db ->
            db.execSQL("CREATE TABLE `playlists` (`id` INTEGER NOT NULL, `name` TEXT NOT NULL, PRIMARY KEY(`id`))")
            db.execSQL(
                "CREATE TABLE `entries` (`playlist` INTEGER NOT NULL, `place` INTEGER NOT NULL, `path` TEXT NOT NULL, " +
                    "`title` TEXT NOT NULL, `artist` TEXT, `album` TEXT, `durationMs` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`playlist`, `path`))",
            )
            db.execSQL("INSERT INTO playlists VALUES (0, 'Liked songs'), (7, 'Night bus')")
            db.execSQL(
                "INSERT INTO entries VALUES (0, 0, '/Music/a.flac', 'A', 'Someone', 'First', 1000), " +
                    "(7, 0, '/Music/b.mp3', 'B', NULL, NULL, 2000), (7, 1, '/Music/a.flac', 'A', 'Someone', 'First', 1000)",
            )
            db.version = 1
        }

        val database = PlaylistDatabase.open(context, "old.db")
        val dao = database.playlists()
        assertEquals(listOf(SavedPlaylist(0, "Liked songs"), SavedPlaylist(7, "Night bus")), dao.playlists())
        assertEquals(
            listOf(
                SavedEntry(0, 0, "/Music/a.flac", "A", "Someone", "First", 1000),
                SavedEntry(7, 0, "/Music/b.mp3", "B", null, null, 2000),
                SavedEntry(7, 1, "/Music/a.flac", "A", "Someone", "First", 1000),
            ),
            dao.entries(),
        )
        assertEquals(emptyList<SavedFile>(), dao.files())
        database.close()
    }
}
