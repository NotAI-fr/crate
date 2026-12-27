package app.crate.player.ui

import android.content.Context
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The first start after Crate was updated. */
class WhatsNewTest : ScreenTest() {
    override val version = "1.0"

    init {
        // An earlier version has looked for this one.
        context.getSharedPreferences("updates", Context.MODE_PRIVATE).edit().putLong("checked", 1).commit()
    }

    private fun shows(text: String) = screen.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()

    private fun tap(text: String) {
        screen.onNode(hasText(text) and hasClickAction()).performClick()
        screen.waitForIdle()
    }

    private fun scrollTo(text: String) {
        screen.onNode(hasText(text) and hasClickAction()).performScrollTo()
        screen.waitForIdle()
    }

    @Test
    fun readFromHomeAndThenGone() {
        assertTrue(shows("Crate is now 1.0"))
        save("new-home")
        tap("What's new")
        assertTrue(shows("What's new in 1.0") && !shows("The first version to share."))
        save("new-sheet")
        scrollTo("Older versions")
        tap("Older versions")
        assertTrue(shows("What's new in 1.0") && !shows("Older versions"))
        save("new-older")
    }

    @Test
    fun closedOnHomeAndStillInSettings() {
        tap("Close")
        assertFalse(shows("Crate is now 1.0"))
        assertNull(updates.state.value.arrived)
        button("Settings").performClick()
        screen.waitForIdle()
        scrollTo("Music & backup")
        tap("Music & backup")
        scrollTo("What's new")
        save("new-settings")
        scrollTo("Check now")
        save("new-test-versions")
        scrollTo("What's new")
        tap("What's new")
        assertTrue(shows("What's new in 1.0"))
    }
}
