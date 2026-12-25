package app.crate.player.radio

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert

/** How the file at [path] sounds, for as long as the file stays the same. */
@Entity(tableName = "sounds")
class Measured(
    @PrimaryKey val path: String,
    val size: Long,
    val modified: Long,
    /** See [MEASURED_BY] and [STYLED_BY]. */
    val madeBy: Int,
    /** The numbers as bytes. Null when it didn't work. */
    val sound: ByteArray?,
    /** How often it was tried without getting anywhere. */
    val tries: Int = 0,
)

@Dao
interface SoundDao {
    @Query("SELECT * FROM sounds")
    suspend fun all(): List<Measured>

    @Upsert
    suspend fun save(measured: List<Measured>)

    @Query("DELETE FROM sounds WHERE path = :path")
    suspend fun delete(path: String)
}

/** Can all be measured again, but that takes a phone an hour or so. Not for a small change, then. */
@Database(entities = [Measured::class], version = 1, exportSchema = false)
abstract class SoundDatabase : RoomDatabase() {
    abstract fun sounds(): SoundDao

    companion object {
        fun open(context: Context, name: String = "sounds.db"): SoundDatabase =
            Room.databaseBuilder(context, SoundDatabase::class.java, name).build()
    }
}
