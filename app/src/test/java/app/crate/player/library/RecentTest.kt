package app.crate.player.library

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class RecentTest {
    private val day = 24 * 60 * 60 * 1000L

    private fun song(title: String, album: String, added: Long, modified: Long = 0) = Song(
        "/m/$album/$title.mp3", size = 1, modified = modified, title = title, artist = "Ossia", album = album, added = added,
    )

    private fun recent(vararg songs: Song) = recentlyAdded(songs.toList(), buildArtists(songs.toList()))

    @Test
    fun theLatestComeFirstAndUnknownDatesAreLeftOut() {
        val recent = recent(
            song("a", "Old", 10 * day), song("b", "New", 30 * day), song("c", "Middle", 20 * day), song("d", "Unknown", 0),
        )
        assertEquals(listOf("b", "c", "a"), recent.songs.map { it.title })
        assertEquals(listOf("New", "Middle", "Old"), recent.albums.map { it.name })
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

    @Test
    fun daysComeFirstAndThenMonths() {
        val today = LocalDate.of(2026, 12, 24)
        val dates = listOf(
            today.plusDays(1), today, today.minusDays(1), today.minusDays(6), today.minusDays(7),
            LocalDate.of(2026, 12, 1), LocalDate.of(2026, 11, 30), LocalDate.of(2025, 12, 24),
        )
        val groups = byArrival(dates, { it.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() }, today)
        assertEquals(
            listOf("Today" to 2, "Yesterday" to 1, "Friday 18 December" to 1, "Earlier in December" to 2, "November" to 1, "December 2025" to 1),
            groups.map { it.title to it.items.size },
        )
    }
}
