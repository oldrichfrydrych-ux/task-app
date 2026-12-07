package cz.olda.tasks.widget

import androidx.room.InvalidationTracker
import cz.olda.tasks.data.AppDatabase
import cz.olda.tasks.data.SettingsRepository
import kotlinx.coroutines.runBlocking

/**
 * Pokes the home screen when something it draws has changed.
 *
 * It listens to Room's own invalidation tracker, the way [cz.olda.tasks.platform.InboxNotifier]
 * tells Do-day: the write that matters most is the one no call site knows about - a task ticked in
 * Gmail and pulled down by the sync worker - and the tracker sees that for the same reason it sees
 * a tap. No timer anywhere: the shortest period Android will honour is half an hour, and this
 * phone's ColorOS throttles background work besides, so a timer would be both late and wasteful.
 *
 * [onChange] is a constructor parameter so a test can count pokes without a launcher or a placed
 * widget.
 */
class WidgetNotifier(
    private val database: AppDatabase,
    private val onChange: () -> Unit,
) {

    private val settings = SettingsRepository(database.settingDao())

    /**
     * The theme rows as they were when last looked at.
     *
     * `settings` is one table holding everything - when sync last ran, what it said, whether the
     * notification question has been put - so an invalidation of it says almost nothing. Keeping
     * the last theme rows is what turns "something in settings changed" into "something the home
     * screen can see changed".
     *
     * Starts empty rather than unknown, and is not primed in [start]: priming means a Room query,
     * and [start] runs in `TasksApplication.onCreate`, where the app's cold start is measured. The
     * price is one redundant redraw per process - the first settings write of any kind finds no
     * rows here and so looks like a theme arriving - and the alternative, treating unknown as "no
     * change", would miss a real theme change made in that same first write.
     */
    @Volatile
    private var lastTheme: Map<String, String> = emptyMap()

    private val observer = object : InvalidationTracker.Observer(WATCHED) {
        override fun onInvalidated(tables: Set<String>) {
            // A task's title, its list, whether it is done - and a list's own name and colour,
            // which the Inbox widget draws without any task having moved.
            if (TASKS in tables || LISTS in tables) {
                onChange()
                return
            }
            if (SETTINGS !in tables) return
            // Runs on the tracker's own executor, never the main thread, so a blocking read here
            // is a read on a background thread - which is what it would have to be anyway.
            val now = runBlocking { settings.readTheme() }
            val before = lastTheme
            lastTheme = now
            if (widgetNeedsRefresh(before, now)) onChange()
        }
    }

    fun start() {
        database.invalidationTracker.addObserver(observer)
    }

    private companion object {
        const val TASKS = "tasks"
        const val LISTS = "lists"
        const val SETTINGS = "settings"
        val WATCHED = arrayOf(TASKS, LISTS, SETTINGS)
    }
}
