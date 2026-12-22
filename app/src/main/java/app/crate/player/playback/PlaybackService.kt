package app.crate.player.playback

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.Player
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
        running = this
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val app = application as CrateApp
        covers = CoverBitmaps(app.covers, MediaSession.getBitmapDimensionLimit(this))
        session = MediaSession.Builder(this, app.queue.player)
            .setBitmapLoader(covers)
            .setSessionActivity(openApp)
            .setCallback(Callback())
            .build()
        // The app plays without going through a media controller, so the session is added by hand.
        addSession(session)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession = session

    /**
     * Stays in the foreground while paused too, so the controls on the lock screen and in the
     * notifications keep working for as long as the user doesn't stop playback in Crate.
     */
    override fun onUpdateNotificationAsync(
        session: MediaSession,
        startInForegroundRequired: Boolean,
    ): ListenableFuture<Void?> =
        super.onUpdateNotificationAsync(session, startInForegroundRequired || isPlaybackOngoing && hasMusic())

    /** Closing Crate from the recent apps only closes the screen. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!hasMusic()) super.onTaskRemoved(rootIntent)
    }

    private fun hasMusic() = (application as CrateApp).queue.state.value?.let { it.current != null && !it.stopped } == true

    override fun onDestroy() {
        if (running === this) running = null
        val app = application as CrateApp
        app.queue.save()
        // The player belongs to the app and stays usable, only its outside connection ends here.
        session.release()
        covers.release()
        super.onDestroy()
    }

    private inner class Callback : MediaSession.Callback {
        /**
         * Everyone outside the app, such as the lock screen, gets the song that is playing but not the
         * whole queue. Android would be sent all of it again at every change of song, and with hundreds
         * of songs that makes the screen stutter.
         */
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult = MediaSession.ConnectionResult.AcceptedResultBuilder()
            .setAvailablePlayerCommands(
                MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS.buildUpon().remove(Player.COMMAND_GET_TIMELINE).build(),
            )
            .build()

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
        private var running: PlaybackService? = null

        fun stop() {
            running?.pauseAllPlayersAndStopSelf()
            running = null
        }

        fun start(context: Context) {
            if (running != null) return
            try {
                context.startService(Intent(context, PlaybackService::class.java))
            } catch (e: IllegalStateException) {
                // Android refuses this from the background. Music plays, but may be stopped sooner.
                Log.w("Crate", "Could not start the playback service", e)
            }
        }
    }
}
