package app.crate.player.library

import androidx.room.Entity
import androidx.room.PrimaryKey

/** One music file, with what its tags say. Missing tags are null, never "Unknown". */
@Entity(tableName = "songs")
data class Song(
    @PrimaryKey val path: String,
    val size: Long,
    val modified: Long,
    /** The title tag, or the file name when there is none. */
    val title: String,
    val artist: String? = null,
    val album: String? = null,
    val albumArtist: String? = null,
    val disc: Int? = null,
    val track: Int? = null,
    val trackTotal: Int? = null,
    val year: Int? = null,
    val durationMs: Long = 0,
    val bitrate: Int? = null,
    val sampleRate: Int? = null,
    /** Which saved cover picture belongs to this song, see [Covers]. */
    val cover: String? = null,
    /** When the file arrived on this phone. [modified] can be years older, because Syncthing keeps it. 0 when not known yet. */
    val added: Long = 0,
) {
    val folder: String get() = path.substringBeforeLast('/')
    val fileName: String get() = path.substringAfterLast('/')
}
