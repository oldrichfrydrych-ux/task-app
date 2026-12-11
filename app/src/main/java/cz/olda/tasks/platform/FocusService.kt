package cz.olda.tasks.platform

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.content.ContextCompat
import cz.olda.tasks.TasksApplication
import cz.olda.tasks.data.FocusRepository
import cz.olda.tasks.data.TaskRepository
import cz.olda.tasks.data.entity.FocusSessionEntity
import cz.olda.tasks.data.focus.BellBooking
import java.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * The ongoing notification for a running session, and the process that keeps it honest.
 *
 * **The session is a row, not this service.** The service only *shows* it: it collects the open
 * session and draws the notification, takes Pause, Resume and End from the notification's buttons
 * and passes them to the repository, and stops itself when there is no open session. Nothing here
 * decides when a session ends or writes a time, so being stopped by the system - or killed, or
 * lost to a restart - costs the notification and nothing else; `FocusBootReceiver` and
 * [FocusServiceLauncher] bring it back.
 *
 * The bell is not here either: it is an alarm, so it does not depend on this being alive.
 */
class FocusService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var collecting: Job? = null
    private var session: FocusSessionEntity? = null

    /** The name the notification carries, and whose id it was read for; see [follow]. */
    private var taskTitle: String? = null
    private var titleFor: Long? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        FocusNotifications.ensureChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val container = (application as TasksApplication).container
        val repository = container.focusRepository
        // First, and whatever else is true: a service started with startForegroundService has a
        // few seconds to be foreground. Showing what is already known also re-draws the clock when
        // the bell asks for it, since that arrives as another start.
        show()
        when (intent?.action) {
            ACTION_PAUSE -> actions.launch { repository.pause() }
            ACTION_RESUME -> actions.launch { repository.resume() }
            ACTION_STOP -> actions.launch { repository.stop() }
        }
        if (collecting == null) collecting = scope.launch { follow(repository, container.taskRepository) }
        // A session outlives this service, so a service the system took away comes back for it.
        return START_STICKY
    }

    /**
     * Draws every change of the open session, and leaves when there is none.
     *
     * The task's name is looked up here and only when the id changes: this collects on every write
     * to the row - a pause, a resume - and the name is not what any of them changed.
     */
    private suspend fun follow(repository: FocusRepository, tasks: TaskRepository) {
        try {
            repository.observeState().map { it.session }.collect { open ->
                session = open
                if (open?.taskId != titleFor) {
                    titleFor = open?.taskId
                    taskTitle = focusTaskTitle(tasks, titleFor)
                }
                if (open == null) {
                    FocusNotifications.cancel(this, FocusNotifications.BELL_ID)
                    leave()
                } else {
                    show()
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failed: Exception) {
            // A frozen notification over a session nobody is watching is worse than none: fail safe.
            leave()
        }
    }

    private fun leave() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun show() {
        val now = System.currentTimeMillis()
        val notification = session?.let { FocusNotifications.buildOngoing(this, it, now, taskTitle) }
            ?: FocusNotifications.buildStarting(this)
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(FocusNotifications.ONGOING_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(FocusNotifications.ONGOING_ID, notification)
            }
        } catch (refused: IllegalStateException) {
            // Android refused to make this foreground (ForegroundServiceStartNotAllowedException is one).
            // The session is a row and is safe; only its notification is lost.
            stopSelf()
        }
    }

    /** Cancels only the work of this service; nothing written here depends on it finishing. */
    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        /**
         * Where the buttons' writes run, **not** in the service's own scope. Ending a session closes
         * the row, which makes the service stop itself, which cancels its scope - and `stop()` still
         * has the bell to cancel and the run's settings to clear after that write. Found by a test:
         * with the service's scope, End left the bell booked.
         *
         * The handler is what keeps a failed button press a failed button press. Without it a write
         * that threw would reach the default handler and take the whole process down, which is how
         * this app once got a bare "Process crashed" with no trace in it.
         */
        private val actions = CoroutineScope(
            SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, failed ->
                Log.e("Tasks", "a focus notification button failed", failed)
            },
        )

        const val ACTION_PAUSE = "cz.olda.tasks.focus.PAUSE"
        const val ACTION_RESUME = "cz.olda.tasks.focus.RESUME"
        const val ACTION_STOP = "cz.olda.tasks.focus.STOP"

        /**
         * Starts the service, or re-draws it if it is running. Idempotent, and safe from anywhere:
         * Android refuses a foreground service to an app in the background
         * (ForegroundServiceStartNotAllowedException is an IllegalStateException), and the session is
         * a row that is safe without it, so a refusal loses the notification and nothing else.
         */
        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, FocusService::class.java))
            } catch (refused: IllegalStateException) {
                // See above.
            }
        }
    }
}

/**
 * The name of the task [taskId] is, or null: no task, a task that is gone, or a read that failed.
 *
 * A session outlives its task - the table nulls the link on a hard delete and the service may read
 * a moment either side of that - and a notification is not worth a crash, so anything other than a
 * name is simply no name.
 */
internal suspend fun focusTaskTitle(tasks: TaskRepository, taskId: Long?): String? =
    taskId?.let { id -> runCatching { tasks.getTaskWithList(id)?.task?.title }.getOrNull() }

/**
 * Starts [FocusService] whenever a session opens, from wherever it was opened: a screen has no
 * business knowing a service exists, and this is the one place that does. It also re-arms the bell
 * on every process start, which is what covers a force-stop; see [start].
 */
class FocusServiceLauncher(
    private val context: Context,
    private val repository: FocusRepository,
    private val scope: CoroutineScope,
    /**
     * Quiet mode, kept in step with the run from here and not from the service: the service is gone
     * during a break, and a break can be ended (End, or skipped) with no service alive to notice.
     * This collects for as long as the process lives, and the process is what a button press or the
     * bell wakes. Null in a test that has no use for it.
     */
    private val quiet: QuietMode? = null,
    /**
     * The bell, so every process start re-arms it; see [start]. Null in a test that does not care.
     */
    private val bells: BellBooking? = null,
    private val clock: Clock = Clock.systemUTC(),
) {
    @OptIn(FlowPreview::class)
    fun start(): Job = scope.launch {
        // A force-stop cancels the app's alarms and leaves the session row open, and nothing else
        // put them back: FocusBootReceiver hears BOOT_COMPLETED and MY_PACKAGE_REPLACED and nothing
        // else, while this restored the service and the notification and booked nothing - so the
        // round's bell never rang again until a reboot or a reinstall, and the bell is the one thing
        // Olda said must happen. FocusRearm is already self-contained, so calling it from here
        // collapses boot, reinstall, force-stop and any other lost alarm into one mechanism.
        // Guarded, because it is awaited inline and ahead of both collectors: a throw from Room, or
        // from an AlarmManager that an OEM rate-limits or refuses, used to take the whole body with
        // it - and then the quiet was never engaged and, worse, never released, leaving his phone on
        // priority-only until the next process start. By the time it has thrown, the bell is a bonus
        // this process cannot have; the quiet is not.
        bells?.let { bells ->
            runCatching {
                FocusRearm(repository, bells, clock) { FocusService.start(context) }.rearm()
            }.onFailure { failed -> Log.e("Tasks", "the focus bell could not be re-armed", failed) }
        }
        // Debounced: starting a round clears the break a moment before it writes the session, and
        // that gap is not "nothing is open" - releasing there would drop the quiet and put it back.
        quiet?.let { quiet ->
            launch { repository.observeState().debounce(QUIET_SETTLE_MILLIS).collect { quiet.follow() } }
        }
        repository.observeState()
            .map { it.session != null }
            .distinctUntilChanged()
            .filter { it }
            .collect { FocusService.start(context) }
    }
}

private const val QUIET_SETTLE_MILLIS = 300L
