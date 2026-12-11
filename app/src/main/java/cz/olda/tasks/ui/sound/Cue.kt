package cz.olda.tasks.ui.sound

/**
 * Everything the app can make a sound about. One entry per sound in the Zvukový profil design,
 * and nothing that is not a sound - the design's "Záměrně potichu" list is absent on purpose.
 *
 * The order matters a little: [Done] and [DayDone] come first because they are the two the
 * "Jen důležité" level keeps, and `SoundLevel` reads better for it.
 */
enum class Cue {
    /** A task's ring filling. The most-played sound in the app. */
    Done,

    /** The last of the day's own tasks, in place of [Done]. */
    DayDone,

    /** A task landing in the list after quick-add. */
    Add,

    /** Any Undo snackbar, not only the completion one. */
    Undo,

    /** A confirmed delete of a task, a list or a heading. */
    Delete,

    /** A block settling into a free slot in the Day view. */
    Drop,

    /** A pomodoro or a stopwatch starting. The round's end is a notification, not a cue. */
    FocusStart,
}

// A Reminder cue briefly lived here, for the Settings button that let the tone be heard before
// the channel carrying it existed. The channel exists, so the sound is Android's to play and this
// enum is only the app's own voice - which is also why nothing here needs notification routing.
