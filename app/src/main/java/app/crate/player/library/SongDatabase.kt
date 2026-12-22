package app.crate.player.library

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert

@Dao
interface SongDao {
    @Query("SELECT * FROM songs")
    suspend fun all(): List<Song>

    @Upsert
    suspend fun save(songs: List<Song>)

    @Query("DELETE FROM songs WHERE path IN (:paths)")
    suspend fun delete(paths: List<String>)
}

/**
 * Only holds what can be read from the files again, so a changed layout may simply wipe it.
 * Anything that can't be recreated (likes, playlists) needs a database of its own.
 */
@Database(entities = [Song::class], version = 1, exportSchema = false)
abstract class SongDatabase : RoomDatabase() {
    abstract fun songs(): SongDao

    companion object {
        fun open(context: Context): SongDatabase =
            Room.databaseBuilder(context, SongDatabase::class.java, "library.db")
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
    }
}
