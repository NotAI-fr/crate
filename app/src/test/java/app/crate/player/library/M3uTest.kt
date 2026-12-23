package app.crate.player.library

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class M3uTest {
    private val home = "/storage/emulated/0"
    private val folder = "$home/Playlists"
    private val cast = song("$home/Music/Mara Quill/Night Ferry/Cast Off.flac", "Cast Off")
    private val low = song("$home/Music/Mara Quill/Night Ferry/Low Water.flac", "Low Water")
    private val finder = finderFor(cast, low)

    private fun song(path: String, title: String) = Song(path, 1, 1, title, "Mara Quill", "Night Ferry", durationMs = 200_000)

    private fun finderFor(vararg songs: Song, ignored: List<String> = emptyList()) =
        SongFinder(songs.associateBy { it.path }, listOf("$home/Music"), ignored)

    private fun locate(lines: String, finder: SongFinder = this.finder) = finder.locate(M3u.parse(lines)!!.entries.single(), folder)

    @Test
    fun songsAreFoundHoweverTheirPathIsWritten() {
        for (line in listOf(
            "../Music/Mara Quill/Night Ferry/Cast Off.flac",
            cast.path,
            "Mara Quill/Night Ferry/Cast Off.flac",
            "/home/me/Music/Mara Quill/Night Ferry/Cast Off.flac",
            "C:\\Users\\me\\Music\\Mara Quill\\Night Ferry\\Cast Off.flac",
            "..\\Music\\Mara Quill\\Night Ferry\\Cast Off.flac",
            "file:///home/me/Music/Mara%20Quill/Night%20Ferry/Cast%20Off.flac",
            "#EXTINF:201,Mara Quill - Cast Off\nold/place.mp3",
        )) assertEquals(line, cast.path, locate(line))
    }

    @Test
    fun aSongThatIsNotThereIsNotTakenForAnother() {
        val other = song("$home/Music/B/Other/Disc 1/01.flac", "Other")
        val finder = finderFor(cast, other)
        assertEquals("/home/me/A/Album/Disc 1/01.flac", locate("/home/me/A/Album/Disc 1/01.flac", finder))
        assertEquals("$home/A/x.flac", locate("#EXTINF:300,Mara Quill - Cast Off\n../A/x.flac", finder))
        assertEquals("http://radio.example/stream", locate("http://radio.example/stream", finder))
        // In an ignored folder, even though there is a copy elsewhere.
        val hidden = "$home/Music/Old/Cast Off.flac"
        assertEquals(hidden, locate("#EXTINF:200,Mara Quill - Cast Off\n../Music/Old/Cast Off.flac", finderFor(cast, ignored = listOf("$home/Music/Old"))))
    }

    @Test
    fun whatIsNotUnderstoodIsKept() {
        for (text in listOf(
            "#EXTM3U\n#EXTENC:UTF-8\n#PLAYLIST:Gym\n\n#EXTINF:200,A\n#EXTVLCOPT:x\na.mp3\nb.mp3\n\n# the end\n",
            "\uFEFF#EXTM3U\r\na.mp3\r\n",
            "a.mp3\r\n#note\nb.mp3\n",
            "a.mp3\n",
            "#EXTM3U\n",
        )) {
            val m3u = M3u.parse(text)!!
            val paths = m3u.entries.map { it.path }
            assertEquals(text, m3u.with(paths.distinct(), paths) { null }.toString())
        }
        assertNull(M3u.parse("#EXTM3U\n#EXT-X-VERSION:3\npart.ts\n"))
    }

    @Test
    fun songsKeepTheirLinesWhenTheOrderChanges() {
        val m3u = M3u.parse("#EXTM3U\n#EXTINF:1,A\na\n#mine\nb\na\nc\n")!!
        val paths = m3u.entries.map { it.path }
        fun with(vararg wanted: String) = m3u.with(wanted.toList(), paths) { M3uEntry(listOf("#new"), it) }.toString()
        assertEquals("#EXTM3U\n#EXTINF:1,A\na\n#mine\nb\na\nc\n#new\nd\n", with("a", "b", "c", "d"))
        // The second "a" still follows b.
        assertEquals("#EXTM3U\nc\n#mine\nb\na\n#EXTINF:1,A\na\n", with("c", "b", "a"))
        assertEquals("#EXTM3U\n#mine\nb\nc\n", with("b", "c"))
    }

    @Test
    fun newLinesLookLikeTheOthers() {
        fun written(line: String): String {
            val m3u = M3u.parse(line)!!
            return m3u.style(m3u.entries.map { finder.locate(it, folder) }, folder) { finder[it] != null }!!.write(low.path, folder)
        }
        val low = "Mara Quill/Night Ferry/Low Water.flac"
        assertEquals("../Music/$low", written("../Music/Mara Quill/Night Ferry/Cast Off.flac"))
        assertEquals(low, written("Mara Quill/Night Ferry/Cast Off.flac"))
        assertEquals("/home/me/Music/$low", written("/home/me/Music/Mara Quill/Night Ferry/Cast Off.flac"))
        assertEquals("$home/Music/$low", written(cast.path))
        assertEquals("D:\\Music\\${low.replace('/', '\\')}", written("D:\\Music\\Mara Quill\\Night Ferry\\Cast Off.flac"))
        assertEquals("./#1.mp3", PathStyle.Relative.write("$folder/#1.mp3", folder))
        assertEquals("/storage/12-34/a.mp3", PathStyle.Relative.write("/storage/12-34/a.mp3", folder))
    }

    @Test
    fun lettersFromOldProgramsSurvive() {
        val old = "Beyoncé – Déjà Vu.mp3".toByteArray(charset("windows-1252"))
        val read = FileText.decode(old)!!
        assertEquals("Beyoncé – Déjà Vu.mp3", read.text)
        assertArrayEquals(old, read.encode(read.text))
        assertEquals("椎名林檎", String(read.encode("椎名林檎")))
        assertNull(FileText.decode(byteArrayOf(1, 0, 2)))
    }

    @Test
    fun namesThatCannotBeFileNamesAreKeptInside() {
        assertEquals("AC_DC_ best_", fileNameFor("AC/DC: best?"))
        val m3u = M3u.Empty.named("AC/DC", "AC_DC.m3u8")
        assertEquals("AC/DC", m3u.nameIn("AC_DC.m3u8"))
        assertEquals("Rock", m3u.nameIn("Rock.m3u8"))
        assertEquals("#EXTM3U\n", m3u.named("Rock", "Rock.m3u8").toString())
    }
}
