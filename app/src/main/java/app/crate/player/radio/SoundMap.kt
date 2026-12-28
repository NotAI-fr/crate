package app.crate.player.radio

import app.crate.player.history.Known
import app.crate.player.library.Song
import app.crate.player.library.guest
import app.crate.player.library.plain
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Where each song is among the others, going by how it sounds, and ways through it.
 *
 * What counts was tried out on a library of a thousand songs: tone, loudness and harmony say which songs
 * belong together. Tempo doesn't, but it does make for smooth changes from one song to the next.
 *
 * @param sounds the numbers from bliss for each of the [songs].
 * @param known for the artist of each song, and which songs are versions of each other.
 * @param styles the numbers from [StyleReader], for the songs that have them. They count too when they are there.
 */
class SoundMap(
    private val songs: List<Song>,
    sounds: List<FloatArray>,
    private val known: Map<String, Known>,
    styles: List<FloatArray?>? = null,
) {
    private val places = songs.indices.associateBy { songs[it].path }

    /** Songs that sound alike are close together in this. */
    private val sound: Array<FloatArray>

    /** The angle that stands for the tempo, where half and double are the same. */
    private val tempo = FloatArray(songs.size) { log2(max((sounds[it][TEMPO] + 1) / 2 * FASTEST, 1f)) % 1 * 2 * PI.toFloat() }

    /** Loud and bright against soft and dark, where most songs are between -1 and 1. */
    private val energy: FloatArray

    private val bySound: Closeness
    private val byStyle: Closeness?

    /** The distance between two songs that have nothing to do with each other. */
    private val usual: Float

    private val names = songs.map(::namesIn)
    private val artists = songs.indices.map(::artistOf)

    /** How much of the library each artist has made. */
    private val shares = artists.groupingBy { it }.eachCount().mapValues { it.value / songs.size.toFloat() }

    init {
        val even = evened(sounds)
        sound = Array(songs.size) { song ->
            FloatArray(PICKING.sumOf { it.count() }).also { row ->
                var at = 0
                for (group in PICKING) for (column in group) row[at++] = even[column][song] / sqrt(group.count().toFloat())
            }
        }
        energy = evened(songs.indices.map { floatArrayOf(0.6f * even[LOUDNESS][it] + 0.4f * even[BRIGHTNESS][it]) }).first()
        // With very many songs a part of them tells the same.
        val some = songs.indices.shuffled(Random(1)).take(MANY)
        bySound = Closeness(sound.asList(), some)
        byStyle = styles?.let { Closeness(directions(it), some.take(MANY / 2)) }
        usual = some.take(300).zipWithNext(::jump).sorted().let { it.getOrNull(it.size / 2) }?.takeIf { it > 0 } ?: 1f
    }

    operator fun contains(song: Song) = song.path in places

    /**
     * Songs that sound like the [like]s: the closest ones first, and then slowly further away from them. Where that
     * leaves a choice, one song goes over smoothly into the next.
     *
     * @param after what is heard before them.
     * @param without paths of songs that had their turn. Versions of those are left out too.
     * @param taste what the history says by now, by path.
     */
    fun drift(
        like: List<Song>,
        after: Song,
        without: Set<String>,
        count: Int,
        taste: Map<String, Known> = known,
        now: Long = System.currentTimeMillis(),
        random: Random = Random.Default,
    ): List<Song> {
        val start = like.mapNotNull { places[it.path] }.ifEmpty { return emptyList() }
        val distances = distancesFrom(start, taste, now)
        val choice = choose(start, distances, without, count * 2, random)
        if (choice.isEmpty()) return emptyList()
        return order(choice, places[after.path] ?: start.first(), min(count, choice.size), random).map(songs::get)
    }

    private fun distancesFrom(start: List<Int>, taste: Map<String, Known>, now: Long) = FloatArray(songs.size) { song ->
        val distance = start.map { apart(it, song) }.average().toFloat()
        val shared = if (shareGuest(start.first(), song)) 0.9f else 1f
        distance * shared * (taste[songs[song].path]?.let { reluctance(it, now) } ?: 1f)
    }

    /**
     * How much further away a song seems for what is known about it. Only a little: twice as far down the list is
     * about a tenth further away.
     */
    private fun reluctance(song: Known, now: Long): Float {
        // One skip hardly counts, and even less for a song that is often heard to the end.
        val skipped = song.skips / (song.plays + song.skips + BENEFIT)
        val days = song.lastAt?.let { (now - it).coerceAtLeast(0) / DAY_MS }
        val recent = if (days == null) 0.0 else exp(-days / RESTED_DAYS)
        return (1 + SKIPPED * skipped + RECENT * recent).toFloat()
    }

    /** The songs that come into question, best first. */
    private fun choose(start: List<Int>, distances: FloatArray, without: Set<String>, count: Int, random: Random): List<Int> {
        val works = (start.map { songs[it].path } + without).mapNotNullTo(HashSet()) { known[it]?.work }
        val lengths = start.map { songs[it].durationMs }.filter { it > 0 }
        val lengthsThatFit = min(75_000, lengths.minOrNull() ?: 75_000)..max(420_000, (lengths.maxOrNull() ?: 0) * 3 / 2)
        val perArtist = HashMap<String, Int>()
        // Someone who made half of the library may also make up half of a radio.
        fun room(artist: String) = max(count * max(shares.getValue(artist), 0.25f), 1f)
        val chosen = LinkedHashSet<Int>()
        val more = mutableListOf<Int>()
        for (song in songs.indices.filter { it !in start && songs[it].path !in without }.sortedBy { distances[it] }) {
            if (chosen.size == count) break
            val length = songs[song].durationMs
            if (length > 0 && length !in lengthsThatFit) continue
            val work = known[songs[song].path]?.work
            if (work != null && !works.add(work)) continue
            // Some sit out, so that the same song doesn't lead to the same radio each time.
            val sitsOut = random.nextFloat() < if (chosen.size < CLOSEST) SITS_OUT / 2 else SITS_OUT
            if (sitsOut || perArtist.merge(artists[song], 1, Int::plus)!! > room(artists[song])) more += song else chosen += song
        }
        // Not everyone has many songs, or music by many artists.
        chosen += more.take(count - chosen.size)
        return chosen.sortedBy { distances[it] }
    }

    /**
     * Tries out swaps until none makes it better, from a few beginnings.
     *
     * @param choice the closest one first.
     */
    private fun order(choice: List<Int>, before: Int, count: Int, random: Random): List<Int> {
        val all = choice + before
        val last = choice.size
        val jumps = Array(all.size) { a -> FloatArray(all.size) { b -> change(all[a], all[b]) } }
        // The first quarter is taken from those that are closest, and from there on it goes out to the last of them.
        val near = (count + 3) / 4
        val close = min(near + near / 2, choice.size) - 1f
        // There are more to choose from than that, for smooth changes.
        val end = min(count * 3 / 2, choice.size) - 1f
        val leeway = max(count * LEEWAY, 1f)

        fun cost(order: IntArray): Float {
            var sum = 0f
            var previous = last
            for ((place, song) in order.withIndex()) {
                val off = if (place < near) {
                    max(song - close, 0f)
                } else {
                    song - (close + (end - close) * (place + 1 - near) / (count - near))
                } / leeway
                val step = abs(energy[all[song]] - energy[all[previous]])
                val jump = jumps[previous][song]
                // One big switch stands out more than a few small ones.
                sum += off * off + SMOOTH * jump * jump + squared(max(jump - BIG_JUMP, 0f)) * 40 + squared(max(step - BIG_STEP, 0f)) * 15
                val artist = artists[all[song]]
                if (place >= 2 && artist == artists[all[previous]] && artist == artists[all[order[place - 2]]]) sum += 0.7f * (1 - shares.getValue(artist))
                var others = 0
                for (earlier in max(place - 9, 0) until place) if (artists[all[order[earlier]]] == artist) others++
                // More of someone is fine where it fits, but it shouldn't turn into a radio of one artist.
                val many = max(PER_ARTIST.toFloat(), 10 * shares.getValue(artist))
                if (others + 1 > many) sum += 1.5f * (others + 1 - many)
                previous = song
            }
            return sum
        }

        return List(BEGINNINGS) {
            val order = choice.indices.shuffled(random).take(count).toIntArray()
            var best = cost(order)
            do {
                val was = best
                for (place in order.indices) for (song in choice.indices) {
                    val old = order[place]
                    if (song == old) continue
                    val there = order.indexOf(song)
                    order[place] = song
                    if (there >= 0) order[there] = old
                    val now = cost(order)
                    if (now < best - 1e-4f) {
                        best = now
                    } else {
                        order[place] = old
                        if (there >= 0) order[there] = song
                    }
                }
            } while (best < was)
            best to order
        }.minBy { it.first }.second.map(choice::get)
    }

    /** How different two of the songs sound, where 1 is usual. */
    fun apart(one: Song, other: Song): Float = apart(places[one.path] ?: return 1f, places[other.path] ?: return 1f)

    private fun apart(a: Int, b: Int): Float {
        val sound = bySound.between(a, b)
        return if (byStyle == null || a !in byStyle || b !in byStyle) sound else (1 - STYLE) * sound + STYLE * byStyle.between(a, b)
    }

    /** How much of a switch it is from one song to the next, where 1 is what songs in any order have. */
    private fun change(a: Int, b: Int): Float = 0.6f * jump(a, b) / usual + 0.4f * apart(a, b)

    /** The part of it that is in the tone, the loudness and the beat. */
    private fun jump(a: Int, b: Int): Float {
        val across = cos(tempo[a]) - cos(tempo[b])
        val up = sin(tempo[a]) - sin(tempo[b])
        return sqrt(squares(sound[a], sound[b]) + across * across + up * up)
    }

    /** Songs of different artists, where one is a guest on the other or both have the same guest. */
    private fun shareGuest(a: Int, b: Int): Boolean = artists[a] != artists[b] &&
        (names[a].any { it != artists[b] && it in names[b] } || names[b].any { it != artists[a] && it in names[a] })

    /**
     * Who made the album, as long as they are on the song. Otherwise what someone made together with others would
     * count as by whoever is named first, and there would be room for it when they themselves have had their turn.
     */
    private fun artistOf(song: Int): String {
        val owner = songs[song].albumArtist?.split(between)?.first()?.let(::plain)
        if (owner != null && owner in credited(songs[song])) return owner
        return known[songs[song].path]?.artist ?: songs[song].artist?.let(::plain) ?: ""
    }

    private fun credited(song: Song): Set<String> =
        song.artist.orEmpty().replace(guest, "").split(between).mapTo(HashSet(), ::plain)

    private fun namesIn(song: Song): Set<String> = listOfNotNull(
        song.artist?.replace(guest, ""),
        song.albumArtist,
        song.artist?.let { guestNames.find(it)?.groupValues?.get(1) },
        guestNames.find(song.title)?.groupValues?.get(1),
    ).flatMap { it.split(between) }.mapTo(HashSet(), ::plain).apply { remove("") }

    private companion object {
        // Where bliss puts what.
        const val TEMPO = 0
        const val BRIGHTNESS = 2
        const val LOUDNESS = 8
        val PICKING = listOf(1..7, 8..9, 10..22)
        const val FASTEST = 206f

        /** How much the style counts next to the sound. */
        const val STYLE = 0.7f

        /** The two models in it, which count the same. */
        val MODELS = listOf(0..<384, 384..<584)
        const val MANY = 2000
        const val SITS_OUT = 0.2f
        const val CLOSEST = 5

        /** As if every song had been enjoyed a few times. */
        const val BENEFIT = 4.0
        const val SKIPPED = 0.15
        const val RECENT = 0.2

        /** Only the last hours. With days, whatever is played most would hardly ever come up. */
        const val RESTED_DAYS = 0.25
        const val DAY_MS = 24 * 60 * 60 * 1000.0

        /** Of ten songs in a row, before it counts against the next one. More for those who made more of the library. */
        const val PER_ARTIST = 3

        /** How much smooth changes count next to keeping to the way out. */
        const val SMOOTH = 8f
        const val LEEWAY = 0.3f
        const val BIG_JUMP = 0.55f
        const val BIG_STEP = 0.4f
        const val BEGINNINGS = 8

        val guestNames = Regex("\\b(?:feat|ft|featuring|with)\\b\\.?\\s+([^)\\]]+)", RegexOption.IGNORE_CASE)
        val between = Regex("\\s*[,;&/]\\s*|\\s+and\\s+", RegexOption.IGNORE_CASE)

        /** Column by column, so that each counts the same: around 0, and mostly between -1 and 1. */
        fun evened(rows: List<FloatArray>): List<FloatArray> = List(rows.firstOrNull()?.size ?: COLUMNS) { column ->
            val average = rows.sumOf { it[column].toDouble() } / max(rows.size, 1)
            val spread = sqrt(rows.sumOf { (it[column] - average) * (it[column] - average) } / max(rows.size, 1)).takeIf { it > 1e-6 } ?: 1.0
            FloatArray(rows.size) { ((rows[it][column] - average) / spread).toFloat() }
        }

        const val COLUMNS = 23

        fun squared(it: Float) = it * it

        /** For styles only the direction counts, seen from the middle of all songs. */
        fun directions(styles: List<FloatArray?>): List<FloatArray?> {
            val even = evened(styles.filterNotNull())
            var at = 0
            return styles.map { style ->
                if (style == null) return@map null
                val row = FloatArray(style.size) { even[it][at] }
                at++
                for (model in MODELS) {
                    val length = sqrt(model.sumOf { (row[it] * row[it]).toDouble() }).toFloat().takeIf { it > 0 } ?: continue
                    for (place in model) row[place] /= length
                }
                row
            }
        }
    }
}

/**
 * How far songs are from each other in one way, where 1 is usual.
 *
 * @param some the songs to compare all others with.
 */
private class Closeness(private val rows: List<FloatArray?>, some: List<Int>) {
    /** How far away the songs around each one are. Some are close to everything, and would be in every radio. */
    private val crowd = FloatArray(rows.size) { song ->
        val row = rows[song] ?: return@FloatArray 1f
        val nearest = FloatArray(NEIGHBOURS) { Float.MAX_VALUE }
        for (other in some) {
            if (other == song) continue
            val distance = sqrt(squares(row, rows[other] ?: continue))
            if (distance >= nearest.last()) continue
            var at = nearest.lastIndex
            while (at > 0 && nearest[at - 1] > distance) nearest[at] = nearest[--at]
            nearest[at] = distance
        }
        nearest.filter { it < Float.MAX_VALUE }.average().toFloat().takeIf { it > 0 } ?: 1f
    }

    private val usual = some.filter { it in this }.take(1000).zipWithNext(::raw).sorted()
        .let { it.getOrNull(it.size / 2) }?.takeIf { it > 0 } ?: 1f

    operator fun contains(song: Int) = rows[song] != null

    fun between(a: Int, b: Int): Float = raw(a, b) / usual

    private fun raw(a: Int, b: Int): Float = sqrt(squares(rows[a]!!, rows[b]!!) / (crowd[a] * crowd[b]))

    private companion object {
        const val NEIGHBOURS = 10
    }
}

private fun squares(one: FloatArray, other: FloatArray): Float {
    var sum = 0f
    for (at in one.indices) (one[at] - other[at]).let { sum += it * it }
    return sum
}
