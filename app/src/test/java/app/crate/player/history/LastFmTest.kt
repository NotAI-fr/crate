package app.crate.player.history

import app.crate.player.library.Song
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class LastFmTest {
    private val now = at("2026-12-24T12:00:00Z")

    private fun at(time: String) = Instant.parse(time).toEpochMilli()

    private fun read(text: String) = readScrobbles(text, now)

    @Test
    fun readsTheFileWithNamedColumns() {
        val text = "\uFEFFuts,utc_time,artist,artist_mbid,album,album_mbid,track,track_mbid\r\n" +
            "\"1766572500\",\"24 Dec 2025, 10:35\",\"Mara Quill, Ossia\",\"\",\"Night Ferry\",\"\",\"Say \"\"Low\"\" Water\",\"\"\r\n" +
            "\"1766572800\",\"24 Dec 2025, 10:40\",\"Björk\",\"\",\"\",\"\",\"Jóga\",\"\"\r\n" +
            // A scrobbler that thought it was 1970, and a damaged line.
            "\"300\",\"01 Jan 1970, 00:05\",\"Mara Quill\",\"\",\"\",\"\",\"Cast Off\",\"\"\r\n\"1766572900\"\r\n"
        assertEquals(
            listOf(
                Scrobble(at("2025-12-24T10:35:00Z"), "Say \"Low\" Water", "Mara Quill, Ossia", "Night Ferry"),
                Scrobble(at("2025-12-24T10:40:00Z"), "Jóga", "Björk", null),
            ),
            read(text),
        )
    }

    @Test
    fun readsTheFileWithoutNamedColumns() {
        val text = "Mara Quill,Night Ferry,Cast Off,\nMara Quill,Night Ferry,Low Water,\"24 Dec 2025, 10:35\"\n" +
            "Mara Quill,,\"Yes, No\nMaybe\",02 Sep 2025 9:05"
        assertEquals(
            listOf(
                Scrobble(at("2025-12-24T10:35:00Z"), "Low Water", "Mara Quill", "Night Ferry"),
                Scrobble(at("2025-09-02T09:05:00Z"), "Yes, No\nMaybe", "Mara Quill", null),
            ),
            read(text),
        )
    }

    @Test
    fun readsJsonPages() {
        fun track(name: String, date: String) = """{"artist":{"mbid":"","#text":"Mara Quill"},"streamable":"0",
            "image":[{"size":"small","#text":"https://x/y.png"}],"mbid":"","album":{"mbid":"","#text":"Night Ferry"},
            "name":"$name","url":"https://x"$date}"""
        val date = ""","date":{"uts":"1766572500","#text":"24 Dec 2025, 10:35"}"""
        val text = """[{"track":[${track("Cast Off", ""","@attr":{"nowplaying":"true"}""")},${track("Low Water", date)}],
            "@attr":{"user":"me","page":"1"}},{"track":[${track("Harbour Lights", date)}]}]"""
        assertEquals(listOf("Low Water", "Harbour Lights"), read(text)!!.map { it.title })
        assertEquals(Scrobble(at("2025-12-24T10:35:00Z"), "Low Water", "Mara Quill", "Night Ferry"), read(text)!!.first())
    }

    @Test
    fun recognisesOtherFiles() {
        for (text in listOf("", "hello", "[1, 2", "{\"crate backup\": 1}", "a,b,c,d\n1,2,3,x", "#EXTM3U\n/Music/a.mp3")) assertNull(text, read(text))
    }

    private fun song(title: String, artist: String, album: String? = null, albumArtist: String? = null) =
        Song("/m/$artist/$album/$title.mp3", 1, 1, title, artist, album, albumArtist)

    @Test
    fun findsSongsThatAreWrittenALittleDifferently() {
        val ferry = song("Cast Off (feat. Ossia)", "Mara Quill", "Night Ferry")
        val single = song("Cast Off", "Mara Quill", "Cast Off")
        val live = song("Cast Off (Live)", "Mara Quill", "Night Ferry")
        val joga = song("Jóga - 2015 Remaster", "Björk")
        val both = song("Low Water", "Ossia & Mara Quill", "Tides", albumArtist = "Mara Quill")
        val finder = SongFinder(listOf(ferry, single, live, joga, both))
        assertEquals(ferry, finder.find("Cast Off", "Mara Quill", "Night Ferry"))
        assertEquals(single, finder.find("cast off", "Mara Quill, Ossia", "Cast Off"))
        assertEquals(live, finder.find("Cast Off (Live)", "Mara Quill", null))
        assertEquals(joga, finder.find("Joga", "Bjork", null))
        assertEquals(both, finder.find("Low Water", "Mara Quill", null))
        assertNull(finder.find("Cast Off", "Someone Else", "Night Ferry"))
        assertNull(finder.find("Cast", "Mara Quill", "Night Ferry"))
    }

    @Test
    fun whatComesAfterAGuestStillCounts() {
        val names = Names()
        assertEquals("low water", names.title("Low Water (feat. Ossia)"))
        assertEquals("low water", names.title("Low Water ft. Ossia & Mara"))
        assertEquals("low water remix", names.title("Low Water (Feat. Ossia) - Remix"))
        assertEquals("low water remix", names.title("Low Water feat. Ossia - Remix"))
        assertEquals("low water v2", names.title("Low Water [feat. Ossia] [v2]"))
        assertEquals("low water v3", names.title("Low Water feat. Ossia [v3]"))
        assertEquals("low water", names.title("Low Water (feat. Ossia) - 2011 Remaster"))
    }
}
