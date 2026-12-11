package cz.olda.tasks

import android.app.Application
import androidx.annotation.VisibleForTesting
import cz.olda.tasks.platform.Notifications
import cz.olda.tasks.widget.refreshWidgets

class TasksApplication : Application() {
    private val shippedContainer: AppContainer by lazy { AppContainer(this) }
    @Volatile
    private var containerForTest: AppContainer? = null

    val container: AppContainer get() = containerForTest ?: shippedContainer

    /**
     * Lets a device test put a container of its own - its own database file - where the focus
     * service and receivers will find it, because they reach their repository through here and
     * would otherwise start and stop sessions in the real `tasks.db`. Null puts the shipped one back.
     * It keeps focus *writes* away from `tasks.db`; `onCreate` still builds the shipped container and
     * starts its collectors against the real database. Volatile because it is written on the test's
     * thread and read on the main thread and on `Dispatchers.Default`.
     */
    @VisibleForTesting
    fun useContainerForTest(container: AppContainer?) {
        containerForTest = container
    }

    override fun onCreate() {
        super.onCreate()
        // Creating a channel twice is a no-op, so this needs no "has it run yet" state.
        Notifications.ensureChannel(this)
        // From here the booked alarm follows the tasks table on its own; see ReminderSync.
        container.reminderSync.start()
        // And from here an edit asks for a sync a minute later, without any screen saying so.
        container.syncTrigger.start()
        // From here every write to tasks, lists or goals tells Do-day, whoever made it: a screen,
        // a reminder's Done button, or a sync run pulling a tick down from Gmail.
        container.inboxNotifier.start()
        // And from here the home screen does too, for the same reason and by the same mechanism.
        container.widgetNotifier.start()
        // And from here a session that is open - now, or found open after a restart - has its
        // notification, through a service that only shows it; see FocusService.
        container.focusServiceLauncher.start()
        // A restore swaps the database file before Room ever opens it, so no tracker sees it
        // happen - and everything a widget shows may have just changed. One poke covers it.
        if (container.restoreOnStart == AppContainer.RestoreOnStart.Done) refreshWidgets(this)
        // The sounds are NOT built here any more: this runs on every process start, a widget's
        // broadcast included, and eleven SoundPool.load calls would spend the deadline goAsync()
        // exists to buy before the widget's own work began. MainActivity pre-warms them instead -
        // whoever is about to tick something is who pays for it.
    }
}
