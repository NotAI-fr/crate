package app.crate.player.library

import org.junit.Assert.assertEquals
import org.junit.Test

class RecentTest {
    private val day = 24 * 60 * 60 * 1000L

    private fun song(title: String, album: String, added: Long, modified: Long = 0) = Song(
        "/m/$album/$title.mp3", size = 1, modified = modified, title = title, artist = "Ossia", album = album, added = added,
    )

    private fun recent(vararg songs: Song, songCount: Int = 10) =
        recentlyAdded(songs.toList(), buildArtists(songs.toList()), songCount, 10)

    @Test
    fun theLatestComeFirstAndUnknownDatesAreLeftOut() {
        val recent = recent(
            song("a", "Old", 10 * day), song("b", "New", 30 * day), song("c", "Middle", 20 * day), song("d", "Unknown", 0),
        )
        assertEquals(listOf("b", "c", "a"), recent.songs.map { it.title })
        assertEquals(listOf("New", "Middle", "Old"), recent.albums.map { it.name })
        assertEquals(listOf("b"), recent(song("a", "Old", 10 * day), song("b", "New", 30 * day), songCount = 1).songs.map { it.title })
    }

    @Test
    fun oneMoreSongDoesNotMakeAnAlbumNew() {
        val recent = recent(song("a", "Old", 10 * day), song("b", "Old", 90 * day), song("c", "New", 50 * day))
        assertEquals(listOf("b", "c", "a"), recent.songs.map { it.title })
        assertEquals(listOf("New", "Old"), recent.albums.map { it.name })
    }

    @Test
    fun onTheSameDayTheFilesOwnDatesDecide() {
        val recent = recent(song("a", "One", 20 * day + 2, modified = 1), song("b", "Two", 20 * day + 1, modified = 2))
        assertEquals(listOf("b", "a"), recent.songs.map { it.title })
        assertEquals(listOf("Two", "One"), recent.albums.map { it.name })
    }
}
