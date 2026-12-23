package app.crate.player.ui

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArrangementTest {
    @Test
    fun onlyBiggerWindowsChangeAnything() {
        for ((width, height) in listOf(320 to 480, 360 to 820, 411 to 914, 480 to 1000, 360 to 400)) {
            assertEquals(Arrangement(), arrange(width.dp, height.dp, playing = true))
        }
        assertTrue(arrange(820.dp, 360.dp, true).run { sideTabs && playerWidth == null && columns == 2 })
        assertEquals(3, arrange(1280.dp, 800.dp, playing = false).columns)
        assertEquals(2, arrange(1280.dp, 800.dp, playing = true).columns)
    }
}
