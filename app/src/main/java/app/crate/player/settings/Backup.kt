package app.crate.player.settings

import app.crate.player.history.Ended
import app.crate.player.history.History
import app.crate.player.history.Play
import app.crate.player.library.Library
import app.crate.player.library.PlaylistFiles
import app.crate.player.library.Playlists
import app.crate.player.library.SavedEntry
import app.crate.player.library.StoredPlaylist
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** What is in a backup file, read but not yet used. */
class BackupContent(
    val date: String,
    val likes: List<SavedEntry>,
    val playlists: List<StoredPlaylist>,
    val settings: Map<String, Any?>,
    val musicFolders: List<String>,
    val ignoredFolders: List<String>,
    val playlistFolder: String?,
    /** Empty in backups from before 0.15. */
    val plays: List<Play>,
)

/** Puts the likes, playlists, listening history and settings in one file, and gets them back from there. The music itself isn't in it. */
class Backup(
    private val library: Library,
    private val playlists: Playlists,
    private val files: PlaylistFiles,
    private val settings: Settings,
    private val history: History,
) {
    suspend fun write(): String {
        val lists = playlists.saved.filterNotNull().first()
        val own = (lists - Playlists.LIKED).values
        val plays = history.all()
        return withContext(Dispatchers.Default) {
            JSONObject()
                .put(VERSION, 1)
                .put("date", LocalDate.now().toString())
                .put("likes", write(lists[Playlists.LIKED]?.entries.orEmpty()))
                .put("playlists", JSONArray(own.map { JSONObject().put("name", it.name).put("songs", write(it.entries)) }))
                .put("settings", JSONObject(settings.export()))
                .put("music folders", JSONArray(library.roots.value))
                .put("ignored folders", JSONArray(library.ignored.value))
                .putOpt("playlist folder", files.folder.value)
                .put("history", JSONArray(plays.map(::write)))
                .toString(1)
        }
    }

    /** Null when [text] isn't a backup made by Crate. */
    fun read(text: String): BackupContent? = try {
        val all = JSONObject(text)
        if (all.getInt(VERSION) != 1) {
            null
        } else {
            BackupContent(
                all.getString("date"),
                entries(all.getJSONArray("likes")),
                all.getJSONArray("playlists").objects().map { StoredPlaylist(it.getString("name"), entries(it.getJSONArray("songs"))) },
                all.getJSONObject("settings").let { values -> values.keys().asSequence().associateWith(values::get) },
                strings(all.getJSONArray("music folders")),
                strings(all.getJSONArray("ignored folders")),
                all.optString("playlist folder").ifEmpty { null },
                all.optJSONArray("history")?.objects().orEmpty().map(::play),
            )
        }
    } catch (e: JSONException) {
        null
    }

    /** Likes, playlists and plays are added to what is there. Settings are replaced. Returns whether those could be used. */
    suspend fun restore(content: BackupContent): Boolean {
        val (roots, playlistFolder) = withContext(Dispatchers.IO) {
            content.musicFolders.filter { File(it).isDirectory } to content.playlistFolder?.takeIf { File(it).isDirectory }
        }
        val fits = settings.restore(content.settings)
        roots.forEach(library::addRoot)
        content.ignoredFolders.forEach(library::ignore)
        playlists.saved.filterNotNull().first()
        playlists.bringBack(content.likes, content.playlists)
        history.add(content.plays)
        // After the playlists, which then recognise their files.
        if (files.folder.value == null && playlistFolder != null) files.choose(playlistFolder)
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
    }
}
