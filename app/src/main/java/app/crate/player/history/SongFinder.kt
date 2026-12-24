package app.crate.player.history

import app.crate.player.library.Song
import app.crate.player.library.guest
import app.crate.player.library.plain

private val remaster = Regex("\\s*[-(\\[]\\s*(\\d{4}\\s+)?(digital(ly)?\\s+)?remaster(ed)?(\\s+\\d{4})?(\\s+version)?\\s*[)\\]]?$", RegexOption.IGNORE_CASE)
/** Only the guest itself, because "[v2]" or "- Remix" after it is another song. */
private val guestInTitle = Regex("\\s+([(\\[](feat|ft|featuring)\\b[^)\\]]*[)\\]]|(feat|ft|featuring)\\b\\.?\\s((?!\\s-\\s|\\s[(\\[]).)*)", RegexOption.IGNORE_CASE)
private val betweenArtists = Regex("\\s*[,;&/]\\s*")

/** Names the way they can be compared. Remembers them, because a history has the same ones over and over. */
class Names {
    private val titles = HashMap<String, String>()
    private val artists = HashMap<String, List<String>>()

    /** Without guests and remasters, which not everyone writes down. A live version or a remix stays another song. */
    fun title(name: String): String = titles.getOrPut(name) { plain(name.replace(guestInTitle, "").replace(remaster, "").ifBlank { name }) }

    /** The whole name, and the first artist in it: some say "Mara Quill, Ossia" and others just "Mara Quill". */
    fun artists(name: String): List<String> = artists.getOrPut(name) {
        val main = name.replace(guest, "")
        listOf(plain(main), plain(main.split(betweenArtists).first().ifBlank { main })).distinct()
    }
}

/** Finds songs by what they are called, for plays from elsewhere. */
class SongFinder(songs: Collection<Song>) {
    private val names = Names()
    private val byTitle = songs.groupBy { names.title(it.title) }

    fun find(title: String, artist: String, album: String?): Song? {
        val wanted = names.artists(artist)
        val matches = byTitle[names.title(title)].orEmpty().filter { song ->
            listOfNotNull(song.artist, song.albumArtist).any { name -> names.artists(name).any { it in wanted } }
        }
        return matches.find { album != null && it.album != null && names.title(it.album) == names.title(album) } ?: matches.firstOrNull()
    }
}
