package app.crate.player.library

import org.junit.Assert.assertEquals
import org.junit.Test

class FolderTest {
    private fun song(path: String, disc: Int? = null, track: Int? = null, modified: Long = 0, added: Long = 0) =
        Song(path, size = 1, modified = modified, title = path, disc = disc, track = track, durationMs = 1000, added = added)

    @Test
    fun numbersInNamesSortAsNumbers() {
        val names = listOf("Track 10", "track 2", "Track 1", "Track", "Track 02b")
        assertEquals(listOf("Track", "Track 1", "track 2", "Track 02b", "Track 10"), names.sortedWith(naturalOrder))
    }

    @Test
    fun songsFollowDiscThenTrackThenFileName() {
        val songs = listOf(
            song("/m/z 10.mp3"),
            song("/m/b.mp3", disc = 2, track = 1),
            song("/m/z 9.mp3"),
            song("/m/a.mp3", track = 2),
            song("/m/c.mp3", disc = 1, track = 1),
        )
        assertEquals(
            listOf("/m/c.mp3", "/m/a.mp3", "/m/z 9.mp3", "/m/z 10.mp3", "/m/b.mp3"),
            songs.sortedWith(albumOrder).map { it.path },
        )
    }

    @Test
    fun oneMusicFolderIsTheTopAndCountsEverythingBelowIt() {
        val top = buildFolders(
            listOf("/s/Music"),
            listOf(song("/s/Music/A/One/1.mp3"), song("/s/Music/A/One/2.mp3"), song("/s/Music/B/3.mp3"), song("/s/Music/4.mp3")),
        )
        assertEquals("Music", top.name)
        assertEquals(listOf("A", "B"), top.folders.map { it.name })
        assertEquals(4, top.songCount)
        assertEquals(4000, top.durationMs)
        assertEquals(listOf("1.mp3", "2.mp3", "3.mp3", "4.mp3"), top.allSongs.map { it.fileName })
        assertEquals(listOf("Music", "A", "One"), top.pathTo("/s/Music/A/One")!!.map { it.name })
        assertEquals(null, top.pathTo("/s/Music/A/Two"))
    }

    @Test
    fun severalMusicFoldersAreListedAtTheTop() {
        val top = buildFolders(listOf("/s/Music", "/card/Tunes"), listOf(song("/s/Music/1.mp3"), song("/card/Tunes/2.mp3")))
        assertEquals(listOf("Music", "Tunes"), top.folders.map { it.name })
        assertEquals(2, top.pathTo("/card/Tunes")!!.size)
    }

    @Test
    fun newestFirstPutsRecentlyChangedFoldersOnTop() {
        val top = buildFolders(
            listOf("/m"),
            listOf(song("/m/A/1.mp3", modified = 1), song("/m/B/2.mp3", modified = 5)),
            FolderSort.Newest,
        )
        assertEquals(listOf("B", "A"), top.folders.map { it.name })
    }

    @Test
    fun aChosenFolderInsideAnotherIsNotAddedTwice() {
        assertEquals(listOf("/m"), addRoot(listOf("/m"), "/m/A"))
        assertEquals(listOf("/x", "/m"), addRoot(listOf("/m/A", "/x"), "/m"))
        assertEquals(listOf("/m", "/m2"), addRoot(listOf("/m"), "/m2"))
    }

    @Test
    fun newestFoldersAreAlbumsInTheOrderTheyArrived() {
        val day = 24 * 60 * 60 * 1000L
        val top = buildFolders(
            listOf("/m"),
            listOf(
                song("/m/loose.mp3", added = 90 * day),
                song("/m/A/Old/1.mp3", added = 10 * day),
                // One more song doesn't make it a new folder.
                song("/m/A/Old/2.mp3", added = 80 * day),
                song("/m/A/New/1.mp3", added = 50 * day),
                song("/m/B/Box/CD 1/1.mp3", added = 60 * day),
                song("/m/B/Box/CD 2/1.mp3", added = 61 * day),
                // Copied on the same day, so their own dates decide.
                song("/m/C/One/1.mp3", added = 20 * day + 2, modified = 1),
                song("/m/C/Two/1.mp3", added = 20 * day + 1, modified = 2),
                song("/m/C/Unknown/1.mp3"),
            ),
        )
        assertEquals(listOf("Box", "New", "Two", "One", "Old"), newestFolders(top).map { it.name })
    }

    @Test
    fun theSharedFolderHoldsEverySong() {
        assertEquals("/m/A", sharedFolder(listOf(song("/m/A/One/1.mp3"), song("/m/A/One/2.mp3"), song("/m/A/Two/1.mp3"))))
        assertEquals("/m/A", sharedFolder(listOf(song("/m/A/1.mp3"))))
        assertEquals("/m", sharedFolder(listOf(song("/m/A/1.mp3"), song("/m/AB/1.mp3"))))
        assertEquals(null, sharedFolder(listOf(song("/m/1.mp3"), song("/card/1.mp3"))))
        assertEquals(null, sharedFolder(emptyList()))
    }
}
