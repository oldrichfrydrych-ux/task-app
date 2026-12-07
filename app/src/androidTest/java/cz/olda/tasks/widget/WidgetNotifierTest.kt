package cz.olda.tasks.widget

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cz.olda.tasks.data.AppDatabase
import cz.olda.tasks.data.ListRepository
import cz.olda.tasks.data.SettingsRepository
import cz.olda.tasks.data.TaskRepository
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock
import java.util.concurrent.atomic.AtomicInteger

/**
 * What makes the home screen redraw.
 *
 * The notifier takes its `onChange` as a parameter, so this needs no launcher and no placed
 * widget: it counts pokes. Room's tracker batches and runs on its own executor, so each case
 * waits for the count to move rather than asserting straight after the write.
 *
 * An in-memory database throughout - Olda's own tasks are not fixtures.
 */
@RunWith(AndroidJUnit4::class)
class WidgetNotifierTest {

    private lateinit var database: AppDatabase
    private lateinit var tasks: TaskRepository
    private lateinit var lists: ListRepository
    private lateinit var settings: SettingsRepository
    private val pokes = AtomicInteger(0)

    @Before
    fun open() {
        val app = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java)
            .addCallback(AppDatabase.seedInbox("Inbox"))
            .build()
        tasks = TaskRepository(database.taskDao(), Clock.systemUTC())
        lists = ListRepository(database.listDao(), database.groupDao(), database.headingDao())
        settings = SettingsRepository(database.settingDao())
        WidgetNotifier(database) { pokes.incrementAndGet() }.start()
    }

    @After
    fun close() {
        database.close()
    }

    /** Room's tracker is asynchronous; "it did not happen yet" and "it will not" need telling apart. */
    private fun pokesWithin(millis: Long = 5_000): Int {
        val deadline = System.currentTimeMillis() + millis
        while (pokes.get() == 0 && System.currentTimeMillis() < deadline) {
            Thread.sleep(50)
        }
        return pokes.get()
    }

    private fun quietFor(millis: Long = 2_000): Int {
        Thread.sleep(millis)
        return pokes.get()
    }

    @Test
    fun addingATaskPokesTheWidgets() {
        runBlocking { tasks.add("Koupit mleko", lists.inboxId(), null, null, 0) }

        assertEquals(1, pokesWithin().coerceAtMost(1))
    }

    /**
     * Review Focus 3: the Inbox list renamed or recoloured. No task moved, but the widget draws
     * the list's name and its dot, so what it shows is now wrong.
     */
    @Test
    fun renamingTheInboxListPokesTheWidgets() {
        runBlocking { lists.renameList(lists.inboxId(), "Schránka") }

        assertEquals(1, pokesWithin().coerceAtMost(1))
    }

    /**
     * The review's section 6 finding: `settings` is one table holding everything, so a sync run -
     * which writes several rows, several times an hour - must not drag both widgets to the
     * database for a change nothing on the home screen could show.
     */
    @Test
    fun aSyncOnlySettingsWriteDoesNotPokeTheWidgets() {
        runBlocking { settings.setString("sync.lastRunAt", "1764979200000") }

        assertEquals(0, quietFor())
    }

    /** And a theme change in that same table must. */
    @Test
    fun aThemeWriteDoesPokeTheWidgets() {
        runBlocking { settings.setString(SettingsRepository.THEME_ID, "carbon") }

        assertEquals(1, pokesWithin().coerceAtMost(1))
    }
}
