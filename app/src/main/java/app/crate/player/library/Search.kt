package app.crate.player.library

import java.text.Normalizer

data class FoundFolder(
    val folder: Folder,
    /** The folder around it. Null for the ones at the very top. */
    val inside: String?,
)

/** What was found for [query], the best matches first. */
class Found(
    val query: String,
    val folders: List<FoundFolder>,
    val albums: List<Album>,
    val artists: List<Artist>,
    val songs: List<Song>,
) {
    val isEmpty: Boolean get() = folders.isEmpty() && albums.isEmpty() && artists.isEmpty() && songs.isEmpty()
}

/** Everything that can be searched, with the names prepared so that looking through them is quick. */
class SearchIndex(top: Folder, artists: Artists) {
    private val folders = foldersIn(top, around = "", isTop = true)

    private val albums = artists.all.flatMap { it.albums }
        .sortedWith(compareBy(naturalOrder, Album::name))
        .map { Entry(it, name = searchable(it.name), around = searchable(it.artist.orEmpty())) }

    private val artists = artists.all.mapNotNull { artist -> artist.name?.let { Entry(artist, name = searchable(it)) } }

    private val songs = artists.all.flatMap { it.songs }
        .sortedWith(compareBy(naturalOrder, Song::title))
        .map { song ->
            Entry(
                song,
                name = searchable(song.title),
                // Finds guests too, who aren't in the list of album artists.
                by = searchable((song.artist ?: song.albumArtist).orEmpty()),
                around = searchable(listOfNotNull(song.album, song.albumArtist).joinToString(" ")),
            )
        }

    fun search(query: String): Found {
        val words = wordsOf(query)
        return Found(query, folders.find(words), albums.find(words), artists.find(words), songs.find(words))
    }

    private fun foldersIn(folder: Folder, around: String, isTop: Boolean): List<Entry<FoundFolder>> =
        folder.folders.flatMap { child ->
            val name = searchable(child.name)
            listOf(Entry(FoundFolder(child, folder.name.takeUnless { isTop }), name, around = around)) +
                foldersIn(child, "$around $name", isTop = false)
        }
}

private class Entry<T>(
    val item: T,
    val name: String,
    /** Is enough to be found by, but comes after a match in the name. */
    val by: String = "",
    /** Only narrows it down: "salt mara" finds Salt by Mara Quill, "mara" alone doesn't find all her albums. */
    val around: String = "",
) {
    /** Lower is better. Null when it isn't a match. */
    fun rank(words: List<String>): Int? {
        if (!words.all { it in name || it in by || it in around }) return null
        val phrase = words.joinToString(" ")
        return when {
            name == phrase -> 0
            name.startsWith(phrase) -> 1
            words.all { " $name".contains(" $it") } -> 2
            words.all { it in name } -> 3
            words.any { it in name } -> 4
            words.any { it in by } -> 5
            else -> null
        }
    }
}

private fun <T> List<Entry<T>>.find(words: List<String>): List<T> {
    if (words.isEmpty()) return emptyList()
    return mapNotNull { entry -> entry.rank(words)?.let { it to entry.item } }.sortedBy { it.first }.map { it.second }
}

private val accents = Regex("\\p{M}+")
private val apostrophes = Regex("['’‘`]")
private val spaces = Regex("\\s+")
private val symbols = Regex("[^\\p{L}\\p{N}]+")

/** Letters that stay as they are when accents are taken off. */
private val letters = mapOf("ß" to "ss", "ø" to "o", "ł" to "l", "đ" to "d", "æ" to "ae", "œ" to "oe", "ı" to "i")

/** In small letters, without accents and apostrophes, because few people type those in a search. */
private fun pieces(text: String): List<String> {
    val small = text.lowercase().replace(apostrophes, "")
    val bare = Normalizer.normalize(small, Normalizer.Form.NFKD).replace(accents, "")
    return letters.entries.fold(bare) { result, (letter, plain) -> result.replace(letter, plain) }
        .split(spaces).filter { it.isNotEmpty() }
}

/** "AC/DC" becomes "ac dc acdc", so it is found whichever way it is typed. */
private fun searchable(text: String): String = pieces(text).flatMap { piece ->
    val parts = piece.split(symbols).filter { it.isNotEmpty() }
    when (parts.size) {
        // A name made of symbols only, like "+", is all there is to search for.
        0 -> listOf(piece)
        1 -> parts
        else -> parts + parts.joinToString("")
    }
}.joinToString(" ")

/** The bare words of a name, to tell whether two are the same. */
internal fun plain(text: String): String = wordsOf(text).joinToString(" ")

/** What was typed. A dash or & between words doesn't have to match. */
private fun wordsOf(query: String): List<String> {
    val pieces = pieces(query)
    return pieces.flatMap { it.split(symbols) }.filter { it.isNotEmpty() }.ifEmpty { pieces }
}
