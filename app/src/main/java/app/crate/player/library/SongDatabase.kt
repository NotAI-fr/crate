package app.crate.player.library

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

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
 * Only holds what can be read from the files again, so a changed layout may wipe it. That
 * also empties the queue and takes a long scan, so small changes are better added on.
 * Anything that can't be recreated (likes, playlists) needs a database of its own.
 */
@Database(entities = [Song::class], version = 2, exportSchema = false)
abstract class SongDatabase : RoomDatabase() {
    abstract fun songs(): SongDao

    companion object {
        fun open(context: Context): SongDatabase =
            Room.databaseBuilder(context, SongDatabase::class.java, "library.db")
                .addMigrations(knowsWhenSongsWereAdded)
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()

        private val knowsWhenSongsWereAdded = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) =
                db.execSQL("ALTER TABLE songs ADD COLUMN added INTEGER NOT NULL DEFAULT 0")
        }
    }
}
