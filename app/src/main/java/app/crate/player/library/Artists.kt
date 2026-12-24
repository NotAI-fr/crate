package app.crate.player.library

import java.text.Normalizer

/** Songs that belong together, in the order of the record. */
class Album(
    val key: String,
    val name: String,
    /** The one whose album it is. Null when the tags don't say. */
    val artist: String?,
    val songs: List<Song>,
) {
    /** What most of its songs say, because a bonus track can have a year of its own. */
    val year: Int? = songs.mapNotNull { it.year }.mostCommon()
    val cover: String? = songs.firstNotNullOfOrNull { it.cover }
    val durationMs: Long = songs.sumOf { it.durationMs }

    /** When the first of its songs arrived, so one more song on an old album doesn't make it new. 0 when not known. */
    val added: Long = songs.map { it.added }.filter { it > 0 }.minOrNull() ?: 0
}

class Artist(
    val key: String,
    /** Null for the songs whose tags name nobody. */
    val name: String?,
    /** Newest first. */
    val albums: List<Album>,
    /** By title. */
    val songs: List<Song>,
) {
    val cover: String? = albums.firstNotNullOfOrNull { it.cover } ?: songs.firstNotNullOfOrNull { it.cover }

    val newest: Long = songs.maxOf { it.modified }

    /** Album by album, then what is on no album. */
    val inAlbumOrder: List<Song> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val onAlbums = albums.flatMap { it.songs }
        onAlbums + (songs - onAlbums.toSet())
    }
}

/** Everyone in the library, and where each song belongs. */
class Artists(
    /** By name. Songs without any artist come last. */
    val all: List<Artist>,
) {
    private val byKey = all.associateBy { it.key }
    private val albums = all.flatMap { it.albums }.associateBy { it.key }
    private val artistOf = all.flatMap { artist -> artist.songs.map { it.path to artist } }.toMap()
    private val albumOf = albums.values.flatMap { album -> album.songs.map { it.path to album } }.toMap()

    fun artist(key: String): Artist? = byKey[key]
    fun album(key: String): Album? = albums[key]
    fun artistOf(song: Song): Artist? = artistOf[song.path]
    fun albumOf(song: Song): Album? = albumOf[song.path]
}

/** Groups by album artist, so that guests on single songs don't fill the list. */
fun buildArtists(songs: Collection<Song>): Artists {
    val named = ownersOf(songs).entries.groupBy({ it.value?.let(::sameName).orEmpty() }, { it.key to it.value })
    val inFolder = songs.groupBy { it.folder }

    val artists = named.map { (key, owned) ->
        val name = owned.mapNotNull { it.second }.mostCommon()
        val theirs = owned.map { it.first }
        val paths = theirs.mapTo(HashSet()) { it.path }
        val albums = theirs.groupBy { song ->
            when {
                song.album != null -> "$key\n${sameName(song.album)}"
                // Without a tag the folder is the album, unless it is a pile of songs by all sorts of people.
                name != null && inFolder.getValue(song.folder).all { it.path in paths } -> "$key\n/${song.folder}"
                else -> null
            }
        }
        Artist(
            key = key,
            name = name,
            albums = albums.mapNotNull { (albumKey, onIt) ->
                if (albumKey == null) return@mapNotNull null
                val title = onIt.mapNotNull { it.album }.mostCommon() ?: onIt.first().folder.substringAfterLast('/')
                Album(albumKey, title, name, onIt.sortedWith(albumOrder))
            }.sortedWith(compareByDescending<Album> { it.year ?: 0 }.thenBy(naturalOrder) { it.name }),
            songs = theirs.sortedWith(compareBy(naturalOrder, Song::title)),
        )
    }
    return Artists(artists.sortedWith(compareBy<Artist> { it.name == null }.thenBy(naturalOrder) { it.name.orEmpty() }))
}

/** " (feat. Ossia)" and the like, at the end of a name. */
internal val guest = Regex("\\s+[(\\[]?(feat\\.?|ft\\.?|featuring)\\s.*", RegexOption.IGNORE_CASE)

/**
 * Who each song is filed under: the album artist, or the artist when there is no such tag. "Mara Quill
 * feat. Ossia" and "Mara Quill, Ossia" are filed under Mara Quill when the songs around them are too.
 */
private fun ownersOf(songs: Collection<Song>): Map<Song, String?> {
    val owners = HashMap<Song, String?>(songs.size * 2)
    for (record in songs.groupBy { it.folder to it.album?.let(::sameName) }.values) {
        val sure = record.mapNotNull { it.albumArtist }.mostCommon().takeIf { record.first().album != null }
        val names = record.mapNotNullTo(HashSet()) { it.artist?.replace(guest, "") }
        for (song in record) {
            owners[song] = song.albumArtist ?: sure ?: song.artist?.replace(guest, "")?.let { artist ->
                names.filter { artist.startsWith("$it, ") || artist.startsWith("$it & ") || artist.startsWith("$it; ") }
                    .minByOrNull { it.length } ?: artist
            }
        }
    }
    return owners
}

/** The same for names that only differ in capitals, spaces or how accents are stored. */
private fun sameName(name: String): String =
    Normalizer.normalize(name, Normalizer.Form.NFC).trim().replace(Regex("\\s+"), " ").lowercase()

private fun <T : Any> List<T>.mostCommon(): T? = groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
