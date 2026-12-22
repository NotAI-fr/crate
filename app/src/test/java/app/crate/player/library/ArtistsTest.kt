package app.crate.player.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ArtistsTest {
    private fun song(
        path: String,
        artist: String? = null,
        album: String? = null,
        albumArtist: String? = null,
        year: Int? = null,
        track: Int? = null,
        disc: Int? = null,
        title: String = path.substringAfterLast('/').substringBeforeLast('.'),
    ) = Song("/m/$path", 1, 1, title, artist, album, albumArtist, disc, track, year = year)

    private fun names(vararg songs: Song) = buildArtists(songs.toList()).all.map { it.name }

    @Test
    fun groupsByAlbumArtistAndFallsBackToTheArtist() {
        val artists = buildArtists(
            listOf(
                song("a/1.mp3", "Mara Quill feat. Ossia", "Night Ferry", "Mara Quill"),
                song("a/2.mp3", "Ossia", "Night Ferry", "Mara Quill"),
                song("b/1.mp3", "Ossia", "Tidewrack"),
            ),
        )
        assertEquals(listOf("Mara Quill", "Ossia"), artists.all.map { it.name })
        assertEquals(listOf(2, 1), artists.all.map { it.songs.size })
    }

    @Test
    fun guestsDoNotBecomeArtistsWhenTheAlbumArtistIsMissing() {
        assertEquals(
            listOf("Mara Quill"),
            names(
                song("a/1.mp3", "Mara Quill", "Night Ferry"),
                song("a/2.mp3", "Mara Quill feat. Ossia", "Night Ferry"),
                song("a/3.mp3", "Mara Quill (ft. Lena Voss)", "Night Ferry"),
                song("a/4.mp3", "Mara Quill, Ossia", "Night Ferry"),
                song("a/5.mp3", "Mara Quill & Ossia", "Night Ferry"),
            ),
        )
        // A name with a comma is left alone when nothing says otherwise.
        assertEquals(listOf("Tyler, the Creator"), names(song("b/1.mp3", "Tyler, the Creator", "Igor")))
        // One song that does have the tag speaks for the rest of the record.
        assertEquals(
            listOf("Various Artists"),
            names(song("c/1.mp3", "Ossia", "Mix", "Various Artists"), song("c/2.mp3", "Lena Voss", "Mix")),
        )
    }

    @Test
    fun spellingDifferencesDoNotSplitAnArtistOrAlbum() {
        val artists = buildArtists(
            listOf(
                song("a/1.mp3", "Beyonc\u00e9", "Lemonade"),
                song("a/2.mp3", "Beyonc\u00e9", "Lemonade"),
                song("b/1.mp3", "beyonce\u0301 ", "LEMONADE"),
            ),
        )
        assertEquals("Beyonc\u00e9", artists.all.single().name)
        assertEquals("Lemonade", artists.all.single().albums.single().name)
    }

    @Test
    fun albumsAreNewestFirstAndInTheOrderOfTheRecord() {
        val artist = buildArtists(
            listOf(
                song("a/x.mp3", "Mara Quill", "Small Hours", year = 2021, track = 1),
                song("b/z.mp3", "Mara Quill", "Night Ferry", year = 2024, track = 1, disc = 2),
                song("b/y.mp3", "Mara Quill", "Night Ferry", year = 2024, track = 2, disc = 1),
                song("b/w.mp3", "Mara Quill", "Night Ferry", year = 1999, track = 1, disc = 1),
                song("c/v.mp3", "Mara Quill", "Undated"),
            ),
        ).all.single()
        assertEquals(listOf("Night Ferry", "Small Hours", "Undated"), artist.albums.map { it.name })
        assertEquals(2024, artist.albums.first().year)
        assertEquals(listOf("w", "y", "z", "x", "v"), artist.inAlbumOrder.map { it.title })
        assertEquals(listOf("v", "w", "x", "y", "z"), artist.songs.map { it.title })
    }

    @Test
    fun withoutAnAlbumTagTheFolderIsTheAlbumUnlessItIsAPileOfSongs() {
        val own = buildArtists(listOf(song("Demos/1.mp3", "Ossia"), song("Demos/2.mp3", "Ossia"))).all.single()
        assertEquals("Demos", own.albums.single().name)

        val pile = buildArtists(listOf(song("Loose/1.mp3", "Ossia"), song("Loose/2.mp3", "Lena Voss")))
        assertEquals(listOf(0, 0), pile.all.map { it.albums.size })
        assertEquals(1, pile.all.first().inAlbumOrder.size)
        assertNull(pile.albumOf(pile.all.first().songs.single()))
    }

    @Test
    fun songsWithoutAnyArtistComeLast() {
        val nobody = song("Loose/voice memo.mp3")
        val artists = buildArtists(listOf(nobody, song("Loose/2.mp3", "Zed")))
        assertEquals(listOf("Zed", null), artists.all.map { it.name })
        assertEquals(artists.all.last(), artists.artistOf(nobody))
    }

    @Test
    fun aBigLibraryIsQuick() {
        val songs = List(5000) { song("${it / 10}/$it.mp3", "Artist ${it / 40}", "Album ${it / 10}", year = 2000 + it % 20) }
        buildArtists(songs)
        val start = System.nanoTime()
        assertEquals(125, buildArtists(songs).all.size)
        assert(System.nanoTime() - start < 2_000_000_000)
    }
}
