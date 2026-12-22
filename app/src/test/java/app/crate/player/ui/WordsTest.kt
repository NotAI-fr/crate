package app.crate.player.ui

import app.crate.player.library.Song
import app.crate.player.playback.QueueEntry
import app.crate.player.playback.QueueState
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class WordsTest {
    @Test
    fun daysFollowTheCalendar() {
        val today = LocalDate.of(2026, 12, 22)
        fun added(year: Int, month: Int, day: Int) = whenAdded(
            LocalDate.of(year, month, day).atTime(23, 59).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), today,
        )
        assertEquals("added today", added(2026, 12, 22))
        assertEquals("added yesterday", added(2026, 12, 21))
        assertEquals("13 days ago", added(2026, 12, 9))
        assertEquals("2 weeks ago", added(2026, 12, 8))
        assertEquals("2 months ago", added(2026, 10, 22))
        assertEquals("over a year ago", added(2025, 1, 1))
    }

    @Test
    fun theQueueIsDescribedByWhatIsKnown() {
        val entries = List(3) { QueueEntry("$it", Song("/m/$it.mp3", 1, 1, title = "$it")) }
        assertEquals("Released on shuffle, 2 left", queueLine(QueueState(entries, shuffled = true), "Released"))
        assertEquals("Released, 1 left", queueLine(QueueState(entries, index = 1), "Released"))
        assertEquals("On shuffle, 2 left", queueLine(QueueState(entries, shuffled = true), null))
        assertEquals("Last song", queueLine(QueueState(entries, index = 2), null))
    }
}
