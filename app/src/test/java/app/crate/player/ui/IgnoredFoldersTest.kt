package app.crate.player.ui

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.crate.player.library.Song
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IgnoredFoldersTest : ScreenTest() {
    override fun moreSongs(music: File) = listOf("Demos", "Voice notes").map { folder ->
        val file = File(music, "$folder/Take of $folder.flac").apply {
            parentFile!!.mkdirs()
            writeText("x")
        }
        Song(file.path, file.length(), file.lastModified(), file.nameWithoutExtension, durationMs = 60_000)
    }

    private fun shows(text: String, part: Boolean = false) = screen.onAllNodes(hasText(text, substring = part)).fetchSemanticsNodes().isNotEmpty()

    private fun up() {
        button("Back").performClick()
        screen.waitForIdle()
    }

    private fun waitFor(text: String) = screen.waitUntil(10_000) { shows(text) }

    private fun tap(text: String) {
        waitFor(text)
        val target = screen.onNodeWithText(text)
        if (!runCatching { target.assertIsDisplayed() }.isSuccess) target.performScrollTo()
        target.performClick()
        screen.waitForIdle()
    }

    private fun tab(name: String) {
        screen.onNode(hasText(name) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).performClick()
        screen.waitForIdle()
    }

    @Test
    fun aFolderCanBeIgnoredAndUsedAgain() {
        button("Settings").performClick()
        tap("Music & backup")
        save("ignored-none")

        tap("Ignore a folder")
        waitFor("Demos")
        // The music folder itself isn't something to ignore.
        assertTrue(!shows("Ignore this folder"))
        save("ignored-picker")
        tap("Demos")
        save("ignored-picked")
        tap("Ignore this folder")
        val demos = library.ignored.value.single()
        assertEquals("Demos", File(demos).name)
        waitFor("Ignored folders")
        save("ignored-one")

        // Not offered again.
        tap("Ignore a folder")
        waitFor("Voice notes")
        assertTrue(!shows("Demos"))
        tap("Cancel")

        up()
        assertTrue(shows("1 folder, 1 ignored", part = true))
        up()
        tab("Folders")
        waitFor("Voice notes")
        screen.waitUntil(10_000) { !shows("Demos") }

        tab("Home")
        button("Settings").performClick()
        tap("Music & backup")
        button("Stop ignoring $demos").performScrollTo().performClick()
        up()
        assertTrue(!shows("ignored", part = true))
        up()
        tab("Folders")
        waitFor("Demos")
    }
}
