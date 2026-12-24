package app.crate.player.settings

import app.crate.player.history.Ended
import app.crate.player.history.History
import app.crate.player.history.Play
import app.crate.player.library.ArtistPictures
import app.crate.player.library.Library
import app.crate.player.library.PlaylistFiles
import app.crate.player.library.Playlists
import app.crate.player.library.SavedEntry
import app.crate.player.library.SavedPicture
import app.crate.player.library.StoredPlaylist
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** What the user can leave out of a backup, or leave alone when restoring one. */
enum class Part { Likes, Playlists, History, Pictures, Settings }

/** What is in a backup file, read but not yet used. */
class BackupContent(
    /** How much there is of each part, without those that aren't in it. */
    val sizes: Map<Part, Int>,
    val date: String,
    val likes: List<SavedEntry>,
    val playlists: List<StoredPlaylist>,
    val settings: Map<String, Any?>,
    val musicFolders: List<String>,
    val ignoredFolders: List<String>,
    val playlistFolder: String?,
    val plays: List<Play>,
    val pictures: Map<String, SavedPicture>,
)

/**
 * Puts the likes, playlists, listening history, pictures of artists and settings in one file, and gets them back
 * from there. The music itself isn't in it. The file is a zip with a text and the pictures. Before there were
 * pictures it was only the text.
 */
class Backup(
    private val library: Library,
    private val playlists: Playlists,
    private val files: PlaylistFiles,
    private val settings: Settings,
    private val history: History,
    private val pictures: ArtistPictures,
) {
    /** How much there is of each part now. */
    suspend fun sizes(): Map<Part, Int> {
        val lists = playlists.saved.filterNotNull().first()
        return mapOf(
            Part.Likes to lists[Playlists.LIKED]?.entries.orEmpty().size,
            Part.Playlists to (lists - Playlists.LIKED).size,
            Part.History to history.count.first(),
            Part.Pictures to pictures.keys.value.size,
            Part.Settings to 1,
        )
    }

    suspend fun write(to: OutputStream, parts: Set<Part>) {
        val lists = playlists.saved.filterNotNull().first()
        val own = (lists - Playlists.LIKED).values
        val plays = if (Part.History in parts) history.all() else emptyList()
        val artists = if (Part.Pictures in parts) pictures.export() else emptyMap()
        val images = mutableMapOf<String, ByteArray>()
        withContext(Dispatchers.IO) {
            val all = JSONObject().put(VERSION, 1).put("date", LocalDate.now().toString())
            if (Part.Likes in parts) all.put("likes", write(lists[Playlists.LIKED]?.entries.orEmpty()))
            if (Part.Playlists in parts) {
                all.put("playlists", JSONArray(own.map { JSONObject().put("name", it.name).put("songs", write(it.entries)) }))
            }
            if (Part.History in parts) all.put("history", JSONArray(plays.map(::write)))
            if (Part.Pictures in parts) {
                val saved = JSONObject()
                for ((artist, picture) in artists) {
                    // Numbered, because names of artists can have anything in them.
                    val name = picture.image?.let { image -> "artists/${images.size + 1}.jpg".also { images[it] = image } }
                    saved.put(artist, JSONObject().putOpt("file", name).put("used", JSONObject(picture.used)))
                }
                all.put("artist pictures", saved)
            }
            if (Part.Settings in parts) {
                all.put("settings", JSONObject(settings.export()))
                    .put("music folders", JSONArray(library.roots.value))
                    .put("ignored folders", JSONArray(library.ignored.value))
                    .putOpt("playlist folder", files.folder.value)
            }
            val zip = ZipOutputStream(to)
            zip.putNextEntry(ZipEntry(TEXT))
            zip.write(all.toString(1).toByteArray())
            for ((name, image) in images) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(image)
            }
            zip.finish()
        }
    }

    /** Null when [file] isn't a backup made by Crate. */
    fun read(file: ByteArray): BackupContent? = try {
        val inside = unpack(file)
        val all = JSONObject((inside[TEXT] ?: file).decodeToString())
        if (all.getInt(VERSION) != 1) null else content(all, inside)
    } catch (e: JSONException) {
        null
    } catch (e: IOException) {
        null
    }

    /** Empty when it isn't a zip. */
    private fun unpack(file: ByteArray): Map<String, ByteArray> {
        val zip = ZipInputStream(file.inputStream())
        return generateSequence { zip.nextEntry }.associate { it.name to zip.readBytes() }
    }

    private fun content(all: JSONObject, inside: Map<String, ByteArray>): BackupContent {
        val likes = all.optJSONArray("likes")?.let(::entries)
        val own = all.optJSONArray("playlists")?.objects()?.map { StoredPlaylist(it.getString("name"), entries(it.getJSONArray("songs"))) }
        val plays = all.optJSONArray("history")?.objects()?.map(::play)
        val artists = all.optJSONObject("artist pictures")?.let { saved ->
            saved.keys().asSequence().associateWith { artist ->
                val picture = saved.getJSONObject(artist)
                val used = picture.getJSONObject("used")
                SavedPicture(inside[picture.optString("file")], used.keys().asSequence().associateWith(used::getString))
            }
        }
        val values = all.optJSONObject("settings")
        return BackupContent(
            sizes = listOfNotNull(
                likes?.let { Part.Likes to it.size },
                own?.let { Part.Playlists to it.size },
                plays?.let { Part.History to it.size },
                artists?.let { Part.Pictures to it.values.count { picture -> picture.image != null } },
                values?.let { Part.Settings to 1 },
            ).toMap(),
            date = all.getString("date"),
            likes = likes.orEmpty(),
            playlists = own.orEmpty(),
            settings = values?.let { it.keys().asSequence().associateWith(it::get) }.orEmpty(),
            musicFolders = all.optJSONArray("music folders")?.let(::strings).orEmpty(),
            ignoredFolders = all.optJSONArray("ignored folders")?.let(::strings).orEmpty(),
            playlistFolder = all.optString("playlist folder").ifEmpty { null },
            plays = plays.orEmpty(),
            pictures = artists.orEmpty(),
        )
    }

    /**
     * Likes, playlists and plays are added to what is there. Settings, and pictures of the same artists, are
     * replaced. Only does the [parts] that are in it. Returns whether the settings could be used.
     */
    suspend fun restore(content: BackupContent, parts: Set<Part>): Boolean {
        val chosen = parts intersect content.sizes.keys
        // Before the folders, where files for the same artists may be found.
        if (Part.Pictures in chosen) pictures.restore(content.pictures)
        var fits = true
        var playlistFolder: String? = null
        if (Part.Settings in chosen) {
            val roots = withContext(Dispatchers.IO) {
                playlistFolder = content.playlistFolder?.takeIf { File(it).isDirectory }
                content.musicFolders.filter { File(it).isDirectory }
            }
            fits = settings.restore(content.settings)
            roots.forEach(library::addRoot)
            content.ignoredFolders.forEach(library::ignore)
        }
        playlists.saved.filterNotNull().first()
        playlists.bringBack(
            content.likes.takeIf { Part.Likes in chosen }.orEmpty(),
            content.playlists.takeIf { Part.Playlists in chosen }.orEmpty(),
        )
        if (Part.History in chosen) history.add(content.plays)
        // After the playlists, which then recognise their files.
        playlistFolder?.let { if (files.folder.value == null) files.choose(it) }
        return fits
    }

    private fun write(entries: List<SavedEntry>) = JSONArray(
        entries.map {
            JSONObject().put("path", it.path).put("title", it.title).putOpt("artist", it.artist).putOpt("album", it.album)
                .put("length", it.durationMs)
        },
    )

    private fun entries(list: JSONArray): List<SavedEntry> = list.objects().mapIndexed { place, song ->
        SavedEntry(
            0, place, song.getString("path"), song.getString("title"),
            song.optString("artist").ifEmpty { null }, song.optString("album").ifEmpty { null }, song.getLong("length"),
        )
    }

    private fun write(play: Play) = JSONObject().put("time", play.startedAt).put("title", play.title).putOpt("artist", play.artist)
        .putOpt("album", play.album).putOpt("path", play.path).put("length", play.durationMs).putOpt("heard", play.heardMs).put("ended", play.ended.name)

    private fun play(saved: JSONObject) = Play(
        startedAt = saved.getLong("time"),
        title = saved.getString("title"),
        artist = saved.optString("artist").ifEmpty { null },
        album = saved.optString("album").ifEmpty { null },
        path = saved.optString("path").ifEmpty { null },
        durationMs = saved.getLong("length"),
        heardMs = if (saved.has("heard")) saved.getLong("heard") else null,
        ended = Ended.entries.find { it.name == saved.getString("ended") } ?: Ended.Unknown,
    )

    private fun JSONArray.objects() = List(length(), ::getJSONObject)

    private fun strings(list: JSONArray) = List(list.length(), list::getString)

    private companion object {
        const val VERSION = "crate backup"
        const val TEXT = "backup.json"
    }
}
