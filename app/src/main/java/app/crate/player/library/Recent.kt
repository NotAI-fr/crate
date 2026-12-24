package app.crate.player.library

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

fun dayOf(time: Long): LocalDate = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate()

/** Everything by when it arrived on the phone, the latest first. */
class Recent(val songs: List<Song> = emptyList(), val albums: List<Album> = emptyList())

fun recentlyAdded(songs: Collection<Song>, artists: Artists) = Recent(
    latest(songs, Song::added, Song::modified),
    latest(artists.all.flatMap { it.albums }, Album::added) { album -> album.songs.maxOf { it.modified } },
)

/**
 * The latest first. What came on the same day is in the order of the files' own dates, because copying
 * a whole library over says nothing about each song. Leaves out what has no date yet.
 */
private fun <T> latest(all: Collection<T>, added: (T) -> Long, modified: (T) -> Long): List<T> =
    all.filter { added(it) > 0 }
        .map { Triple(it, dayOf(added(it)), modified(it)) }
        .sortedWith(compareByDescending<Triple<T, LocalDate, Long>> { it.second }.thenByDescending { it.third })
        .map { it.first }

/** What arrived in the same stretch of time. */
class Arrived<T>(val title: String, val items: List<T>)

/** Splits what is in the order of [recentlyAdded] into the days of the last week, and months before that. */
fun <T> byArrival(all: List<T>, added: (T) -> Long, today: LocalDate = LocalDate.now()): List<Arrived<T>> =
    all.groupBy { arrival(dayOf(added(it)), today) }.map { (title, items) -> Arrived(title, items) }

private fun arrival(day: LocalDate, today: LocalDate): String {
    val days = ChronoUnit.DAYS.between(day, today)
    val month = day.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
    return when {
        days <= 0 -> "Today"
        days == 1L -> "Yesterday"
        days < 7 -> "${day.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)} ${day.dayOfMonth} $month"
        YearMonth.from(day) == YearMonth.from(today) -> "Earlier in $month"
        day.year == today.year -> month
        else -> "$month ${day.year}"
    }
}
