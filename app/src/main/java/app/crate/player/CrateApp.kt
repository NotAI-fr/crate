package app.crate.player

import android.app.Application
import android.os.Environment
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import app.crate.player.library.Covers
import app.crate.player.library.Library
import app.crate.player.library.SongDatabase
import app.crate.player.playback.PlayQueue
import app.crate.player.playback.PlaybackService
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Holds the parts that live as long as the app: the library, the covers and the queue. */
class CrateApp : Application() {
    val scope: CoroutineScope = MainScope()

    lateinit var covers: Covers
        private set
    lateinit var library: Library
        private set
    lateinit var queue: PlayQueue
        private set

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        covers = Covers(File(filesDir, "covers"))
        library = Library(
            scope = scope,
            dao = SongDatabase.open(this).songs(),
            covers = covers,
            settings = getSharedPreferences("settings", MODE_PRIVATE),
            hasAccess = Environment::isExternalStorageManager,
        )
        val music = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        val player = ExoPlayer.Builder(this)
            .setAudioAttributes(music, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        queue = PlayQueue(
            player = player,
            scope = scope,
            file = File(filesDir, "queue.json"),
            artwork = { song -> song.cover?.let { covers.large(it).toUri() } },
            onStarted = { PlaybackService.start(this) },
        )
        scope.launch { queue.restore(library.songs.filterNotNull().first()) }

        ProcessLifecycleOwner.get().lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) = library.rescanIfStale()

                override fun onStop(owner: LifecycleOwner) = queue.save()
            },
        )
    }
}
