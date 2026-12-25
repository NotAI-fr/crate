package app.crate.player.updates

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChangelogTest {
    private val file = File("../CHANGELOG.md").readText()

    @Test
    fun theChangelogCanBeShown() {
        val versions = parseChangelog(file)
        assertEquals(file.lines().count { it.startsWith("## ") }, versions.size)
        assertEquals(file.lines().count { it.startsWith("- ") }, versions.sumOf { it.lines.size })
        for (version in versions) {
            assertTrue(version.version, version.headline.isNotEmpty() && version.date.isNotEmpty())
            assertTrue(version.version, version.lines.all { it.kind in setOf("New", "Better", "Fixed") })
        }
        versions.zipWithNext { newer, older -> assertTrue(newer.version, isNewer(newer.version, older.version)) }
    }

    @Test
    fun aReleaseIsReadTheSameWay() {
        val notes = parseNotes("1.0", "**Big one.**\r\n\r\n- **New:** From `.txt` files, see [here](https://example.com).\r\n\r\n**To install:** open it.\r\n")
        assertEquals(Changes("1.0", "", "Big one.", listOf(Change("New", "From .txt files, see here."))), notes)
        assertNull(parseNotes("0.15", "**New**\n- Something"))
        assertNull(parseNotes("0.15", "null"))
    }
}
