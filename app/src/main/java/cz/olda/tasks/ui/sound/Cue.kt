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

    /**
     * The reminder notification's own tone.
     *
     * Played through `SoundPool` **only** as the preview in Settings; once a reminder actually
     * fires, the sound belongs to the notification channel and Android plays it.
     */
    Reminder,
}
