# Theming — six looks and a custom one

Nov 30, 2026 · design agreed with Olda in conversation, before any code.

## Intent and why

The app has one look — the warm "rail" direction chosen on 23 November — in a light and a dark
shade. Olda wants more than that: *"complex, yet intuitive — something that will diametrically
change the look, but nothing that will break the idea of the design."*

So a **theme** here is a set of colours, and only colours. The layout, the rail, the ink pill on
the chosen day, the ring checkboxes, the glance bar, the floating bottom pill, Manrope and the
rounded corners are the same in every theme. Swapping the paper, the ink, the lines and the accent
turns out to be enough to make it feel like a different app, which is exactly the brief: a big
change in feel, none in habit.

Five themes ship with the app, and a sixth — **Custom** — lets Olda set each colour himself.

He saw all five drawn as the same Today screen on 30 November (mockups kept in
`.superpowers/brainstorm/1665-1796066270/content/themes-v2.html`) and approved them as a set.

## Goals, non-goals, anti-goals

**Goals**

- Six themes in Settings: Paper (today's look), Sepia, Mist, Forest, Carbon, Custom.
- Switching is one tap and takes effect at once, with no restart.
- Custom lets him set seven named colours — paper, card, ink, quiet ink, lines, accent, bar — for
  light and for dark, starting from whichever theme is closest.
- Every built-in theme keeps text readable: 4.5:1 for body text, enforced by a test, not by eye.
- The choice survives a backup and restore.

**Non-goals**

- Dynamic colour (Material You, wallpaper colours). Olda ruled it out in Phase 0 and that stands.
- Themes that change layout, spacing, corner radius or typeface. A theme is colours.
- More than one saved custom theme. One is what he asked for; see *Approaches* for what it would
  take to add more later.
- Per-screen themes, scheduled themes, or a theme that follows the time of day.
- Theming the notification, the widget or anything outside the app's own windows.
  **Reversed for the widgets on 6 December 2026** (see `2026-12-06-widgets-and-capture-design.md`):
  Do-day switches its own widgets with the theme, so a permanently light Tasks widget sitting beside
  them reads as a bug rather than as a decision. The widgets map this spec's colour roles to the
  `Int` colours `RemoteViews` takes and hold no colour of their own, which is why it cost one small
  file rather than the thirty-screen edit the anti-goals rule out. The notification stays ruled out:
  Android tints a small icon itself and throws the colour away.

**Anti-goals** (the work fails even if it technically works)

- A list's colour changes because a theme was switched. Olda decided on 30 November: his list
  colours are his, and no theme touches them.
- A theme that makes something unreadable — grey times on grey paper — and nothing warns him.
- Thirty screen files edited to make this work. The look has to stay changeable from one place.
- The app opening in the wrong theme for a frame and then flipping.

## Constraints

- Kotlin, Jetpack Compose, Material 3, one `app` module. No new library and no new permission
  (CLAUDE.md: ask first).
- **No `@Entity` change and no migration.** The schema is at version 4 (`AppContainer` registers
  `MIGRATION_1_2`, `MIGRATION_2_3`, `MIGRATION_3_4`), there is no destructive-migration fallback,
  and Olda's real tasks are in that database. Theming adds no migration: it writes rows into the
  settings table that already exists.
- `data/` stays free of `android.*`, `Context` **and Compose**, for Phase 8. `DataLayerIsPlatformFreeTest`
  guards the first two; the Compose rule is why `PriorityColors` lives in `ui/theme/` while its
  storage key lives in `SettingsRepository`. Theming follows the same split.
- User-facing text only in `res/values/strings.xml`; code identifiers in English.
- Minimum SDK 29. Small files, one job each.
- Tests first: `gradlew.bat testDebugUnitTest`, and with the phone connected
  `gradlew.bat connectedDebugAndroidTest`. Device tests uninstall the app, so back up
  `databases/tasks.db` with `adb exec-out run-as` before running them.
- Every animation still collapses to nothing when `LocalAnimationsEnabled` is false.

## Approaches

Olda picked **A** on 30 November.

| Approach | What you get | Trade-off | Verdict |
| --- | --- | --- | --- |
| **A. Themes in code, the choice in the settings table** | Five palettes as Kotlin values beside the existing `Color.kt`; the chosen theme and Custom's colours as settings keys, where the priority colours already live. No schema change; the backup covers it for free; screens are untouched. | One custom theme, not several | **Picked** |
| B. Themes as rows in the database | A `themes` table seeded with the five; Custom is just a row, so he could keep several, name them, duplicate them | A migration on the database holding his real tasks — the one genuinely risky move in this app — plus a list/rename/delete screen for something he did not ask for | Rejected |
| C. Ten hand-written Material colour schemes | Nothing to abstract; each theme reads as a literal block of colours | Cannot express Custom, which is assembled while the app runs, so A would be needed anyway | Dropped |
| D. Our own colour vocabulary (`paper`, `ink`, `lines`) replacing Material's roles everywhere | Names that match how the themes are described | Thirty screen files and their tests edited for no visible change | Dropped |

A stays open to B: a themes table and a five-in-code list can coexist if one custom theme ever
stops being enough.

## The design

### What a theme is

Seven colours Olda can set, per mode:

| Role | What it paints | Material role it feeds |
| --- | --- | --- |
| `paper` | the background behind everything | `background`, `surfaceVariant` |
| `card` | surfaces sitting on the paper: the Tomorrow row, the Lists tiles, dialogs | `surface` |
| `ink` | titles and body text | `onBackground`, `onSurface` |
| `quietInk` | times, list names, counts, secondary text | `onSurfaceVariant`, `outline` |
| `lines` | the rail, the day grid, dividers | `outlineVariant` |
| `accent` | the add button, and the now line | `primary` |
| `bar` | the floating bottom pill | `BottomBarColors.container` |

An eighth, `error`, is part of a palette but is **not** offered in the Custom editor: it paints
every Delete button, the sync-failure line and the contrast warning, and a red that cannot be read
is worse than a red he did not choose. Each theme states its own; Custom inherits it from the
theme it was seeded from.

Six more are **derived**, so Custom never asks him for a colour he cannot picture:

| Derived | Rule |
| --- | --- |
| `onAccent` (the `+` glyph) | white, unless white falls below 3.0:1 on `accent`, and then `#121212` |
| `nowLine` | `accent` |
| `nowLineText` | `accent` shifted towards black (light half) or white (dark half) until it clears 4.5:1 on `paper` — the existing `textShade` machinery |
| `barSelectedPill` | `bar` mixed 12% towards `onBar` |
| `onBar` (selected tab) | whichever of `ink` and `paper` contrasts more with `bar` |
| `onBarUnselected` | `onBar` mixed 45% towards `bar` |

The five built-in themes state all fourteen values explicitly rather than deriving six of them, so
they look deliberate rather than computed. The derivation rules exist for Custom.

### The rest of Material's colours

`Theme.kt` today sets 14 of Material 3's ~49 colour roles and lets the library's own baseline fill
the rest. That is invisible with one warm palette and fatal with five: the app has twelve bottom
sheets (quick-add among them) on `surfaceContainerLow`, six dialogs on `surfaceContainerHigh`,
snackbars on `inverseSurface` and ten uses of `error`, and none of those call sites names a colour.
Left to the baseline, Carbon would open a near-white quick-add sheet with near-white text on it.

So a palette fills them too, by derivation rather than by hand — the ramp runs from the paper
through the card and on past it, because in every theme the card is a step up from the paper:

| Material role | Rule |
| --- | --- |
| `surfaceContainerLowest`, `surfaceDim` | `paper` |
| `surfaceContainerLow` (sheets) | `paper` mixed 50% towards `card` |
| `surfaceContainer` | `card` |
| `surfaceContainerHigh` (dialogs) | `card` mixed 6% towards `ink` |
| `surfaceContainerHighest`, `surfaceBright` | `card` mixed 12% towards `ink` |
| `inverseSurface` / `inverseOnSurface` | `ink` / `paper` |
| `onPrimary`, `onSecondary`, `onTertiary` | the `onAccent` rule, applied to that colour |
| `onError` | **not** that rule: whichever of white and near-black has more contrast. A Delete button's label is body text, and the `onAccent` rule guarantees only 3:1. Built this way on 30 November and recorded here so nobody corrects the code back to the table. |
| `errorContainer`, `primaryContainer`, … | the colour mixed 85% towards `card`; the matching `on…` is `textShade` of it |
| `scrim` | black |

Checked: `ink` clears 9.2:1 on every derived container in all ten halves, and every theme's `error`
clears 6.6:1 on both its paper and its card.

**This changes Paper too**, which the rest of this document calls unchanged. Sheets and dialogs
today carry Material's faintly lavender baseline — `#F7F2FA` light, `#1D1B20` dark — on warm paper.
After this they are warm like everything else. It is a fix, it is small, and it is the one place
where "Paper is today's look" is not literally true.

### The five palettes

Every value below was checked with the app's own `contrastRatio` before being written down: body
text roles clear 4.5:1 against both the paper and the card they sit on, and the `+` glyph clears
3.0:1 on the accent, which is the threshold for a large glyph. (White on the existing coral add
button is 3.88:1, so 3.0 is the standard the shipped app already sets.)

**1 · Paper** — today's look, unchanged. It is in the table so the five read as one set, and so a
test can assert that choosing Paper produces exactly the colours in `docs/design.md`.

| Role | Light | Dark |
| --- | --- | --- |
| paper | `#FAF7F3` | `#1A1714` |
| card | `#FFFFFF` | `#24201C` |
| ink | `#1F1B17` | `#F4EFE9` |
| quietInk | `#6B6157` | `#BDB3A8` |
| lines | `#E2DAD0` | `#3A342E` |
| accent | `#E2502A` | `#E2502A` |
| onAccent | `#FFFFFF` (3.88:1) | `#FFFFFF` (3.88:1) |
| error | `#A32114` | `#FF9B8E` |
| bar | `#1F1B17` | `#2C2722` |
| nowLine / nowLineText | `#E0603F` / `#C63F22` | `#FF7A59` / `#FF8E70` |
| barSelectedPill / onBar / onBarUnselected | `#3A332C` / `#F4EFE9` / `#BDB3A8` | `#413A33` / `#F4EFE9` / `#BDB3A8` |

**2 · Sepia** — an old book: yellowed paper, brown ink, burnt orange.

| Role | Light | Dark |
| --- | --- | --- |
| paper | `#F2E7D0` | `#1C1610` |
| card | `#FBF4E4` | `#2A2117` |
| ink | `#3A2A16` | `#F3E6CE` |
| quietInk | `#6E5736` | `#C9B48A` |
| lines | `#DFCCA8` | `#3E3322` |
| accent | `#A3431C` | `#D2693C` |
| onAccent | `#FFFFFF` (6.22:1) | `#FFFFFF` (3.60:1) |
| error | `#9A1F12` | `#F2A08C` |
| bar | `#3A2A16` | `#2A2117` |
| nowLine / nowLineText | `#A3431C` / `#8A3614` | `#E07B4A` / `#EE8F60` |
| barSelectedPill / onBar / onBarUnselected | `#55401F` / `#F7EDD9` / `#BCA782` | `#3C3022` / `#F3E6CE` / `#C9B48A` |

**3 · Mist** — cool and quiet: cold grey-blue paper, navy ink, steel blue.

| Role | Light | Dark |
| --- | --- | --- |
| paper | `#EDF1F5` | `#10161D` |
| card | `#FFFFFF` | `#1A222C` |
| ink | `#17212E` | `#E6EDF4` |
| quietInk | `#55636F` | `#A8B4C0` |
| lines | `#D3DBE4` | `#2B3540` |
| accent | `#2F6F8F` | `#5BA6C9` |
| onAccent | `#FFFFFF` (5.54:1) | `#121212` (6.91:1) |
| error | `#A3201C` | `#FF9C98` |
| bar | `#17212E` | `#1A222C` |
| nowLine / nowLineText | `#2F6F8F` / `#1F5572` | `#5BA6C9` / `#7FC2E0` |
| barSelectedPill / onBar / onBarUnselected | `#2A3745` / `#EAF0F6` / `#9AA7B4` | `#28333F` / `#E6EDF4` / `#A8B4C0` |

**4 · Forest** — sage paper, almost black-green ink, amber.

| Role | Light | Dark |
| --- | --- | --- |
| paper | `#E8EDE4` | `#101710` |
| card | `#F6F9F2` | `#1A231B` |
| ink | `#16271B` | `#E7EFE4` |
| quietInk | `#4A5E4F` | `#AEBFAE` |
| lines | `#CBD8C6` | `#2A372B` |
| accent | `#B65A14` | `#E08A3C` |
| onAccent | `#FFFFFF` (4.71:1) | `#121212` (7.02:1) |
| error | `#9C2317` | `#F3A290` |
| bar | `#16271B` | `#1A231B` |
| nowLine / nowLineText | `#B65A14` / `#9B4C11` | `#E08A3C` / `#F0A463` |
| barSelectedPill / onBar / onBarUnselected | `#27402D` / `#EAF2E6` / `#9BAE9E` | `#293729` / `#E7EFE4` / `#AEBFAE` |

**5 · Carbon** — dark in both modes: graphite, white text, a lime accent. Its "light" half is dark
on purpose; that is the point of it.

| Role | Light | Dark |
| --- | --- | --- |
| paper | `#121416` | `#0B0C0D` |
| card | `#1C1F22` | `#15171A` |
| ink | `#ECEFF1` | `#ECEFF1` |
| quietInk | `#949DA4` | `#949DA4` |
| lines | `#2B3034` | `#24282B` |
| accent | `#C9F24A` | `#C9F24A` |
| onAccent | `#121212` (14.53:1) | `#121212` (14.53:1) |
| error | `#FF8E82` | `#FF8E82` |
| bar | `#1C1F22` | `#15171A` |
| nowLine / nowLineText | `#C9F24A` / `#C9F24A` | `#C9F24A` / `#C9F24A` |
| barSelectedPill / onBar / onBarUnselected | `#2E3338` / `#ECEFF1` / `#949DA4` | `#272B2E` / `#ECEFF1` / `#949DA4` |

### Light and dark still decide which half you see

A theme carries a light half and a dark half. Android's own light/dark setting keeps choosing
between them, inside whichever theme is on — so Paper's dark is the dark the app has today, Sepia's
dark is a brown-black, and Carbon is simply dark in both. Theming sits **inside** light/dark; it
does not replace it. Agreed with Olda on 30 November.

### List colours are untouched

Decided by Olda on 30 November, after the mockups of Sepia and Forest quietly retuned them. A
list's `colorHex`, a tag's colour and the three priority colours belong to the thing they name, not
to the theme. The consequence, accepted: Sepia and Forest look slightly less unified than their
mockups did, because a blue list stays blue on brown paper.

Two existing mechanisms carry this safely and need no change in behaviour:

- the ring on a task row is drawn in the raw colour;
- text in a list's colour goes through `textShade`, which already shifts it until it clears 4.5:1.

`textShade` currently judges that against two constants (`WarmBackgroundLight` and
`WarmSurfaceDark`) and picks its direction — mix towards black, or towards white — from a
`darkTheme` boolean. Both have to come from the live theme instead, and Carbon is why: its light
half is dark on purpose, so Android's light/dark flag stops being a usable proxy. Two rules replace
them, and together they leave Paper's shades bit-for-bit as they are:

- **Direction** comes from the paper's brightness, not from the system setting: a half whose paper
  is dark lightens the colour, a half whose paper is light darkens it. `TaskRow` and `ListsScreen`
  already decide "dark" this way (`MaterialTheme.colorScheme.background.luminance() < 0.5f`); this
  moves that judgement into the theme, where the rest of the app can share it.
- **The background judged against is the worst of the two the text can land on** — the paper and
  the card — which is what the two constants mean today: in Paper's light half the darker of them
  is the paper, and in its dark half the lighter is the card, exactly the pair `TextShade.kt` names.
  Generalising it keeps that and makes it true for the other four.

All twelve preset dark shades were checked against all five themes' dark cards, and against
Carbon's light card, and clear 4.5:1 — so the shortcut in `textShade` that returns a preset's own
dark value stays correct for every built-in theme. A Custom theme could break it with a pale card,
so the rule becomes: use the preset's dark value when it clears 4.5:1 against the background being
judged, otherwise compute the shift.

**A list colour is judged against the theme in force, not against all six.** `ColorPicker` shows
its two preview cards and its warning for the light and dark halves of the current theme — so under
Carbon it honestly shows two dark previews rather than pretending one is light. A colour vetted
under Paper can therefore be a poor choice under Sepia and he will not be warned again. Accepted:
the alternative is a picker that warns about five themes he is not looking at.

### Where it lives in the app

**Settings gains an Appearance section, above the existing Colours section.** A horizontally
scrolling row of six cards, each a small, live preview of the Today screen in that theme — paper,
two rail rows with rings, the now line and the bottom pill with its accent button — with the name
underneath and a ring around the one in force. Tapping one switches the app immediately.

Each preview is a small composable of its own — a rail row, a ring, the now line, the bar — but it
is wrapped in `AppTheme` with that theme's palette and takes every colour from it, so it cannot
drift away from the app the way a hand-copied set of hex values would. Drawing six real `TaskRow`s
at thumbnail width would exercise that row's width-adaptive layout for no gain.

**Each card is drawn in its own theme, whatever theme is on.** That is also the way out of a custom
theme made unreadable: Paper's card stays legible, so there is always something to tap.

**Tapping any card, Custom included, only switches the theme.** The editor is a separate row
beneath the cards — *Edit the custom theme* — so a curious tap on Custom is undone by a tap on
Paper, and nothing opens a screen he did not ask for. The row is always there; tapping it switches
to Custom if he is not on it already, because editing a theme you cannot see is pointless.

**Custom is seeded the first time it is switched to, from the theme that was in force
immediately before the tap** — not from whatever `theme.id` says afterwards, which by then is
already `custom`. Order matters: read the outgoing theme, write the fourteen custom keys, then
write `theme.id`.

**The editor** (its own screen):

- a live preview of the same mini Today screen at the top, following every change;
- a Light / Dark toggle choosing which half is being edited — the preview follows the toggle, so
  both halves can be set without touching the phone's own setting;
- seven rows, one per role, each with a swatch, its name and its hex, opening the colour picker;
- a "Start from…" row that re-seeds both halves from one of the five;
- a warning line, not a block, when ink or quiet ink falls below 4.5:1 on its own paper or card —
  the same choice `docs/design.md` already made for list colours: *"it warns but still allows it"*.

Every change writes straight through, with no Save button: the preview is the app, and a theme you
are looking at is already saved. Going back is how you leave; *Start from…* is how you undo.

**The picker's presets are the same role from the five themes**, not the twelve list colours. When
he is choosing a paper, five papers are useful and twelve saturated list colours are not. The hex
field stays, so any colour is still reachable.

**The first time Custom is opened** it is seeded from the theme currently in force, so he starts
from something that already works rather than from black on black.

### Storage

Settings keys, as `PriorityColors` does it — `data/` sees only strings:

| Key | Value |
| --- | --- |
| `theme.id` | `paper`, `sepia`, `mist`, `forest`, `carbon` or `custom`; absent means `paper` |
| `theme.custom.light.<role>` | `#RRGGBB` for each of the eight stated roles |
| `theme.custom.dark.<role>` | the same, for the dark half |

Sixteen keys: seeding writes all eight roles of each half, the seven he can edit plus the `error`
he cannot, so a custom theme is always complete rather than seven colours over somebody else's six.

A key that is absent or unreadable falls back to Paper's value for that role, so a half-finished
write or a value some later phase stored differently can never produce an invisible screen. Same
rule, same reason, as `PriorityColors.hexFor`.

The backup writes the whole database, and these are rows in it, so a restore brings the theme back
with everything else. Nothing extra to build. Google Tasks gets none of it.

### What has to change in the code

Small, and nearly all of it inside `ui/theme/`:

1. **`AppPalette`** — a new data class holding the thirteen colours of one mode, plus a `ThemePalette`
   pairing a light and a dark one. **`ThemeCatalog`** — the five, by id, with their names' string
   resources.
2. **`AppTheme`** gains a `palette: ThemePalette` parameter, defaulting to Paper, and builds the
   Material colour scheme — all of it, not fourteen roles of it — and `BottomBarColors` from it
   instead of from the file-level constants. Every screen keeps reading `MaterialTheme.colorScheme`
   and `LocalBottomBarColors`, so no screen file changes for this.
3. **`textShade`** takes the background to judge against and the direction to shift, instead of the
   two constants and a boolean. Three call sites (`TaskRow`, `ListsScreen`, `ColorPicker`) read
   them from a new `LocalTextBackgrounds` so they stay one-liners, and `SettingsScreen`'s priority
   swatch stops calling `isSystemInDarkTheme()` for the same reason Carbon breaks it.
4. **`MainActivity`** collects the theme the way it already collects the priority colours, and
   passes it to `AppTheme`.
5. **The system bars.** `MainActivity` calls `enableEdgeToEdge()` with no arguments, so Android
   paints the status and navigation icons from its own light/dark setting. Under Carbon in light
   mode that puts dark icons on near-black paper and the clock disappears. It takes a
   `SystemBarStyle` derived from the palette's paper instead. This is the app's own window, not the
   notification the non-goals rule out. (The widget was ruled out here too, and un-ruled on
   6 December; the widgets now take their colours from this spec's roles.)
6. **Settings**: the Appearance section, the editor screen, the picker's new preset source, and the
   strings for six theme names and seven role names.

### Motion

Switching a theme cross-fades the colours rather than cutting: the thirteen roles animate with
`AppMotion.effects()` (critically damped — colour must not overshoot), and jump when
`LocalAnimationsEnabled` is false, like everything else in the app. It is the last task in the plan
so it can be dropped without holding anything up.

## What is left to the builder

- File layout inside `ui/theme/` and `ui/settings/`, within "small files, one job each".
- Whether `ThemeCatalog` is a list or an enum, and how the id string maps to it.
- The exact shape of the preview composable shared by the six cards and the editor.
- Test names and placement, within the project's existing conventions.

## Calls made while writing this, for Olda to check

- **Custom is edited per mode, with a Light/Dark toggle**, rather than setting seven colours and
  having the app invent the other half. Deriving a dark paper from a light one is guesswork, and
  guesswork is what the preview would be showing him.
- **The warning never blocks.** It follows the rule the spec already set for list colours.
- **The `+` glyph is held to 3.0:1, not 4.5:1.** It is a large glyph, and white on the existing
  coral button is 3.88:1 — so holding the new themes to 4.5 would mean failing the look that
  already shipped.
- **The theme is read before the first frame.** The settings table is read once, blocking, in
  `onCreate`, so the app never opens in Paper and flips to Carbon a frame later. It is one row from
  a database the first screen is about to open anyway. If that ever shows up as a slower cold
  start, the fallback is to cache the id in a small platform-side file — but not before it is
  measured.

Added on 30 November, after a reviewer read this document cold:

- **Sheets and dialogs become warm in Paper too.** They carry Material's lavender-tinted defaults
  today. Filling the whole colour scheme is what keeps Carbon's quick-add sheet from being white,
  and it incidentally tidies Paper. See *The rest of Material's colours*.
- **The `+` glyph stays white wherever white reaches 3.0:1**, which is Paper, Sepia and Mist light,
  and goes near-black only where it does not — Carbon, Mist dark, Forest dark. A plain
  "most contrast wins" rule would have turned the shipped coral button's glyph black.
- **`error` is a theme's colour but not one Olda sets.** Eight stated roles, seven editable.
- **Tapping Custom switches to it; a separate row opens the editor.** Otherwise a curious tap
  would open a screen, and the seeding would read `custom` as the theme to copy from.
- **A list colour is judged readable against the theme in force**, not against all six.
- **The status bar icons follow the theme's paper**, so Carbon in light mode keeps its clock.
