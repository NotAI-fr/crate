package app.crate.player.radio

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import app.crate.player.CrateApp
import app.crate.player.settings.Analyse
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Analyses songs while Crate isn't open. Android stops it after some minutes, or when the charger is taken out,
 * and starts it again later. By then it goes on with the song it was at.
 */
class SoundJob : JobService() {
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val app = application as CrateApp
        work = app.scope.launch {
            app.sounds.work()
            // The user may have taken it over and stopped it halfway.
            jobFinished(params, app.sounds.progress.value?.let { it.left > 0 } == true)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return true
    }

    companion object {
        private const val ID = 1
        private const val WAIT_MS = 60_000L

        /** Has it done when that suits, or not at all. */
        fun plan(context: Context, needed: Boolean, whenever: Analyse) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            if (!needed || whenever == Analyse.Never) return scheduler.cancel(ID)
            val charging = whenever == Analyse.Charging
            // Asking again would stop the one that is running, which may well be why Crate was started.
            if (scheduler.getPendingJob(ID)?.isRequireCharging == charging) return
            scheduler.schedule(
                JobInfo.Builder(ID, ComponentName(context, SoundJob::class.java))
                    .setRequiresCharging(charging)
                    .setRequiresBatteryNotLow(!charging)
                    .setBackoffCriteria(WAIT_MS, JobInfo.BACKOFF_POLICY_LINEAR)
                    .build(),
            )
        }
    }
}
