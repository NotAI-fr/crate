package app.crate.player.ui

import android.content.Intent
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.crate.player.R
import app.crate.player.library.Covers
import app.crate.player.library.Folder
import app.crate.player.library.FolderSort
import app.crate.player.library.Library
import app.crate.player.library.Song
import app.crate.player.library.buildFolders
import app.crate.player.playback.PlayQueue
import app.crate.player.playback.QueueEntry
import app.crate.player.playback.QueueState
import app.crate.player.playback.Undo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class Tab(val label: String, @DrawableRes val icon: Int, @DrawableRes val selectedIcon: Int) {
    Folders("Folders", R.drawable.ic_folder, R.drawable.ic_folder_filled),
    Queue("Queue", R.drawable.ic_queue, R.drawable.ic_queue),
}

@Composable
fun CrateScreen(library: Library, queue: PlayQueue, covers: Covers) {
    var allowed by remember { mutableStateOf(Environment.isExternalStorageManager()) }
    LifecycleResumeEffect(Unit) {
        val now = Environment.isExternalStorageManager()
        if (now && !allowed) library.rescan()
        allowed = now
        onPauseOrDispose {}
    }
    val roots by library.roots.collectAsState()

    CompositionLocalProvider(LocalCovers provides remember(covers) { CoverLoader(covers) }) {
        Surface(Modifier.fillMaxSize()) {
            when {
                !allowed -> AskForAccess()
                roots.isEmpty() -> FolderPicker(onPick = library::addRoot, onCancel = null)
                else -> Main(library, queue)
            }
        }
    }
}

@Composable
private fun AskForAccess() {
    val context = LocalContext.current
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Welcome to Crate", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
        Text(
            "To play your music and read the lyrics files next to it, Crate needs access to files on this " +
                "phone. You choose the folders next, and Crate only looks inside those. It has no internet access.",
        )
        Button({
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, "package:${context.packageName}".toUri()),
            )
        }) { Text("Allow access") }
    }
}

@Composable
private fun Main(library: Library, queue: PlayQueue) {
    val songs by library.songs.collectAsState()
    val roots by library.roots.collectAsState()
    val scan by library.scan.collectAsState()
    val queueState by queue.state.collectAsState()

    var tab by rememberSaveable { mutableStateOf(Tab.Folders) }
    var openFolder by rememberSaveable { mutableStateOf<String?>(null) }
    var sort by rememberSaveable { mutableStateOf(FolderSort.Name) }
    var showMusicFolders by rememberSaveable { mutableStateOf(false) }
    var showPicker by rememberSaveable { mutableStateOf(false) }

    val top by produceState<Folder?>(null, songs, roots, sort) {
        val known = songs ?: return@produceState
        value = withContext(Dispatchers.Default) { buildFolders(roots, known.values.toList(), sort) }
    }

    val snackbars = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val announce: Announce = remember(snackbars) {
        { message, undo ->
            snackbars.currentSnackbarData?.dismiss()
            scope.launch {
                val label = if (undo != null) "Undo" else null
                val result = snackbars.showSnackbar(message, label, duration = SnackbarDuration.Short)
                if (result == SnackbarResult.ActionPerformed) undo?.invoke()
            }
        }
    }
    LaunchedEffect(queue) {
        queue.unplayable.collect { announce("Skipped ${it.title}, it can't be played", null) }
    }

    if (showPicker) {
        return FolderPicker(
            onPick = {
                library.addRoot(it)
                showPicker = false
            },
            onCancel = { showPicker = false },
        )
    }
    if (showMusicFolders) {
        return MusicFoldersScreen(
            roots = roots,
            songCount = songs?.size ?: 0,
            scan = scan,
            onAdd = { showPicker = true },
            onRemove = library::removeRoot,
            onRescan = library::rescan,
            onClose = { showMusicFolders = false },
        )
    }

    // Both are back within moments of opening the app.
    val folders = top ?: return
    val playback = queueState ?: return
    val actions = remember(queue, announce) { QueueActions(queue, announce) }

    val player = rememberPlayerSheet()
    val current = playback.current
    var showLyrics by rememberSaveable { mutableStateOf(false) }
    // The tab to return to when the queue was opened from now playing.
    var queueCameFrom by rememberSaveable { mutableStateOf<Tab?>(null) }
    LaunchedEffect(current == null) { if (current == null) player.close() }

    fun openPlayer() {
        showLyrics = false
        player.open()
    }

    fun openQueue() {
        if (queueCameFrom == null || tab != Tab.Queue) queueCameFrom = tab
        tab = Tab.Queue
        player.leaveUpwards()
    }

    fun switchTo(chosen: Tab) {
        queueCameFrom = null
        tab = chosen
    }

    // While now playing is being pushed up, the queue already shows below it.
    val shownTab = if (player.leavingUpwards) Tab.Queue else tab

    Box(Modifier.fillMaxSize().onSizeChanged { player.height = it.height.toFloat() }) {
        Column(Modifier.fillMaxSize().then(if (player.covers) Modifier.hidden() else Modifier)) {
            Box(Modifier.weight(1f)) {
                // Remembers how far each folder was scrolled.
                val screens = rememberSaveableStateHolder()
                when (shownTab) {
                    Tab.Folders -> {
                        val trail = remember(folders, openFolder) { trailTo(folders, openFolder) }
                        BackHandler(enabled = trail.size > 1) { openFolder = trail[trail.size - 2].path }
                        screens.SaveableStateProvider(trail.last().path ?: "top") {
                            FoldersScreen(
                                trail = trail,
                                playingPath = current?.song?.path,
                                sort = sort,
                                scan = scan,
                                actions = actions,
                                onOpen = { openFolder = it.path },
                                onSort = { sort = it },
                                onSettings = { showMusicFolders = true },
                            )
                        }
                    }
                    Tab.Queue -> {
                        BackHandler {
                            val before = queueCameFrom
                            switchTo(before ?: Tab.Folders)
                            if (before != null && current != null) player.open()
                        }
                        screens.SaveableStateProvider("queue") { QueueScreen(playback, queue, announce, ::openPlayer) }
                    }
                }
                // Kept clear of the queue's buttons, so Clear can be undone without covering them.
                val above = if (shownTab == Tab.Queue) QueueButtonsHeight else 0.dp
                if (!player.covers) {
                    SnackbarHost(snackbars, Modifier.align(Alignment.BottomCenter).padding(bottom = above))
                }
            }
            Column(Modifier.background(MaterialTheme.colorScheme.bar).navigationBarsPadding()) {
                if (shownTab != Tab.Queue && current != null) MiniPlayer(playback, current, queue, player, ::openPlayer)
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    Tab.entries.forEach { TabButton(it, it == shownTab) { switchTo(it) } }
                }
            }
        }

        if (current != null && player.visible) {
            NowPlayingScreen(
                state = playback,
                current = current,
                queue = queue,
                showLyrics = showLyrics,
                onShowLyrics = { showLyrics = it },
                onOpenQueue = ::openQueue,
                onOpenFolder = {
                    switchTo(Tab.Folders)
                    openFolder = it
                    player.close()
                },
                modifier = Modifier.sheet(player, onPushedUp = ::openQueue),
            )
            BackHandler(enabled = player.isOpen) { if (showLyrics) showLyrics = false else player.close() }
            if (player.covers) SnackbarHost(snackbars, Modifier.align(Alignment.TopCenter).statusBarsPadding())
        }
    }
}

/** Not drawn and not read out, but it keeps its place. */
private fun Modifier.hidden() = drawWithContent {}.clearAndSetSemantics {}

/** The way down to [path]. When that folder has gone, the nearest one above it that is still there. */
fun trailTo(top: Folder, path: String?): List<Folder> {
    var target = path
    while (!target.isNullOrEmpty()) {
        top.pathTo(target)?.let { return it }
        target = target.substringBeforeLast('/', "")
    }
    return listOf(top)
}

/** Changes the queue and says so, with a way back. */
private class QueueActions(private val queue: PlayQueue, private val announce: Announce) : SongActions {
    override fun play(songs: List<Song>, startAt: Int) = replace("Playing ${songs(songs.size)}") { queue.play(songs, startAt) }

    override fun shuffle(songs: List<Song>) = replace("Shuffling ${songs(songs.size)}") { queue.shuffle(songs) }

    /** Only worth a message when there was a queue to lose. */
    private fun replace(message: String, change: () -> Undo) {
        val hadQueue = queue.state.value?.entries?.isNotEmpty() == true
        val undo = change()
        if (hadQueue) announce(message, undo)
    }

    override fun add(songs: List<Song>) = announce(
        if (songs.size == 1) "Added to the queue" else "Added ${songs(songs.size)} to the queue",
        queue.add(songs),
    )

    override fun playNext(songs: List<Song>) = announce("Playing next", queue.playNext(songs))
}

@Composable
private fun MiniPlayer(state: QueueState, current: QueueEntry, queue: PlayQueue, player: PlayerSheet, onOpen: () -> Unit) {
    val colours = MaterialTheme.colorScheme
    val position by playedPosition(queue, current.id, everyMs = 500)
    Row(
        Modifier
            .fillMaxWidth()
            .drawBehind {
                val played = if (current.song.durationMs > 0) position / current.song.durationMs.toFloat() else 0f
                drawRect(colours.primary, size = Size(size.width * played.coerceIn(0f, 1f), 2.dp.toPx()))
            }
            .clickable(onClickLabel = "Open now playing", onClick = onOpen)
            .pullsUp(player)
            .padding(end = 8.dp, top = 10.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SwipeThrough(state, current, queue, Modifier.weight(1f).clipToBounds()) { entry ->
            Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Cover(entry.song.cover, 44.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        entry.song.title,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    entry.song.artist?.let {
                        Text(
                            it,
                            color = colours.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        SymbolButton(
            if (state.playing) R.drawable.ic_pause else R.drawable.ic_play,
            if (state.playing) "Pause" else "Play",
            onClick = queue::togglePlaying,
        )
        SymbolButton(R.drawable.ic_skip_next, "Next song", onClick = queue::next)
    }
}

@Composable
private fun RowScope.TabButton(tab: Tab, selected: Boolean, onClick: () -> Unit) {
    val colours = MaterialTheme.colorScheme
    Column(
        Modifier.weight(1f).clip(CircleShape).clickable(role = Role.Tab, onClick = onClick).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .clip(CircleShape)
                .then(if (selected) Modifier.background(colours.primary) else Modifier)
                .padding(horizontal = 18.dp, vertical = 4.dp),
        ) {
            Symbol(
                if (selected) tab.selectedIcon else tab.icon,
                Modifier.size(24.dp),
                if (selected) colours.onPrimary else colours.onSurface,
            )
        }
        Text(tab.label, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.labelMedium)
    }
}
