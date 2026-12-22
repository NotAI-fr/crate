package app.crate.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MusicScanTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun file(path: String) = File(temp.root, path).apply {
        parentFile!!.mkdirs()
        createNewFile()
    }

    @Test
    fun countsSongsAndMatchesLyricsInTheSameFolder() {
        listOf("Music/A/one.mp3", "Music/A/one.lrc", "Music/A/two.FLAC", "Music/B/two.lrc", "Music/B/cover.jpg")
            .forEach(::file)

        val result = scanForMusic(listOf(temp.root))

        assertEquals(mapOf("FLAC" to 1, "MP3" to 1), result.songsByType)
        assertEquals(2, result.lyricsFiles)
        assertEquals(1, result.songsWithLyrics)
        assertEquals(listOf(FolderCount(File(temp.root, "Music/A").path, 2)), result.folders)
    }

    @Test
    fun ignoresSyncthingLeftoversAndOtherAppsData() {
        listOf(
            "Music/.stversions/old.mp3",
            "Music/.syncthing.new.mp3.tmp",
            "Music/.syncthing.new.mp3",
            "Android/data/other.app/sound.ogg",
        ).forEach(::file)

        assertEquals(0, scanForMusic(listOf(temp.root)).songs)
    }
}
