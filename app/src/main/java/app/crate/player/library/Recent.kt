package app.crate.player.library

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

fun dayOf(time: Long): LocalDate = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate()

/** What arrived on the phone last, for Home. */
class Recent(val songs: List<Song> = emptyList(), val albums: List<Album> = emptyList())

fun recentlyAdded(songs: Collection<Song>, artists: Artists, songCount: Int, albumCount: Int) = Recent(
    latest(songs, Song::added, Song::modified).take(songCount),
    latest(artists.all.flatMap { it.albums }, Album::added) { album -> album.songs.maxOf { it.modified } }.take(albumCount),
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
