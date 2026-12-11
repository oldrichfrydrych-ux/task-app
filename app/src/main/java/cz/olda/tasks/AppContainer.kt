package cz.olda.tasks

import android.content.Context
import android.util.Log
import androidx.room.Room
import cz.olda.tasks.data.AppDatabase
import cz.olda.tasks.data.FocusRepository
import cz.olda.tasks.data.ListRepository
import cz.olda.tasks.data.MIGRATION_1_2
import cz.olda.tasks.data.MIGRATION_2_3
import cz.olda.tasks.data.MIGRATION_3_4
import cz.olda.tasks.data.MIGRATION_4_5
import cz.olda.tasks.data.MIGRATION_5_6
import cz.olda.tasks.data.MIGRATION_6_7
import cz.olda.tasks.data.SettingsRepository
import cz.olda.tasks.data.TagRepository
import cz.olda.tasks.data.focus.BellBooking
import cz.olda.tasks.data.focus.DiscardedSessions
import cz.olda.tasks.data.liveZoneClock
import cz.olda.tasks.data.TaskRepository
import cz.olda.tasks.data.stats.StatsRepository
import cz.olda.tasks.data.sync.KtorGoogleTasksApi
import cz.olda.tasks.data.sync.SyncEngine
import cz.olda.tasks.data.sync.SyncReset
import cz.olda.tasks.data.sync.TokenSource
import cz.olda.tasks.platform.DatabaseBackup
import cz.olda.tasks.platform.FocusAlarms
import cz.olda.tasks.platform.FocusServiceLauncher
import cz.olda.tasks.platform.QuietMode
import cz.olda.tasks.platform.GoogleAuth
import cz.olda.tasks.platform.InboxNotifier
import cz.olda.tasks.platform.ReminderScheduler
import cz.olda.tasks.platform.SoundPoolCues
import cz.olda.tasks.platform.SyncScheduling
import cz.olda.tasks.platform.SyncTrigger
import cz.olda.tasks.platform.googleTasksHttpClient
import cz.olda.tasks.ui.sound.SoundCue
import cz.olda.tasks.ui.sound.SoundLevel
import io.ktor.client.HttpClient
import cz.olda.tasks.platform.ReminderSync
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import cz.olda.tasks.widget.WidgetNotifier
import cz.olda.tasks.widget.refreshWidgets
import java.time.Clock

/** Hand-wired dependencies, one instance for the life of the process. */
class AppContainer(context: Context, dbName: String = "tasks.db", bell: BellBooking? = null) {
    private val appContext = context.applicationContext

    /** Backing up to a file Olda chose, and putting one back. */
    val databaseBackup: DatabaseBackup by lazy { DatabaseBackup(appContext, dbName) }

    /** What a staged restore did when the database was opened, so Settings can say. */
    enum class RestoreOnStart { None, Done, Refused }

    /** Set while [database] is first built; read once the app is up. */
    var restoreOnStart: RestoreOnStart = RestoreOnStart.None
        private set

    val database: AppDatabase by lazy {
        // A restore staged before the last restart is swapped in **here**, before Room opens
        // anything — which is the whole reason a restore stages a file instead of replacing one.
        // What it did is remembered, so a restore that refused the file is not silent.
        this.restoreOnStart = if (databaseBackup.hasPendingRestore()) {
            if (databaseBackup.applyPendingRestore()) RestoreOnStart.Done else RestoreOnStart.Refused
        } else {
            RestoreOnStart.None
        }
        Room.databaseBuilder(appContext, AppDatabase::class.java, dbName)
            .addCallback(AppDatabase.seedInbox(appContext.getString(R.string.inbox)))
            // Never fallbackToDestructiveMigration: Olda's tasks live only on this phone.
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
            .build()
    }

    val listRepository: ListRepository by lazy {
        ListRepository(database.listDao(), database.groupDao(), database.headingDao(), clock)
    }

    /**
     * One clock for everything that reads "today", so the repository and the ViewModels agree.
     *
     * [liveZoneClock] and not `Clock.systemDefaultZone()`: that one captures the time zone when it
     * is made, which would leave a booked reminder on the old zone after a flight even though the
     * app re-arms on `TIMEZONE_CHANGED` for exactly that case.
     */
    val clock: Clock = liveZoneClock()

    /**
     * Lives as long as the process, which is what [ReminderSync.start] collects in. Not a
     * ViewModel's scope: the alarm has to stay in step with the data whether a screen is on or not,
     * and the undo for a discarded focus session has to outlive the screen that discarded it.
     *
     * Declared before everything that is handed it, so no initialiser can ever read it as null.
     *
     * The handler is not decoration. `SupervisorJob` keeps one failed child from taking its
     * siblings, but a child that fails with nothing to catch it still reaches the default handler
     * and takes the **process** down - and this app has already paid once for a bare
     * "Process crashed" with no trace in it. Every one of these is a background collector whose
     * failure costs that collector alone, so it is logged and the rest keep running.
     */
    private val appScope: CoroutineScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { context, failed ->
            Log.e("Tasks", "background work failed in $context", failed)
        },
    )

    val taskRepository: TaskRepository by lazy {
        TaskRepository(database.taskDao(), clock, focusRepository)
    }

    /**
     * The one alarm a focus run needs, for the end of a round or a break: the real exact alarm, unless
     * a test hands in a recorder. Public because the reboot receiver books through it as well.
     */
    val focusBell: BellBooking = bell ?: FocusAlarms(appContext)

    /**
     * The one writer of focus sessions. [taskRepository] holds it so that completing a task ends the
     * session on it.
     *
     * The undo for a discarded past session is held in [appScope], not in a screen or a ViewModel:
     * the row is deleted as the bin is tapped, and Back out of Focus pops the navigation entry that
     * owns the ViewModel. Same reason the reminder's writes and the service launcher live there.
     */
    val focusRepository: FocusRepository by lazy {
        FocusRepository(
            database.focusSessionDao(), settingsRepository, focusBell, clock,
            DiscardedSessions(appScope),
        )
    }

    /** The statistics screen's rows and the summary over them; see `ui/stats`. */
    val statsRepository: StatsRepository by lazy {
        StatsRepository(database.taskDao(), listRepository, database.focusSessionDao(), clock)
    }

    val tagRepository: TagRepository by lazy {
        TagRepository(database.tagDao())
    }

    val settingsRepository: SettingsRepository by lazy {
        SettingsRepository(database.settingDao())
    }

    val reminderSync: ReminderSync by lazy {
        ReminderSync(appScope, taskRepository, ReminderScheduler(appContext))
    }

    /**
     * Tells Do-day that something it reads has changed. Started by [TasksApplication], because a
     * change made with no screen open — a sync run in a worker, say — still has to reach it.
     */
    val inboxNotifier: InboxNotifier by lazy { InboxNotifier(appContext, database) }

    /** From here the home screen follows the database; see [WidgetNotifier]. */
    val widgetNotifier: WidgetNotifier by lazy {
        WidgetNotifier(database) { refreshWidgets(appContext) }
    }

    /**
     * How much the app says out loud, as a value the player can read at the moment it plays.
     *
     * A flow and not a one-off read: flipping the Zvuky setting has to take effect on the next tick
     * rather than on the next restart. Eagerly, because the first thing that asks is a tap.
     */
    val soundLevel: StateFlow<SoundLevel> by lazy {
        settingsRepository.observeString(SettingsRepository.SOUNDS, null)
            .map { SoundLevel.fromStored(it) }
            .stateIn(appScope, SharingStarted.Eagerly, SoundLevel.Important)
    }

    /**
     * The sounds. Built once, because `SoundPool` loads twelve samples and the first completion of
     * the day should not be the one that waits for them.
     */
    val soundCue: SoundCue by lazy { SoundPoolCues(appContext) { soundLevel.value } }

    @Volatile
    private var prewarmed = false

    /** Whether the player has been built yet. */
    val soundsPrewarmed: Boolean get() = prewarmed

    /**
     * Builds the player now, off the first frame's path.
     *
     * Called by the activity rather than by `TasksApplication`, which runs on every process start
     * - including the one a widget broadcast wakes. A widget has no sounds to play and a deadline
     * to meet, and twelve `SoundPool.load` calls before `onUpdate` is reached spend exactly the
     * time `goAsync()` was there to buy.
     */
    fun prewarmSounds() {
        soundCue
        prewarmed = true
    }

    /**
     * Phase 4's sign-in. One instance, because it caches the access token for the process.
     *
     * [tokenSource] is the same object seen through the one-function interface that `data/` knows:
     * the sync engine is handed that, never this, so nothing below it can reach Play services.
     */
    val googleAuth: GoogleAuth by lazy { GoogleAuth(appContext) }

    val tokenSource: TokenSource get() = googleAuth

    /**
     * One Ktor client for the life of the process. Built here, in the Android half of the app, and
     * handed to the engine as an `HttpClient` — so `data/` never names an engine and Phase 8 swaps
     * only `googleTasksHttpClient()`.
     */
    private val httpClient: HttpClient by lazy { googleTasksHttpClient() }

    /**
     * The guard against a different Google account inheriting this one's ids. Shared, because both
     * the sign-in path and every sync run consult it.
     */
    val syncReset: SyncReset by lazy {
        SyncReset(database.taskDao(), database.listDao(), settingsRepository)
    }

    val syncEngine: SyncEngine by lazy {
        SyncEngine(
            api = KtorGoogleTasksApi(httpClient, tokenSource),
            taskDao = database.taskDao(),
            listDao = database.listDao(),
            taskRepository = taskRepository,
            settings = settingsRepository,
            clock = clock,
        )
    }

    /**
     * Asks for a sync about a minute after the database is written to. Started by
     * [TasksApplication], in the same process-long scope [reminderSync] uses: a change made and
     * then the phone put down still reaches Google.
     */
    val syncTrigger: SyncTrigger by lazy {
        SyncTrigger(appScope, database.taskDao(), database.listDao()) {
            SyncScheduling.enqueueAfterEdit(appContext)
        }
    }

    /**
     * Starts the focus service whenever a session opens; started by [TasksApplication], in the
     * process-long scope, so a session found open at process start gets its notification back - and
     * its **bell**, which is why [focusBell] is handed in: a force-stop cancels the app's alarms
     * and only a reboot or a reinstall used to book them again.
     */
    val focusServiceLauncher: FocusServiceLauncher by lazy {
        FocusServiceLauncher(appContext, focusRepository, appScope, quietMode, focusBell, clock)
    }

    /** The phone going quiet during a focus run; see [QuietMode]. */
    val quietMode: QuietMode by lazy {
        QuietMode(appContext, settingsRepository, clock) { focusRepository.observeState().first() }
    }
}
