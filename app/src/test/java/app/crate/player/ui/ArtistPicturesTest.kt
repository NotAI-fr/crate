package app.crate.player.ui

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.crate.player.library.Song
import java.io.ByteArrayOutputStream
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.robolectric.Shadows.shadowOf

/** Pictures for artists: from a hidden file, chosen by hand, and removed. */
class ArtistPicturesTest : ScreenTest() {
    override fun moreSongs(music: File): List<Song> = listOf(
        Triple("Lena Voss", "Aisle or Window", 2022), Triple("Ossia", "Understudy", 2020), Triple("Typeface", "Footnotes", 2018),
    ).map { (artist, album, year) ->
        val file = File(music, "$artist/$album/$album.mp3").apply { parentFile!!.mkdirs(); writeText("x") }
        if (artist == "Ossia") File(music, "$artist/.artist.jpg").writeBytes(portrait(Color.rgb(196, 120, 92), Color.rgb(52, 36, 60)))
        Song(file.path, file.length(), file.lastModified(), album, artist, album, year = year, track = 1, durationMs = 200_000, added = 1, cover = coverOf(album))
    }

    /** A made-up person in front of a wall. */
    private fun portrait(wall: Int, person: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(600, 800, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = person }
        Canvas(bitmap).apply {
            drawColor(wall)
            drawCircle(300f, 330f, 115f, paint)
            drawOval(80f, 480f, 520f, 1000f, paint)
        }
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
    }

    private fun tap(text: String) {
        screen.onNodeWithText(text).performClick()
        screen.waitForIdle()
    }

    private fun menuOf(artist: String) {
        button("More for $artist").performClick()
        screen.waitForIdle()
    }

    private fun pictureOf(artist: String) = artistPictures.keys.value[artist]

    @Test
    fun aHiddenFileIsUsedAndPicturesCanBeChosenAndRemoved() {
        screen.waitUntil(10_000) { pictureOf("ossia") != null }
        screen.onNode(hasText("Library") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).performClick()
        screen.waitForIdle()
        Thread.sleep(200)
        save("artist-pictures")

        menuOf("Lena Voss")
        screen.onAllNodesWithText("Remove picture").assertCountEquals(0)
        tap("Choose picture")
        val chosen = Uri.parse("content://somewhere/lena.jpg")
        shadowOf(context.contentResolver)
            .registerInputStream(chosen, portrait(Color.rgb(110, 150, 170), Color.rgb(240, 214, 180)).inputStream())
        val asked = shadowOf(activity).nextStartedActivityForResult
        screen.runOnUiThread { shadowOf(activity).receiveResult(asked.intent, Activity.RESULT_OK, Intent().setData(chosen)) }
        screen.waitUntil(5000) { screen.waitForIdle(); pictureOf("lena voss") != null }
        assertNotEquals(pictureOf("ossia"), pictureOf("lena voss"))

        tap("Lena Voss")
        Thread.sleep(200)
        save("artist-picture-page")
        menuOf("Lena Voss")
        Thread.sleep(200)
        save("artist-picture-menu")
        val before = pictureOf("lena voss")
        tap("Remove picture")
        assertNull(pictureOf("lena voss"))
        tap("Undo")
        assertEquals(before, pictureOf("lena voss"))
    }
}
