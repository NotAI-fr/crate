package app.crate.player.library

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Entity(tableName = "playlists")
data class SavedPlaylist(
    @PrimaryKey val id: Long,
    val name: String,
    /** Changed in Crate since it was last the same as its file. */
    @ColumnInfo(defaultValue = "0") val edited: Boolean = false,
)

/** The file that a playlist is kept in, and the [text] it had when the two were last the same. */
@Entity(tableName = "files")
data class SavedFile(@PrimaryKey val playlist: Long, val path: String, val text: String)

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

    @Query("SELECT * FROM files")
    abstract suspend fun files(): List<SavedFile>

    @Upsert
    abstract suspend fun save(file: SavedFile)

    @Query("DELETE FROM files WHERE playlist = :playlist")
    abstract suspend fun forgetFile(playlist: Long)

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
@Database(entities = [SavedPlaylist::class, SavedEntry::class, SavedFile::class], version = 2, exportSchema = false)
abstract class PlaylistDatabase : RoomDatabase() {
    abstract fun playlists(): PlaylistDao

    companion object {
        fun open(context: Context, name: String = "playlists.db"): PlaylistDatabase =
            Room.databaseBuilder(context, PlaylistDatabase::class.java, name).addMigrations(addFiles).build()

        private val addFiles = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE playlists ADD COLUMN edited INTEGER NOT NULL DEFAULT 0")
                db.execSQL("CREATE TABLE files (playlist INTEGER NOT NULL, path TEXT NOT NULL, text TEXT NOT NULL, PRIMARY KEY(playlist))")
            }
        }
    }
}
