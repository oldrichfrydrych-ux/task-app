package cz.olda.tasks.platform

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/**
 * When a sync runs: on opening the app, about a minute after an edit, and hourly in the background.
 * Pull-to-refresh uses [enqueueNow] too.
 *
 * `docs/design.md` leaves the background interval to the builder. An hour is the starting value,
 * and the honest expectation is that **this phone will not honour it** — Phase 3 measured ColorOS
 * deferring this app's alarms to a `+1h` window once the app was closed, and WorkManager is
 * throttled by the same machinery. So the load-bearing triggers are the two Olda is present for,
 * app-open and pull-to-refresh, with the edit-debounced run catching a change made just before the
 * phone goes down. Task 15 measures whether the hourly run fires overnight at all.
 */
object SyncScheduling {

    /** Unique work names, so a request replaces or keeps the one already queued under it. */
    private const val NOW = "sync-now"
    private const val AFTER_EDIT = "sync-after-edit"
    private const val PERIODIC = "sync-periodic"

    /** The name pull-to-refresh watches to know whether a run is in flight. */
    const val NOW_WORK_NAME = NOW

    private val onlyOnline = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()

    /**
     * Right away: the app has been opened, or Olda pulled the list down.
     *
     * REPLACE and not KEEP. A failed run asks WorkManager to retry, which leaves this work
     * ENQUEUED for the whole backoff — half a minute at first, hours later on — and KEEP meant
     * that opening the app and pulling to refresh both did **nothing at all** for that entire
     * period. The two triggers the spec calls load-bearing went dead after one network hiccup.
     *
     * Replacing a run that is genuinely in flight is safe here because the engine is resumable:
     * each row's shadow is written only after the call it describes has returned, so a cancelled
     * run leaves what it finished recorded and the next one picks up the remainder.
     */
    fun enqueueNow(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            NOW,
            ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(onlyOnline).build(),
        )
    }

    /**
     * About a minute after an edit.
     *
     * REPLACE with a fresh minute's delay, so a burst of typing produces **one** sync a minute
     * after he stops rather than one per keystroke — which is the whole reason the delay is here.
     */
    fun enqueueAfterEdit(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            AFTER_EDIT,
            ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<SyncWorker>()
                .setInitialDelay(1, TimeUnit.MINUTES)
                .setConstraints(onlyOnline)
                .build(),
        )
    }

    /** Hourly, once. KEEP, so re-opening the app does not reset the schedule each time. */
    fun ensurePeriodic(context: Context) {
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            PERIODIC,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<SyncWorker>(1, TimeUnit.HOURS)
                .setConstraints(onlyOnline)
                .build(),
        )
    }

    /** Stops everything. Used when Olda signs out; a signed-out run would do nothing anyway. */
    fun cancelAll(context: Context) {
        WorkManager.getInstance(context).apply {
            cancelUniqueWork(NOW)
            cancelUniqueWork(AFTER_EDIT)
            cancelUniqueWork(PERIODIC)
        }
    }
}
