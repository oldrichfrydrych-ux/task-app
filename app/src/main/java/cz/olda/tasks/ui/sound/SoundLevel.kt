package cz.olda.tasks.ui.sound

/**
 * How much the app is allowed to say out loud: the Zvuky setting, as three levels.
 *
 * [Important] is the default, so a fresh install confirms a tick and a finished day and stays quiet
 * about everything else.
 *
 * No level governs [Cue.Reminder]. A notification's sound belongs to the system, and Android's own
 * per-channel settings are where it is silenced - which also means the Settings preview plays even
 * at [Off], because its whole job is to let the tone be heard.
 */
enum class SoundLevel(val stored: String) {
    All("all"),
    Important("important"),
    Off("off");

    fun allows(cue: Cue): Boolean = when {
        cue == Cue.Reminder -> true
        this == All -> true
        this == Important -> cue == Cue.Done || cue == Cue.DayDone
        else -> false
    }

    companion object {
        /**
         * Anything that is not one of the three stored values reads as [Important] - a value a
         * later phase wrote in another shape, or a half-finished write. `SettingsRepository` never
         * throws on a bad row and neither does this.
         */
        fun fromStored(value: String?): SoundLevel =
            entries.firstOrNull { it.stored == value } ?: Important
    }
}
