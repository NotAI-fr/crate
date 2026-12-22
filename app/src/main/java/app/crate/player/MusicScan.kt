package app.crate.player

import java.io.File

private val songTypes = setOf("mp3", "flac", "opus", "ogg", "oga", "m4a", "aac", "wav")

data class FolderCount(val path: String, val songs: Int)

data class ScanResult(
    val songsByType: Map<String, Int>,
    val lyricsFiles: Int,
    val songsWithLyrics: Int,
    val folders: List<FolderCount>,
    val millis: Long,
) {
    val songs: Int get() = songsByType.values.sum()
}

/** Counts songs and .lrc files under [roots]. Only looks at names, never changes anything. */
fun scanForMusic(roots: List<File>): ScanResult {
    val start = System.nanoTime()
    val songsByType = mutableMapOf<String, Int>()
    val folders = mutableListOf<FolderCount>()
    var lyricsFiles = 0
    var songsWithLyrics = 0

    for (root in roots) {
        root.walkTopDown()
            .onEnter { it == root || !isIgnored(it, root) }
            .filter { it.isDirectory }
            .forEach { folder ->
                // Names starting with a dot include Syncthing's temporary files.
                val files = folder.listFiles().orEmpty().filter { it.isFile && !it.name.startsWith(".") }
                val songs = files.filter { it.extension.lowercase() in songTypes }
                val lyrics = files.filter { it.extension.lowercase() == "lrc" }
                    .mapTo(mutableSetOf()) { it.nameWithoutExtension }
                songs.forEach { songsByType.merge(it.extension.uppercase(), 1, Int::plus) }
                lyricsFiles += lyrics.size
                songsWithLyrics += songs.count { it.nameWithoutExtension in lyrics }
                if (songs.isNotEmpty()) folders += FolderCount(folder.path, songs.size)
            }
    }
    return ScanResult(
        songsByType = songsByType.toSortedMap(),
        lyricsFiles = lyricsFiles,
        songsWithLyrics = songsWithLyrics,
        folders = folders.sortedByDescending { it.songs },
        millis = (System.nanoTime() - start) / 1_000_000,
    )
}

/** Skips hidden folders (including Syncthing's .stfolder and .stversions) and other apps' data. */
private fun isIgnored(folder: File, root: File): Boolean =
    folder.name.startsWith(".") || (folder.name == "Android" && folder.parentFile == root)
