package app.crate.player.updates

/** What is new in one version, as CHANGELOG.md and the page of a release on GitHub put it. */
data class Changes(
    val version: String,
    /** When it came out. */
    val date: String,
    /** The one sentence at the top. */
    val headline: String,
    val lines: List<Change>,
)

/** [kind] is New, Better or Fixed. */
data class Change(val kind: String, val text: String)

private val HEADING = Regex("""## (\d+(?:\.\d+)*)(?: \((.*)\))?""")
private val CHANGE = Regex("""[-*] \*\*(\w+):\*\* (.+)""")
private val LINK = Regex("""\[([^]]*)]\([^)]*\)""")

/** Every version in CHANGELOG.md, the newest first. */
fun parseChangelog(text: String): List<Changes> {
    val versions = mutableListOf<Pair<MatchResult, MutableList<String>>>()
    for (line in text.lines()) {
        val heading = HEADING.matchEntire(line.trim())
        if (heading != null) versions += heading to mutableListOf() else versions.lastOrNull()?.second?.add(line)
    }
    return versions.map { (heading, lines) -> changes(heading.groupValues[1], heading.groupValues[2], lines) }
}

/** What a release says about itself, or null when that isn't written like the changelog. */
fun parseNotes(version: String, text: String): Changes? = changes(version, "", text.lines()).takeIf { it.lines.isNotEmpty() }

private fun changes(version: String, date: String, text: List<String>): Changes {
    val lines = text.map(String::trim).filter(String::isNotEmpty)
    return Changes(
        version = version,
        date = date,
        headline = lines.firstOrNull()?.takeIf { it.startsWith("**") }?.let(::plain).orEmpty(),
        lines = lines.mapNotNull(CHANGE::matchEntire).map { Change(it.groupValues[1], plain(it.groupValues[2])) },
    )
}

private fun plain(text: String) = text.replace(LINK, "$1").replace("**", "").replace("`", "")
