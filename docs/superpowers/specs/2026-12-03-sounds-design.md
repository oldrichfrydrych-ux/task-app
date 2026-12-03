# Zvuky — design

3 December 2026. Agreed with Olda in conversation on 3 December, after a throwaway spike
(branch `spike/sounds`) put the work tones on his phone and he approved how they sound.

The tones themselves are designed in the **Zvukový profil** artifact
(`https://claude.ai/artifact/G1KHV81jQ4dEZMAXvSK2o9`), which is the source for every frequency,
length and level. This document does not copy those numbers; it says what gets built around them.

## Intent

The app says a lot with motion and nothing with sound. A tick, an add and an undo are the three
things Olda does dozens of times a day, usually without looking straight at the screen, and a
short tone confirms them faster than a glance does. The point is confirmation, not decoration:
every sound stands for something that actually changed.

## Goals

- Six work sounds — Hotovo, Den splněn, Přidáno, Zpět, Smazáno, Dopad bloku — all from one key,
  all under 250 ms except Den splněn.
- A reminder that sounds like this app rather than like every other notification on the phone.
- One setting, **Zvuky**: *Vše* / *Jen důležité* / *Vypnuto*, default *Jen důležité*.
- Haptics beside the sounds, so a silent phone still confirms a tick.
- Tones that stay adjustable: a number changes, one command regenerates the file.

## Non-goals

- **The three focus sounds** (Start fokusu, Konec fokusu, Konec přestávky) from the artifact.
  They belong to Phase 5, which does not exist yet, and Konec fokusu has to sound with the screen
  off, which needs its own notification channel rather than `SoundPool`.
- Per-sound switches. One three-way setting, not six toggles.
- A volume slider of the app's own. The phone's volume is the volume.
- Sounds anywhere the artifact's "Záměrně potichu" list puts silence: typing, tab switches,
  opening a task, scrolling, syncing, snoozing, errors.

## Anti-goals

Things that would make this a failure even if every sound played:

- **A phone that makes noise when it should not.** Silent and vibrate mean silent. A reminder at
  08:00 is allowed to be heard; a tick in a meeting is not.
- **Noise during sync.** `TaskRepository.setDone` is the one door every completion goes through,
  including Google's and the notification's Done button. A sound there would mean the phone
  chirping in his pocket while a sync lands twenty tasks.
- **A codebase that is harder to follow.** Eight call sites, each one line. If wiring a sound needs
  more than that at the call site, the design is wrong.
- **`android.media` leaking into `data/` or the screens**, which would cost Phase 8 later.

## Constraints

- **There is no audio encoder on Olda's PC** — no ffmpeg, no oggenc, no Python. The artifact asks
  for `.ogg`; these will be **`.wav`**, 16-bit mono 44.1 kHz, generated from Kotlin. Eleven files
  (see the streak, below) come to roughly 430 kB, which is not worth optimising.
- **A notification channel's sound cannot be changed once the channel exists.** The reminder's new
  tone therefore needs a new channel and the old one deleted. This is a one-way door: it also
  resets anything Olda set on the old channel by hand (sound, importance, Do Not Disturb).
- `data/` and the parser stay free of `android.*` for Phase 8 (CLAUDE.md).
- User-facing text only in `res/values/strings.xml` (CLAUDE.md).
- No new library and no new permission. `SoundPool`, `AudioManager` and haptics are all in the
  platform already — this adds nothing to `libs.versions.toml`.

## Approaches

Three ways of putting sound into this app were considered.

**A. Cue interface, played from the UI.** A small `SoundCue` interface the screens call, a
`SoundPool` implementation in `platform/`, held by `AppContainer` and handed to the screens the way
the other platform pieces already are. **Picked.** It matches how the app is already built, the
cues fire exactly where the artifact says the sound belongs (the ring filling, not the row
leaving), and `data/` never sees `android.media`.

**B. Played from the repository.** One hook in `TaskRepository.setDone` and friends, so no screen
has to remember. Dropped: that door is also used by the sync engine and by the notification's Done
button, both of which must stay silent, and `data/` would have to reach for Android. The spike
confirmed this is the wrong layer.

**C. A cue bus.** The UI posts cues onto a flow that a player collects. Attractive for debouncing
and for the streak, but it is an extra indirection for eight call sites, and it separates the sound
from the moment it belongs to, which is the one thing the artifact is strict about. The one thing
it was good at — holding state — is solved by letting the player hold the streak itself.

## What was decided

### The sounds and where they come from

WAV files in `res/raw`: `snd_done_0` to `snd_done_4` (the streak, below), `snd_day_done`,
`snd_add`, `snd_undo`, `snd_delete`, `snd_drop`, and `snd_reminder` — eleven in all. They are
generated, not recorded: a Gradle task runs a Kotlin
generator that holds the artifact's event tables (mallet, bell, glide, noise) and writes the files.
The generated files are committed, so a normal build never runs the generator; it runs when a tone
is being tuned. The spike's `SpikeToneGenerator` is the working draft of it and its envelope and
partial maths are already right.

### Where each cue fires

| Sound | Fires at | Note |
| --- | --- | --- |
| Hotovo | `rememberCompletionUndo`, before the write | Covers Today, Upcoming, Inbox, Search and list detail in one go |
| Hotovo | the task detail screen's own tick, and each subtask's | **Not** the same hook — see below |
| Den splněn | `rememberCompletionUndo`, on Today only | Chosen by the call site, which is the only one that knows the day's open count |
| Zpět | every Undo snackbar: `rememberCompletionUndo` and `rememberWhenUndo` | Two places, because completion's undo and the Day view's undo are separate helpers |
| Přidáno | `QuickAddSheet.save()`, where the pill starts | |
| Smazáno | `ConfirmDeleteDialog`'s confirm | One place covers lists, headings and tasks |
| Dopad bloku | the Day view's shared `onDrop` | One wrap covers the grid and the Anytime strip, which share it |
| Připomínka | the notification channel | Not `SoundPool`; see below |

Nothing fires from `platform/ReminderActionReceiver` or from the sync engine.

**The task detail screen is not behind the shared hook.** It ticks through `toggleDone` and
`toggleSubtaskDone` on its ViewModel and has no undo snackbar at all, which is a difference that
predates this work and is not fixed here. Its tick still sounds: the artifact's rule is the ring
filling, and the ring on detail fills like any other. **Subtasks sound too** — a tick is a tick, and
a subtask row silently different from the row above it would be the odd one out. Completing a
parent cascades to its subtasks in the database but fires one cue, not one per row.

**Resizing a block is silent.** Dopad bloku is for a block landing somewhere, and a resize stretches
one where it already is. `rememberResizeUndo`'s Undo still plays Zpět, as every Undo does.

**Overdue does not hold the day open.** Olda's call, 3 December: a stale task from last week must
not be able to silence Den splněn for ever, which is what the spike's count would have done.

So the rule is: Den splněn plays when the task being ticked is the **last of the day's own**
tasks — `timed + anytime + hiddenRepeats` — whatever is sitting in Overdue. It follows from that,
and is this design's reading rather than something he said, that **ticking an overdue task never
plays it**: if Overdue is not part of the day, clearing one is not finishing the day, and when the
day's own tasks are already gone the day was over before that tick.

### The setting

A single row stored by `SettingsRepository` under one key, as text, default *Jen důležité* — the
same shape as the other settings, and a `Flow` the player reads. *Jen důležité* plays Hotovo and
Den splněn; *Vše* adds Přidáno, Zpět, Smazáno and Dopad bloku; *Vypnuto* silences all six. The
reminder is **not** governed by it: a notification's sound belongs to the system, and Android's own
per-channel settings are where that is turned off.

In Settings the row is a segmented control under Vzhled, matching the artifact's own control.

### Haptics

`CONFIRM` on Hotovo and Den splněn (Android 11 and up; a plain click below), a short tick on the
block landing. The existing long-press on lifting a block stays as it is. Haptics are **not**
governed by the Zvuky setting: they are what carries a tick on a silent phone, which is the whole
point of the ringer check.

### Silence

Before any work sound the player checks `AudioManager.ringerMode`; anything but
`RINGER_MODE_NORMAL` plays nothing and leaves the haptic to do the work. Proven in the spike.
`USAGE_ASSISTANCE_SONIFICATION` so the phone treats these as interface feedback.

**Do Not Disturb is deliberately not checked.** Priority-only mode leaves `ringerMode` at
`RINGER_MODE_NORMAL`, so in principle a phone silenced that way would still tick — but Olda
silences meetings with the volume rocker (his answer, 3 December), which the ringer check already
catches. Reading `NotificationManager.currentInterruptionFilter` as well would need no permission
and is one line, and it is left out anyway: it would silence the app through every Do Not Disturb
he sets for other reasons, which is a cost with no gain for how he actually uses the phone. If that
habit changes, this is the line to add.

### The streak

Each further Hotovo within 4 seconds plays its second note a step higher, up to four steps. The
player holds that state, so the call site stays one line. From the artifact, where it is marked
optional.

A pre-rendered file cannot be transposed by one note — `SoundPool`'s rate change would move the
whole sound and shorten it — so Hotovo is **five files**, `snd_done_0` to `snd_done_4`, one per
step of the artifact's `STEP` table. That is about 130 kB more, which is still not worth
optimising. The other sounds have one file each, so the set is eleven files in all.

Three rules the artifact does not state, settled here:

- A tick that made no sound — ringer off, or Zvuky set to Vypnuto — does **not** advance the
  streak. The streak is a thing you hear; a silent one would surprise him when the sound came back.
- Zpět resets it to the first step. Undoing a completion ends the run it was part of.
- Den splněn ends it: the day is over, and the next tick starts again at the first step.

### The reminder channel — a one-way door, so it goes last

The current channel is `reminders`, created in `Notifications.ensureChannel`. The new tone needs a
new id (`reminders_v2`) with the sound set on it, and the old channel deleted so it does not sit in
the phone's settings as a dead entry. Deleting it loses whatever Olda had set on it by hand.

Because of that, this is built in two steps and **nothing is migrated until he has heard the tone**:

1. `snd_reminder.wav` is generated, and Settings gets a small **Přehrát** button that plays it. No
   channel is touched. If the tone is wrong, a number changes and the file is regenerated — nothing
   to undo.
2. Only once he approves it: the new channel is created, the old one deleted, and
   `ReminderNotifier` posts to the new id. Its own commit, so it reverts on its own. The Přehrát
   button goes with this step: afterwards the sound belongs to the channel, and Android's own
   settings are where it is heard and changed.

The preview button is this design's own addition, not the artifact's: a one-way door deserves a
way to look through it first.

**The preview has to be honest, or the gate is worthless.** A work sound played through
`USAGE_ASSISTANCE_SONIFICATION` at the system volume is not what the same file sounds like posted
on a notification channel — different volume slider, different routing. So the preview plays
through a second set of attributes, `USAGE_NOTIFICATION`, and `snd_reminder.wav` is rendered
**without** the work sounds' master attenuation: the artifact's rule that work sounds sit well under
the phone's notifications is exactly what must not apply to the one sound that has to carry across
a room. The generator therefore takes a per-file level, not one global one.

There is a Settings section to put the button in: `SettingsScreen` has no Reminders section today,
only a warning line that appears when Android is blocking notifications. Step 1 adds one and moves
that warning into it.

### Phase 8

`SoundCue` is an interface the screens depend on; the `SoundPool` implementation, the ringer check
and the channel all live in `platform/`, which is exactly what Phase 8 replaces. `data/` is not
touched at all.

### Tests

Unit tests, by the project's usual habit of testing the decision and not the platform:

- the cue chosen for a completion: the last of the day's own tasks gives Den splněn, an overdue
  task never does, and a day still holding overdue work gives it anyway,
- the setting's gating (which cues each of the three levels allows),
- the streak's stepping and its 4-second reset,
- the generator's envelope maths, if it is cheap to pin — otherwise the files speak for themselves.

The `SoundPool` wrapper itself gets no test: it is a thin Android call, and a device test that
asserts a sound came out is not worth building.

### Documentation

`docs/design.md` has no sound section and its roadmap does not mention sound. Both get one, so the
spec and the app do not drift apart. Sound goes in the roadmap **inside Phase 6, "Switch and
polish"**, which is where the widget and the other polish already sit — it is not a phase of its
own, and CLAUDE.md's "don't start a later phase early" rule needs it to have a place in that table
rather than none.

The reminder channel's migration gets a line in the `Notifications` KDoc, because the next person
to want a new tone needs to know why `_v2` exists.

**Release:** the repo cuts a GitHub release per phase with the version bumped first. This ships as
**0.10** when the work sounds and the setting are in; the reminder's two steps can ride the same
release or the next one, depending on how long step 1 waits for his ear. Note that `main` is
currently behind the phone: 0.9 lives on the unmerged `claude/amazing-davinci-fd06ad`, and that
wants merging before any of this is released.

## Left to the builder

- The exact Kotlin shape of the cue table and how the generator is invoked from Gradle.
- Which CompositionLocal or constructor parameter carries `SoundCue` to the screens, following
  whatever the neighbouring code already does.
- String keys and wording for the Settings row, in `strings.xml`, in the app's existing voice.
- Whether the generator stays a unit test or becomes a real Gradle task, as long as a normal build
  does not rewrite the committed files.
- The order of the work-sound tasks among themselves. The reminder's two steps go last, in order.
