package app.crate.player.library

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert

@Entity(tableName = "playlists")
data class SavedPlaylist(@PrimaryKey val id: Long, val name: String)

/** One song in a playlist, with enough of its tags to find it again when the file has moved. */
@Entity(tableName = "entries", primaryKeys = ["playlist", "path"])
data class SavedEntry(
    val playlist: Long,
    val place: Int,
    val path: String,
    val title: String,
    val artist: String?,
    val album: String?,
    val durationMs: Long,
)

@Dao
abstract class PlaylistDao {
    @Query("SELECT * FROM playlists ORDER BY id")
    abstract suspend fun playlists(): List<SavedPlaylist>

    @Query("SELECT * FROM entries ORDER BY playlist, place")
    abstract suspend fun entries(): List<SavedEntry>

    @Upsert
    protected abstract suspend fun save(playlist: SavedPlaylist)

    @Upsert
    protected abstract suspend fun save(entries: List<SavedEntry>)

    @Query("DELETE FROM playlists WHERE id = :id")
    protected abstract suspend fun forget(id: Long)

    @Query("DELETE FROM entries WHERE playlist = :id")
    protected abstract suspend fun empty(id: Long)

    @Transaction
    open suspend fun replace(playlist: SavedPlaylist, entries: List<SavedEntry>) {
        save(playlist)
        empty(playlist.id)
        save(entries)
    }

    @Transaction
    open suspend fun delete(id: Long) {
        empty(id)
        forget(id)
    }
}

/** What only the user could make again, so a new layout must always come with a migration. */
@Database(entities = [SavedPlaylist::class, SavedEntry::class], version = 1, exportSchema = false)
abstract class PlaylistDatabase : RoomDatabase() {
    abstract fun playlists(): PlaylistDao

    companion object {
        fun open(context: Context): PlaylistDatabase =
            Room.databaseBuilder(context, PlaylistDatabase::class.java, "playlists.db").build()
    }
}
