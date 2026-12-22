package app.crate.player.playback

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSession.MediaItemsWithStartPosition
import androidx.media3.session.MediaSessionService
import app.crate.player.CrateApp
import app.crate.player.MainActivity
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.launch

/**
 * Keeps music going while the app isn't on screen, and connects the queue to the notification, lock
 * screen, headset and Bluetooth buttons.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private lateinit var session: MediaSession
    private lateinit var covers: CoverBitmaps

    override fun onCreate() {
        super.onCreate()
        running = true
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val app = application as CrateApp
        covers = CoverBitmaps(app.covers)
        session = MediaSession.Builder(this, app.queue.player)
            .setBitmapLoader(covers)
            .setSessionActivity(openApp)
            .setCallback(Callback())
            .build()
        // The app plays without going through a media controller, so the session is added by hand.
        addSession(session)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession = session

    override fun onDestroy() {
        running = false
        val app = application as CrateApp
        app.queue.save()
        // The player belongs to the app and stays usable, only its outside connection ends here.
        session.release()
        covers.release()
        super.onDestroy()
    }

    private inner class Callback : MediaSession.Callback {
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            isForPlayback: Boolean,
        ): ListenableFuture<MediaItemsWithStartPosition> {
            val result = SettableFuture.create<MediaItemsWithStartPosition>()
            val app = application as CrateApp
            app.scope.launch { result.set(app.queue.forResumption()) }
            return result
        }
    }

    companion object {
        private var running = false

        fun start(context: Context) {
            if (running) return
            try {
                context.startService(Intent(context, PlaybackService::class.java))
            } catch (e: IllegalStateException) {
                // Android refuses this from the background. Music plays, but may be stopped sooner.
                Log.w("Crate", "Could not start the playback service", e)
            }
        }
    }
}
