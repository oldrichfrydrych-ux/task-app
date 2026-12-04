# Proposals, 3 Dec 2026: widgets, app icon, sounds, tablet and Windows

Made in a claude.ai chat with Olda on 3 December 2026, from this repo at `a19acbc`.

> **Status: two of the four are now built; the rest are still proposals.** Do not build the open
> ones from this file. When Olda picks one, write a spec in `docs/superpowers/specs/` and a plan in
> `docs/superpowers/plans/`, as `CLAUDE.md` says, and treat this file as input to that work. The
> part below each heading is kept as it was written on 3 December, including for what has since
> been built, because it is the record of what was proposed and what the trade-offs looked like
> before the decision.

## Where each one stands

| Area | State |
| --- | --- |
| **Sounds** | **Built and released in 0.10**, 3 December. All six work sounds went in, the streak stayed, the default is *Important only*, and reminders got the tone too. The spec is `docs/superpowers/specs/2026-12-03-sounds-design.md`, the plan `docs/superpowers/plans/2026-12-03-sounds.md`, and what shipped is in `docs/design.md` under *Sound*. |
| **App icon** | **Built**, 4 December: direction 1, the rail. In `docs/design.md` under *App icon*. The other three are still drawn in `assets/` and could be picked up instead. |
| Widgets | Open: which 2–3 of the eight he wants on his home screen, whether they are mainly for capturing or for an overview of the day, and whether they follow the app theme and dark mode. The theming spec lists the widget as a non-goal. |
| Tablet / Windows | Open: whether to do the tablet layout first, as a step towards Phase 8. |

## Where things are

The live designs are private to Olda. Only he can open these links:

- Widget canvas: https://claude.ai/artifact/6L982eny3JK2n7wUYiCDPD
- App icon canvas: https://claude.ai/artifact/RBnRAJ69qB63Y7vv3L2KBG
- Sound profile, playable: https://claude.ai/artifact/G1KHV81jQ4dEZMAXvSK2o9

Copies in `assets/`:

| File | What it is |
| --- | --- |
| `widgets-home-1.png`, `widgets-home-2.png` | All eight widgets on two phone home screens, actual size at 2× |
| `icons-overview.png` | The four icon directions, in colour and as a themed (monochrome) icon |
| `icon-N-*.svg` | Each icon on the 108 dp adaptive canvas, background and foreground together |
| `icon-N-*-mono.svg` | Each icon's monochrome layer. Only alpha matters; ticks and the plus are cut-outs. |
| `sound-profile.html` | The sound profile. Open it in a browser and tap the rings to hear each sound. Its `SOUNDS` array holds the exact notes. |

## 1. Home-screen widgets (roadmap Phase 6)

All eight are drawn in the Paper theme's light half: Manrope, rings in each list's own colour, the
coral add button, and 22 dp corners. Sizes are for a 390 dp wide phone.

| Widget | Size | Shows | Taps |
| --- | --- | --- | --- |
| Quick add | 4×1 | Dark ink pill (`#1F1B17`), "What needs doing?", a sample sentence and a coral + | Anywhere: opens the quick-add sheet. This is Phase 6's "quick-add from anywhere". |
| Today | 4×4 | Header with date and +; the glance bar, "2 of 7 done" and "8 h 15 free"; rail rows with overdue first, times, the Now line and repeat marks; about five rows | Ring: complete. Row: task detail. +: quick-add. |
| Today at a glance | 2×2 | Weekday, a big date, the glance bar, the done count and the next task | Opens Today |
| Next up | 4×1 | Ring, "Next · 14:00 · in 3 h 30", title, list and length | Ring: complete. Rest: task detail. |
| Day at a glance | 4×2 | 8–20 axis with blocks in list colours, a dashed free slot ("Free · 3 h 30"), the now marker, and the next task under it | Opens Today in Day view |
| Week | 4×1 | Seven days, today as the ink pill, list dots, weekend dimmed (same as `WeekStrip`) | Day: opens Today on that day |
| Inbox | 2×2 | Count, first three items, "+2 more" | +: quick-add into Inbox |
| Single list | 2×2 | A list chosen when the widget is placed: colour dot, name, open count, first three tasks | +: quick-add into that list |

What showed when all eight were seen together:

- **Four coral + buttons on one screen compete.** When Quick add is on the screen, the other widgets
  should drop their + or make it a quiet outline.
- **Today at a glance, Next up and Day at a glance overlap heavily.** On the sample screen,
  "14:00 Zavolat na úřad" appears in three of them. Probably only one belongs on a home screen.

Notes for building:

- **Refresh** on every task change and when the app opens. Do not rely on periodic updates: ColorOS
  throttles background work on Olda's phone (see Reminders and Sync in `docs/design.md`).
- **Completing from a widget** goes through the same path as ticking on screen, so a repeating task
  creates its next occurrence, the same way the notification's Done does.
- **Technology:** Do-day (Olda's calendar app) chose classic `RemoteViews` layouts with small drawn
  decorations, not Glance. Matching that keeps the two apps alike and adds no library. Glance would be
  a new dependency, and `CLAUDE.md` says to ask Olda first.
- **Theme:** the theming spec (`2026-11-30-theming-design.md`) rules the widget out of theming. The
  designs are Paper light only.
- **No focus widget** until Phase 5.

## 2. App icon

**Today the app still has Android Studio's default robot.** That is `ic_launcher_foreground.xml`
plus the green grid in `ic_launcher_background.xml`. `mipmap-anydpi/ic_launcher.xml` also uses the
foreground as the monochrome layer, so the themed icon shows the robot too.

| # | Direction | Background | Idea | Trade-off |
| --- | --- | --- | --- | --- |
| 1 | Rail (`icon-1-rail`) | Paper `#FAF7F3` | The Today screen in miniature: a rail with three rings in list colours (blue done with a tick, orange and green open) and three title bars | The most "this app"; the most detail at 32 px |
| 2 | Ring (`icon-2-ring`) | Coral `#E2502A` | A thick paper ring whose tick breaks out through a gap at the top right | Reads best at small sizes and stands out in a dock; a tick in a circle is common among task apps |
| 3 | Add (`icon-3-add`) | Ink `#1F1B17` | The coral + from the bottom bar, with a faint ring around it | Says "capture fast"; could pass for a generic add button |
| 4 | Four rings (`icon-4-mosaic`) | Paper `#FAF7F3` | 2×2 rings in list colours, one done | Colourful and related to the Lists tab icon; less specific than the rail |

Geometry: every SVG uses the 108×108 adaptive canvas, with the shapes that matter inside the safe zone
(a circle of radius 33 around the centre). The visible area under any mask is the central 72×72.

To implement the chosen one:

- **Background:** a solid colour in `ic_launcher_background.xml`.
- **Foreground:** a vector drawable converted from the SVG's shapes.
- **Monochrome:** a new `ic_launcher_monochrome.xml`. VectorDrawable has no masks, so the cut-out tick
  or plus becomes filled outline paths with `fillType="evenOdd"`.
- **Adaptive icon files:** point `mipmap-anydpi/ic_launcher.xml` and `ic_launcher_round.xml` at the
  monochrome layer.
- **Old bitmaps:** with `minSdk 29` the `mipmap-*dpi` WebP fallbacks are never used. Ask Olda whether
  to regenerate them or remove them.

The app's name is still open in `docs/design.md`; `app_name` is "Tasks".

## 3. Sound profile

Soft mallet tones, somewhere between a marimba and glass, all from one key (D major pentatonic):
short, quiet, and only where something actually happened.

Principles:

- **One key.** All pitches come from D major pentatonic, so the sounds belong together and never clash, even when they overlap.
- **Up is forward, down is back.** Done and Added rise; Undo and Deleted fall.
- **Shorter than the motion.** Work sounds stay under 250 ms, like the springs. Nothing waits for a sound to finish.
- **The sound lands on the moment.** Done plays when the ring fills, not when the row folds away. Added plays when the task lands in its list.
- **Quieter than the phone.** Clearly quieter than system notifications. In silent or vibrate mode, haptics only.
- **Streak (optional).** Each Done within 4 s of the last plays its second note one step higher, up to four steps.

| Sound | When | Length | Level | Haptic | Notes |
| --- | --- | --- | --- | --- | --- |
| Done | A task's ring fills | 250 ms | Important | CONFIRM | Mallet A5, then D6 at 70 ms |
| Day complete | The day's last task, instead of Done | 700 ms | Important | CONFIRM | Mallet D5, F♯5, A5 every 70 ms, then a bell on D6 |
| Added | The task lands after quick-add closes | 140 ms | All | none | Sine glide D5→A5 over 70 ms |
| Undo | Undo tapped in the snackbar | 200 ms | All | none | Mallet D6, then A5, softer |
| Deleted | A confirmed delete of a task, list or heading | 160 ms | All | none | Sine glide 220→110 Hz plus a low-passed noise thump |
| Block drop | A block snaps into a free slot in Day view | 40 ms | All | short tick | Mallet A6, very short, plus a click |
| Reminder | At the task's time, or 08:00 for a dated task with no time | 1.2 s | Notification channel | channel vibration | Mallet A5, D6, A5, then a bell on E6 |
| Focus start | Pomodoro or stopwatch starts (Phase 5) | 1 s | Important | none | Soft pad: D5 and A5 swelling in |
| Focus end | 25 minutes of focus end, even with the screen off (Phase 5) | 2 s | Important | long vibration | Bells A5 and D6 together |
| Break end | The break is over (Phase 5) | 900 ms | Important | double vibration | Mallet A5 twice, then a bell on E6 |

How the timbres are built (the exact events are in `assets/sound-profile.html`):

- **Mallet:** sine partials at ×1, ×2, ×3 and ×4, amplitudes 1, 0.2, 0.07 and 0.03, decaying in d, d/2, d/3 and d/4. Attack 4 ms, exponential decay.
- **Bell:** partials at ×1, ×2.76, ×5.4 and ×0.5, amplitudes 1, 0.22, 0.07 and 0.12, decaying in d, 0.45d, 0.25d and 0.8d.
- **Glide:** a sine with an exponential pitch ramp. **Pad:** sine plus a triangle at ×1.003 with a slow attack. **Thump:** white noise through a low-pass filter.

**Setting:** Settings → Sounds offers All, Important only (the default) and Off. The reminder follows
its notification channel, which the system controls.

**Silent on purpose:** typing and highlights in quick-add, switching tabs, opening a task, scrolling
and pull-to-refresh, sync, snooze from the notification, errors (the text reports them), and lifting
a block in Day view (haptic only).

Notes for building:

- **Playback:** `SoundPool` with `USAGE_ASSISTANCE_SONIFICATION`, loaded when the app starts. Files go
  in `res/raw` as `.ogg`, mono 48 kHz, each under about 20 KB. It is part of Android: no new library
  and no new permission.
- **Keep the core free of Android:** the UI calls a small `SoundCue` interface, and the `SoundPool`
  implementation lives in `platform/`.
- **The reminder needs a new channel.** The `reminders` channel already exists on Olda's phone with the
  default sound, and Android does not let an app change a channel's sound after it is created. A new
  sound means a new channel id (for example `reminders_v2`) and deleting the old channel.
- **Focus end** must play with the screen off, so it goes through its own "Focus" notification
  channel, not `SoundPool` (Phase 5).
- **Haptics:** `CONFIRM` needs Android 11 (API 30); on Android 10 fall back to a plain click. Day view
  already uses a long-press haptic on lift.
- **Silent mode:** check the ringer mode before each sound. When it is silent or vibrate, play the
  haptic only.
- **The `.ogg` files do not exist yet.** Render them from the recipe above, for example with a short
  numpy script, once Olda has picked the sounds.

## 4. Tablet and Windows: how hard

Checked against this repo on 3 December:

- **No `screenOrientation` lock.** The app already installs and runs on a tablet, as a stretched phone.
- **No window size classes anywhere.** Three files use `BoxWithConstraints`.
- **11 files outside `platform/` import `android.*`,** mostly UI date and time formatting and `Context`.
- **255 `R.string` references.**
- **The core is already free of Android,** and `DataLayerIsPlatformFreeTest` enforces it. Room has
  Kotlin Multiplatform support and Ktor is multiplatform.
- **About 18,000 lines of Kotlin.**

**Tablet, about 1–2 weekends.** The work is a wide layout: the task list and task detail side by
side, Today's List and Day views together, and a navigation rail instead of the bottom pill. Material's
adaptive library would help but is a new dependency (ask first). It can be done without it.

**Windows is Phase 8, 3–5 weekends,** as the roadmap says.

- **Moving:** split into a shared module plus Android and desktop modules, move the strings to Compose
  Multiplatform resources (mechanical work), and port the 11 UI files.
- **New:** Google sign-in through the browser, sync on a timer instead of WorkManager, reminders as
  Windows notifications, a wide-window layout, and an installer.

**Suggested order:** the tablet layout first. The wide layout is shared, so it does half of the
Windows UI work early, on a device where everything else already works.
