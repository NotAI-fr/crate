package app.crate.player.library

import android.content.SharedPreferences
import android.util.Log
import androidx.core.content.edit
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** A picture as it is in a backup. [image] is null when only [used] is known, because the user removed it. */
class SavedPicture(val image: ByteArray?, val used: Map<String, String>)

/**
 * Pictures of artists, from a file in their folder or chosen by hand. Crate shows copies of its own, so they
 * stay when the file is deleted. Each file is only used once: it doesn't come back after the user removed the
 * picture or chose another one, but a new file replaces whatever was there.
 */
class ArtistPictures(
    scope: CoroutineScope,
    private val library: Library,
    private val covers: Covers,
    private val saved: SharedPreferences,
) {
    /** [picture] is a key in [Covers]. [used] has the files that were seen, and their marks from [Library.artistPictures]. */
    private data class Entry(val picture: String? = null, val used: Map<String, String> = emptyMap())

    private val entries = MutableStateFlow(read())
    private val _keys = MutableStateFlow(keysOf(entries.value))

    /** What to show, by the key of the artist. */
    val keys: StateFlow<Map<String, String>> = _keys.asStateFlow()

    /** The last of [Library.edits] whose files are in use. */
    internal val followed = MutableStateFlow(0)

    private val turn = Mutex()
    private var lastFiles: Map<String, String>? = null
    private var lastSongs: Map<String, Song>? = null

    init {
        scope.launch {
            // Not right after removing one, because that can be undone.
            turn.withLock { withContext(Dispatchers.IO) { covers.deleteArtistsExcept(keys.value.values.toSet()) } }
            // At 0 nobody has looked in the folders yet.
            library.edits.filter { it > 0 }.collect { edit ->
                turn.withLock { withContext(Dispatchers.IO) { useNewFiles() } }
                followed.value = edit
            }
        }
    }

    /** Returns whether [picture] is one. */
    suspend fun choose(artist: String, picture: ByteArray): Boolean = turn.withLock {
        val key = withContext(Dispatchers.IO) { covers.saveArtist(picture) } ?: return false
        change(artist) { it.copy(picture = key) }
        true
    }

    /** Returns how to undo it. */
    fun remove(artist: String): () -> Unit {
        val before = keys.value[artist]
        change(artist) { it.copy(picture = null) }
        return { change(artist) { if (it.picture == null) it.copy(picture = before) else it } }
    }

    /** By the key of the artist. */
    suspend fun export(): Map<String, SavedPicture> = withContext(Dispatchers.IO) {
        entries.value.mapValues { (_, entry) ->
            SavedPicture(entry.picture?.let { covers.large(it).takeIf(File::isFile)?.readBytes() }, entry.used)
        }
    }

    /** Replaces the pictures of the same artists, and leaves the others alone. */
    suspend fun restore(pictures: Map<String, SavedPicture>) = turn.withLock {
        withContext(Dispatchers.IO) {
            for ((artist, picture) in pictures) {
                val key = picture.image?.let(covers::saveArtist)
                // With the files it came after, or those would replace it when they are found.
                change(artist) { Entry(key ?: it.picture, it.used + picture.used) }
            }
        }
    }

    private fun useNewFiles() {
        val files = library.artistPictures
        val songs = library.songs.value ?: return
        if (files == lastFiles && songs === lastSongs) return
        lastFiles = files
        lastSongs = songs

        // Forgets deleted files, so that they count as new when they are put back. Not when the whole folder is
        // out of reach, such as on a memory card.
        for ((artist, entry) in entries.value) {
            val deleted = entry.used.keys.filter { path -> File(path).let { !it.exists() && it.parentFile?.isDirectory == true } }
            if (deleted.isNotEmpty()) change(artist) { it.copy(used = it.used - deleted.toSet()) }
        }
        if (files.isEmpty()) return

        val artists = buildArtists(songs.values)
        val owners = files.keys.map { File(it).parent!! }.distinct().associateWith { artistOfFolder(it, artists) }
        files.keys.groupBy { owners[File(it).parent!!] }.forEach { (artist, paths) ->
            if (artist != null) useNewFiles(artist, paths.associateWith(files::getValue))
        }
    }

    private fun useNewFiles(artist: Artist, files: Map<String, String>) {
        val before = entries.value[artist.key]?.used.orEmpty()
        // By its mark, so that a file isn't new when its folder has another name.
        val new = files.filterValues { it !in before.values }.keys.sortedWith(
            compareBy<String> { !isNamedAfter(File(it).parent!!, artist) }
                .thenBy { path -> path.count { it == '/' } }
                .thenBy { !File(it).name.startsWith(".") }
                .thenBy { it },
        )
        val unread = mutableSetOf<String>()
        val picture = new.firstNotNullOfOrNull { path ->
            try {
                covers.saveArtist(File(path).readBytes())
            } catch (e: IOException) {
                Log.w("Crate", "Could not read a picture of an artist", e)
                unread += path
                null
            }
        }
        val used = files - unread
        change(artist.key) { Entry(picture ?: it.picture, it.used.filterValues { mark -> mark !in used.values } + used) }
    }

    @Synchronized
    private fun change(artist: String, how: (Entry) -> Entry) {
        val before = entries.value[artist] ?: Entry()
        val after = how(before)
        if (after == before) return
        entries.update { if (after == Entry()) it - artist else it + (artist to after) }
        _keys.value = keysOf(entries.value)
        saved.edit {
            if (after == Entry()) remove(artist)
            else putString(artist, JSONObject().putOpt("picture", after.picture).put("used", JSONObject(after.used)).toString())
        }
    }

    private fun read(): Map<String, Entry> = saved.all.mapValues { (_, value) ->
        val entry = JSONObject(value as String)
        val used = entry.getJSONObject("used")
        Entry(entry.optString("picture").ifEmpty { null }, used.keys().asSequence().associateWith(used::getString))
    }

    private fun keysOf(entries: Map<String, Entry>) =
        entries.mapNotNull { (artist, entry) -> entry.picture?.let { artist to it } }.toMap()
}

/** Whose folder it is: the artist it is named after, or else the one who made most of the songs in it. */
internal fun artistOfFolder(folder: String, artists: Artists): Artist? {
    val inside = artists.all.filter { it.name != null }
        .associateWith { artist -> artist.songs.count { isInside(it.folder, folder) } }.filterValues { it > 0 }
    return inside.keys.find { isNamedAfter(folder, it) }
        ?: inside.entries.find { it.value * 2 > inside.values.sum() }?.key
}

private fun isNamedAfter(folder: String, artist: Artist) = plain(folder.substringAfterLast('/')) == plain(artist.name.orEmpty())
