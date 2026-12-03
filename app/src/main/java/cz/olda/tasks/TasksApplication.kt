package cz.olda.tasks

import android.app.Application
import cz.olda.tasks.platform.Notifications

class TasksApplication : Application() {
    val container: AppContainer by lazy { AppContainer(this) }

    override fun onCreate() {
        super.onCreate()
        // Creating a channel twice is a no-op, so this needs no "has it run yet" state.
        Notifications.ensureChannel(this)
        // From here the booked alarm follows the tasks table on its own; see ReminderSync.
        container.reminderSync.start()
        // And from here an edit asks for a sync a minute later, without any screen saying so.
        container.syncTrigger.start()
        // Touching it builds the player, which loads eleven samples: done now, off the first
        // frame's critical path, so the first tick of the day is not the one that waits.
        container.soundCue
    }
}
