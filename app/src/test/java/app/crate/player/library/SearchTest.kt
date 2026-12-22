package app.crate.player.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchTest {
    private fun song(folder: String, title: String, artist: String? = null, album: String? = null, albumArtist: String? = null) =
        Song("/m/$folder/$title.mp3", 1, 1, title, artist, album, albumArtist)

    private val index = listOf(
        song("Released/Night Ferry", "Cast Off", "Mara Quill", "Night Ferry"),
        song("Released/Night Ferry", "Low Water", "Mara Quill feat. Ossia", "Night Ferry", "Mara Quill"),
        song("Late night", "Two Nights", "Duo Tone", "Split the Bill"),
        song("Late night", "Night Window", "Lena Voss", "Aisle or Window"),
        song("Late night", "Tonight", "Lena Voss", "Aisle or Window"),
        song("Loud", "Thunder", "AC/DC", "Don’t Stop"),
        song("Loud", "Hoppípolla", "Sigur Rós", "Takk..."),
        song("Loud", "+", "Straße", "÷"),
    ).let { SearchIndex(buildFolders(listOf("/m"), it), buildArtists(it)) }

    private fun songs(query: String) = index.search(query).songs.map { it.title }

    @Test
    fun findsEveryKindOfThing() {
        val found = index.search("night")
        assertEquals(listOf("Night Ferry" to "Released", "Late night" to null), found.folders.map { it.folder.name to it.inside })
        assertEquals(listOf("Night Ferry"), found.albums.map { it.name })
        // The start of the title first, then the start of a word, then the middle of one.
        assertEquals(listOf("Night Window", "Two Nights", "Tonight"), found.songs.map { it.title })
        assertTrue(found.artists.isEmpty())
    }

    @Test
    fun findsSongsByArtistAndGuest() {
        assertEquals(listOf("Mara Quill"), index.search("mara").artists.map { it.name })
        assertEquals(listOf("Cast Off", "Low Water"), songs("mara"))
        assertEquals(listOf("Low Water"), songs("ossia"))
    }

    @Test
    fun severalWordsNarrowItDown() {
        assertEquals(listOf("Cast Off"), songs("off mara"))
        assertEquals(listOf("Cast Off"), songs("Mara Quill - Cast Off"))
        assertEquals(listOf("Night Window", "Tonight"), songs("aisle night"))
        assertTrue(index.search("night xyz").isEmpty)
    }

    @Test
    fun spellingNeedNotBeExact() {
        for (query in listOf("ac/dc", "acdc", "AC DC", "  ac-dc ")) assertEquals(query, listOf("Thunder"), songs(query))
        assertEquals(listOf("Hoppípolla"), songs("hoppipolla sigur ros"))
        assertEquals(1, index.search("dont stop").albums.size)
        assertEquals(1, index.search("don't").albums.size)
        assertEquals(1, index.search("strasse").artists.size)
        assertEquals(listOf("+"), songs("+"))
    }

    @Test
    fun nothingTypedFindsNothing() {
        assertTrue(index.search("").isEmpty)
        assertTrue(index.search("   ").isEmpty)
    }
}
