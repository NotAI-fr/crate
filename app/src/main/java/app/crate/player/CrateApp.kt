package app.crate.player

import android.app.Application
import android.content.Intent
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Environment
import androidx.annotation.OptIn
import androidx.core.content.FileProvider
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import app.crate.player.equaliser.Equaliser
import app.crate.player.equaliser.EqualiserProcessor
import app.crate.player.equaliser.Outputs
import app.crate.player.history.History
import app.crate.player.history.Listening
import app.crate.player.history.PlayDatabase
import app.crate.player.history.tasteOf
import app.crate.player.library.ArtistPictures
import app.crate.player.library.Covers
import app.crate.player.library.Library
import app.crate.player.library.PlaylistDatabase
import app.crate.player.library.PlaylistFiles
import app.crate.player.library.Playlists
import app.crate.player.library.ScanState
import app.crate.player.library.SongDatabase
import app.crate.player.library.TagLibReader
import app.crate.player.playback.Comparison
import app.crate.player.playback.Ear
import app.crate.player.playback.PlayQueue
import app.crate.player.playback.PlaybackService
import app.crate.player.playback.Sound
import app.crate.player.playback.Tail
import app.crate.player.playback.announceToEqualisers
import app.crate.player.playback.volumeFrom
import app.crate.player.radio.Radio
import app.crate.player.radio.SoundDatabase
import app.crate.player.radio.SoundJob
import app.crate.player.radio.STYLED_BY
import app.crate.player.radio.Sounds
import app.crate.player.radio.StyleReader
import app.crate.player.radio.autoplay
import app.crate.player.settings.Settings
import app.crate.player.updates.RealWeb
import app.crate.player.updates.Updates
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val bluetooth = setOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER)

/** Holds the parts that live as long as the app: the library, the covers and the queue. */
class CrateApp : Application() {
    val scope: CoroutineScope = MainScope()

    lateinit var covers: Covers
        private set
    lateinit var library: Library
        private set
    lateinit var artistPictures: ArtistPictures
        private set
    lateinit var playlists: Playlists
        private set
    lateinit var playlistFiles: PlaylistFiles
        private set
    lateinit var history: History
        private set
    lateinit var sounds: Sounds
        private set
    lateinit var radio: Radio
        private set
    lateinit var queue: PlayQueue
        private set
    lateinit var settings: Settings
        private set
    lateinit var equaliser: Equaliser
        private set
    lateinit var updates: Updates
        private set

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        val saved = getSharedPreferences("settings", MODE_PRIVATE)
        settings = Settings(saved)
        updates = Updates(
            scope = scope,
            settings = settings,
            // Apart from the settings, because it has no place in a backup.
            saved = getSharedPreferences("updates", MODE_PRIVATE),
            folder = File(cacheDir, "updates"),
            installed = BuildConfig.VERSION_NAME,
            web = RealWeb,
            installer = ::install,
            readChangelog = { assets.open("changelog.md").bufferedReader().use { it.readText() } },
        )
        covers = Covers(File(filesDir, "covers"), if (resources.configuration.smallestScreenWidthDp >= 600) 1200 else 720)
        library = Library(
            scope = scope,
            dao = SongDatabase.open(this).songs(),
            covers = covers,
            settings = saved,
            hasAccess = Environment::isExternalStorageManager,
        )
        artistPictures = ArtistPictures(scope, library, covers, getSharedPreferences("artists", MODE_PRIVATE))
        val playlistDao = PlaylistDatabase.open(this).playlists()
        playlists = Playlists(
            scope = scope,
            dao = playlistDao,
            songs = library.songs,
            complete = library.scan.map { it == ScanState.Idle },
            ignored = library.ignored,
        )
        playlistFiles = PlaylistFiles(
            scope = scope,
            playlists = playlists,
            dao = playlistDao,
            songs = library.songs,
            complete = library.scan.map { it == ScanState.Idle },
            roots = library.roots,
            ignored = library.ignored,
            settings = saved,
            hasAccess = Environment::isExternalStorageManager,
        )
        val music = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        val outputs = Outputs(this, scope)
        equaliser = Equaliser(scope, settings, outputs.current, outputs::choose)
        val boost = { volumeFrom(settings.behaviour.value.volume).coerceAtLeast(1f) }
        val ear = Ear()
        val player = ExoPlayer.Builder(this, ear.renderers(this, EqualiserProcessor(equaliser::curve, boost)))
            .setAudioAttributes(music, /* handleAudioFocus = */ true)
            // Only to hear about changes of the volume.
            .setDeviceVolumeControlEnabled(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        history = History(scope, PlayDatabase.open(this).plays())
        val taste = tasteOf(scope, history, library.songs, playlists.liked)
        queue = PlayQueue(
            player = player,
            scope = scope,
            file = File(filesDir, "queue.json"),
            onStarted = { PlaybackService.start(this) },
            onStopped = PlaybackService::stop,
            known = taste::value,
        )
        announceToEqualisers(this, scope, player, queue.state)
        val styles = Sounds(
            scope, SoundDatabase.open(this, "styles.db").sounds(), library.songs, StyleReader { assets.open("style.bin") }, madeBy = STYLED_BY,
        )
        sounds = Sounds(scope, SoundDatabase.open(this).sounds(), library.songs, styles = styles)
        radio = Radio(sounds, library.songs, taste::value)
        autoplay(
            scope,
            queue,
            on = settings.behaviour.map { it.autoplay },
            ready = sounds.progress.map { it?.isEnough == true },
            after = radio::after,
        )
        scope.launch {
            combine(
                combine(sounds.progress.filterNotNull(), styles.progress.filterNotNull()) { _, _ -> sounds.isUnfinished() },
                settings.behaviour.map { it.analyse },
                ::Pair,
            ).distinctUntilChanged().collect { (needed, whenever) -> SoundJob.plan(this@CrateApp, needed, whenever) }
        }
        val listening = Listening(player, history)
        val sound = Sound(
            player = player,
            scope = scope,
            volumeOf = { song, loudness -> withContext(Dispatchers.IO) { volumeFrom(TagLibReader.tags(File(song.path)), loudness) } },
            mayBlend = { queue.isIntact },
            // Leaves asking for the right to play to the first one, or they would take it from each other.
            newTail = {
                val tailEar = Ear()
                val tail = ExoPlayer.Builder(this, tailEar.renderers(this, EqualiserProcessor(equaliser::curve, boost)))
                    .setAudioAttributes(music, /* handleAudioFocus = */ false)
                    .build()
                // One and the same sound to an equaliser, or the end of a song would be heard without it.
                tail.audioSessionId = player.audioSessionId
                Tail(tail, Comparison(player, ear, tail, tailEar)::lead)
            },
        )
        scope.launch {
            settings.behaviour.collect {
                player.setHandleAudioBecomingNoisy(it.pauseOnDisconnect)
                queue.pauseAtZeroVolume = it.pauseAtZeroVolume
                queue.resumeOnReconnect = it.resumeOnReconnect
                sound.loudness = it.loudness
                // A player can't go above 1. The rest happens in the sound itself.
                sound.own = volumeFrom(it.volume).coerceAtMost(1f)
                sound.crossfadeMs = it.crossfadeSeconds * 1000L
                listening.on = it.keepHistory
            }
        }
        getSystemService(AudioManager::class.java).registerAudioDeviceCallback(
            object : AudioDeviceCallback() {
                override fun onAudioDevicesAdded(added: Array<AudioDeviceInfo>) {
                    if (added.any { it.isSink && it.type in bluetooth }) queue.reconnected()
                }
            },
            null,
        )
        // Songs whose folder was ignored stay in the queue until they have had their turn.
        scope.launch {
            queue.restore(library.known.filterNotNull().first())
            library.known.filterNotNull().collect(queue::follow)
        }
        val onScreen = MutableStateFlow(false)
        scope.launch {
            combine(onScreen, queue.state.map { it?.playing == true }) { isOpen, isPlaying -> isOpen || isPlaying }
                .distinctUntilChanged().collect(library::follow)
        }
        scope.launch { playlistFiles.folder.collect(library::watchPlaylistsIn) }
        scope.launch { library.playlistFileChanges.collect { playlistFiles.refresh() } }

        ProcessLifecycleOwner.get().lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) {
                    // When music was already playing. Otherwise opening Crate starts a look by itself.
                    if (library.isFollowing) library.rescan()
                    playlistFiles.refresh()
                    onScreen.value = true
                }

                override fun onStop(owner: LifecycleOwner) {
                    onScreen.value = false
                    queue.save()
                }
            },
        )
    }

    /** Android takes over from here: it checks the file, asks the user and says what is wrong. */
    private fun install(file: File) {
        val address = FileProvider.getUriForFile(this, "$packageName.updates", file)
        startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(address, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
