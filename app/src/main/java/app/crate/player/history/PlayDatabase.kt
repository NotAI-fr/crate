package app.crate.player.history

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** How a play came to its end. These names are in the database. */
enum class Ended {
    /** It got to the end of the song, or so close that nothing was missed. */
    Finished,

    /** The user went on to a later song in the queue. */
    Skipped,

    /** Anything that says little about the song, such as choosing other music or closing Crate. */
    Other,

    /** From elsewhere, where nobody noted it. */
    Unknown,
}

/** One time that a song was played. Keeps enough of its tags to find it again when the file has moved. */
@Entity(tableName = "plays", indices = [Index("startedAt")])
data class Play(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val startedAt: Long,
    val title: String,
    val artist: String?,
    val album: String?,
    /** Null when it was played elsewhere. Which song it is then follows from the names, see [SongFinder]. */
    val path: String? = null,
    /** 0 when not known. */
    val durationMs: Long = 0,
    /** For how long it was heard, which can be more than the song lasts. Null when not known. */
    val heardMs: Long? = null,
    val ended: Ended = Ended.Unknown,
)

@Dao
interface PlayDao {
    @Query("SELECT * FROM plays ORDER BY startedAt, id")
    suspend fun all(): List<Play>

    /** All of them again after each change. */
    @Query("SELECT * FROM plays ORDER BY startedAt, id")
    fun follow(): Flow<List<Play>>

    @Query("SELECT * FROM plays WHERE startedAt BETWEEN :from AND :to")
    suspend fun between(from: Long, to: Long): List<Play>

    @Query("SELECT COUNT(*) FROM plays")
    fun count(): Flow<Int>

    /** Returns the id of a new one. */
    @Upsert
    suspend fun save(play: Play): Long

    @Insert
    suspend fun add(plays: List<Play>)

    @Update
    suspend fun replace(plays: List<Play>)

    @Transaction
    suspend fun add(new: List<Play>, better: List<Play>) {
        add(new)
        replace(better)
    }

    @Query("DELETE FROM plays")
    suspend fun clear()
}

/** What only listening again could make again, so a new layout must always come with a migration. */
@Database(entities = [Play::class], version = 1, exportSchema = false)
abstract class PlayDatabase : RoomDatabase() {
    abstract fun plays(): PlayDao

    companion object {
        fun open(context: Context): PlayDatabase = Room.databaseBuilder(context, PlayDatabase::class.java, "history.db").build()
    }
}
