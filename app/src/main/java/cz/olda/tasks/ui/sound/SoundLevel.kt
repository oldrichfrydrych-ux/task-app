package cz.olda.tasks.ui.sound

/**
 * How much the app is allowed to say out loud: the Zvuky setting, as three levels.
 *
 * [Important] is the default, so a fresh install confirms a tick, a finished day and a focus
 * start, and stays quiet about everything else.
 *
 * Reminders are not here at all. A notification's sound belongs to its channel, so Android's own
 * per-channel settings are where a reminder is silenced - setting this to [Off] quietens the app,
 * not the reminding. The focus bell is the one notification this setting does reach: with [Off] it
 * is posted to the silent channel (`bellChannelId`), so it still shows but makes no sound.
 */
enum class SoundLevel(val stored: String) {
    All("all"),
    Important("important"),
    Off("off");

    fun allows(cue: Cue): Boolean = when {
        this == All -> true
        this == Important -> cue == Cue.Done || cue == Cue.DayDone || cue == Cue.FocusStart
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
