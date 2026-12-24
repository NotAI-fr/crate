package app.crate.player.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.robolectric.Shadows.shadowOf

class HistoryTest : ScreenTest() {
    private fun waitFor(text: String) = screen.waitUntil(10_000) {
        screen.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun tap(text: String) {
        waitFor(text)
        screen.onNodeWithText(text).performScrollTo().performClick()
        screen.waitForIdle()
    }

    private fun import(text: String) {
        tap("Import from Last.fm")
        val file = Uri.parse("content://somewhere/recenttracks-me.csv")
        shadowOf(context.contentResolver).registerInputStream(file, text.byteInputStream())
        val asked = shadowOf(activity).nextStartedActivityForResult
        screen.runOnUiThread { shadowOf(activity).receiveResult(asked.intent, Activity.RESULT_OK, Intent().setData(file)) }
        screen.waitForIdle()
    }

    @Test
    fun lastFmHistoryCanBeImportedAndCleared() {
        button("Settings").performClick()
        screen.onNodeWithText("Music & backup").performScrollTo().performClick()
        screen.waitForIdle()
        screen.onNodeWithText("Clear listening history").performScrollTo()
        save("history-settings")
        import("hello")
        waitFor("That isn't a Last.fm export that Crate can read")
        val file = "uts,utc_time,artist,album,track\n1766572500,,Mara Quill,Night Ferry,Cast Off\n" +
            "1766572800,,Mara Quill,Night Ferry,Low Water\n1766573100,,Ossia,Tides,Undertow\n"
        import(file)
        waitFor("Imported your Last.fm history")
        waitFor("2 of the 3 plays in the file are songs in your music folders")
        waitFor("Ossia - Undertow")
        save("history-imported")
        // The message about the first file may still be there, and can be sent away too.
        screen.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss) and hasContentDescription("Drag handle", substring = true)).performSemanticsAction(SemanticsActions.Dismiss)
        waitFor("3 plays in it")
        screen.waitUntil(5000) { screen.onAllNodes(hasText("Ossia - Undertow")).fetchSemanticsNodes().isEmpty() }
        import(file)
        waitFor("Those plays are already in your history")

        tap("Clear listening history")
        waitFor("Clear your listening history?")
        save("history-clear")
        screen.onNodeWithText("Clear").performClick()
        waitFor("Nothing in it yet")
        assertEquals(0, runBlocking { history.all() }.size)
        tap("Remember what I play")
        assertFalse(settings.behaviour.value.keepHistory)
    }
}
