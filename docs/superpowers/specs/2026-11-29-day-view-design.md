# The Day view, and task lengths — Design

Nov 29, 2026 · for Olda's task app
Spec this serves: `docs/design.md` — the Look section's "Day view", the "Durations" section, and the
Motion section's "List ↔ Day" and "Dragging" lines.
Phases 1 to 4 are built. The List/Day switch has been on screen since Phase 1 with Day greyed out.

## Intent and why

Today has been showing half of itself since Phase 1.

`docs/design.md` describes Today as the same tasks in two views, switched at the top right, and the
Day half has never existed: a time grid from 08:00 to 20:00, blocks sized by how long each task
takes, free slots as dashed drop targets. `ViewSwitch.kt` says so out loud — Day is drawn, greyed,
and its comment explains that "the day view needs a length for every task, and nothing in the app
writes one yet".

That is still true. `TaskEntity.durationMinutes` was added in the first database version and has
never been written to. So this is really two things that only work together: **lengths**, and **the
grid that uses them**.

And Olda's answer on 29 November settles what the grid is for: **planning, with dragging**. Not a
picture of the day — a thing you move tasks around in. That is what makes free slots droppable
targets rather than decoration, and it is why lengths have to be real: "Free · 2 h 30" can only be
worked out if the app knows how long the things on either side of the gap take.

**Done when:** he can give a task a length three ways, see his day as a grid of blocks, drag an
undated task into a gap to schedule it, drag a scheduled one to a different time, and drag a
block's lower edge to make it longer.

## Goals

- **Plan by dragging.** Dropping a task into a gap is how it gets a time.
- **Lengths that are real**, set three ways — Olda asked for all three on 29 November: a row on task
  detail, a phrase in quick-add, and dragging a block's lower edge.
- **Gaps are first-class.** A free slot is a labelled, droppable thing, not blank space.
- **The same tasks as the List view**, always. Two views of one day, never two opinions about it.
- **Switching morphs.** `docs/design.md`'s Motion section asks for each row to become its block
  rather than the screen cutting between two layouts.

## Non-goals

- **A week or multi-day grid.** One day at a time; the week strip already picks which.
- **Dragging a task onto another day** — coming, but not in this half; see Dragging.
- **Google Calendar events in the grid.** Do-day is the calendar app and Phase 4b is where they meet.
- **Focus sessions as bands in the grid.** `docs/design.md` files that under Phase 5's "later ideas".
- **A Day view on Upcoming.** The switch lives on Today; Upcoming stays a list of days.
- **Editing anything but time and length in the grid.** Renaming, re-listing and the rest stay on
  task detail.
- **Lengths on a task row in the List view.** The mockups do not show one, and the List view is
  already dense.

## Anti-goals

It has failed, even if it technically works, if:

- **A drag loses a task, or moves the one next to the one he grabbed.** The grid is the only screen
  where a slip of the thumb rewrites data.
- **The grid and the List view disagree** about what is on the day. Two views, one truth.
- **Dragging fights scrolling.** A grid taller than the screen that cannot be scrolled without
  accidentally rescheduling something is worse than no grid.
- **A block is too small to grab.** A fifteen-minute task drawn to scale is a sliver.
- **Giving a task a length becomes a chore.** Most tasks will never have one, and the view has to
  stay useful for them.

## Constraints

- **No database change.** `durationMinutes: Int?` has been on `tasks` since version 1 and nothing
  writes it. Lengths are minutes, nullable, phone-only — Google Tasks has nowhere to put them.
- **A task without a length shows as a 30-minute block**, which `docs/design.md` fixes.
- Minimum SDK 29, Compose, Material 3, one `app` module, **no new libraries** — see Approaches.
- **`docs/design.md`'s Motion rules apply**: spring physics, most transitions 200–350 ms, and with
  Android's "Remove animations" on everything still works with simple fades. The project already
  has `LocalAnimationsEnabled` for exactly this.
- Touch targets at least 44 px, which collides with drawing short tasks to scale — see "How tall a
  block is".
- The hide-repeats chip is one choice shared by Today and Upcoming, and `docs/design.md` says the
  Day view inherits it.
- Code identifiers in English, user-facing strings in `res/values/strings.xml`, and `data/` free of
  `android.*` and of `Context`.

## Approaches

### How it is built: one sensible way

**Hand-rolled Compose.** There is no calendar-grid library that would produce this look, and the
three things that matter — free slots as drop targets, the lower-edge resize, and the morph from
row to block — are all bespoke whatever is underneath. A library would be fought with rather than
used, and `CLAUDE.md` requires asking before adding one. Dropped without a second look.

### How it is cut up: Olda picked two halves on 29 November

| Approach | What you get | Trade-off | Verdict |
| --- | --- | --- | --- |
| One go | One design, one plan, around twenty tasks | Nothing on his phone until near the end, and no chance to be surprised by block sizes until it is all built | Rejected |
| **Two halves: lengths, then the grid** | Lengths land in a sitting and start populating real data; the grid arrives with something to draw | The first half is mostly invisible — see below | **Picked** |
| Grid first, read-only, lengths later | Something to look at soonest | Every block is 30 minutes and every gap is wrong, so the thing he asked for — planning — is exactly what it cannot do | Rejected |

**Being straight about the first half:** its payoff is *data*, not screen. The mockups do not put a
length on a List row, and this design does not add one, so after half one the only visible changes
are a Length row on task detail and a length chip in quick-add. What it buys is that by the time
the grid lands, his real tasks already have real lengths — and a week of giving things lengths will
teach him more about what the grid should look like than any amount of planning would.

## How it works

### Half one: lengths

Three ways in, as Olda asked for on 29 November.

**A Length row on task detail**, beside Repeat, opening the same shape of picker the repeat row
uses: None, 15 min, 30 min, 45 min, 1 hour, 1½ hours, 2 hours, and Custom for anything else. None
is the default and clears it.

**A phrase in quick-add.** The Phase 2 parser already folds dates, times, lists, tags and repeats
out of a typed line; this adds lengths in both languages, highlighted and removable like every
other recognised part:

| He types | It understands |
| --- | --- |
| `na 45 minut`, `na 45 min` | 45 minutes |
| `na 2 hodiny`, `na 3 hodiny` | 120, 180 |
| `na půl hodiny`, `na hodinu a půl` | 30, 90 |
| `for 45 minutes`, `for 45 min` | 45 |
| `for an hour`, `for two hours` | 60, 120 |
| `for half an hour` | 30 |

**Bare `na hodinu` is deliberately not recognised.** Olda's call on 29 November: drop the vague
ones. *Hodina* is two words in one — an hour, and a lesson — so `jít na hodinu klavíru`,
`pohlídat děti na hodinu` and `přesunout na hodinu H` are all ordinary Czech that this would have
eaten words out of. Every Czech form that stays carries an explicit quantity: a number, or *půl*.
`na hodinu a půl` is matched as the whole phrase and must be tried before anything shorter, the way
`RecurrencePatterns` already sorts its weekdays longest-first.

English keeps `for an hour`, because *hour* has no second meaning to collide with. The asymmetry is
in the languages, not in the rule.

Without diacritics too (`na pul hodiny`), as everything else in that parser is.

**The length chip in quick-add is tappable**, like the repeat chip beside it. Phase 3 learnt this
the hard way: a chip that appeared only once the parser found a value, and vanished when the value
was cleared, left nothing on screen to bring it back. So the chip is always there and is also how a
length is set without typing one — which makes it a fourth way in rather than three. That is
additive, and it is the pattern the sheet already uses.

**Dragging a block's lower edge**, which belongs to the grid and so arrives in half two.

### Half two: the grid

What the mockups show, read back so a builder who cannot see them can build from this.

```
Today  Mon 23 Nov                      [ List |·Day·| ]
Mo 23   Tu 24   We 25   Th 26   Fr 27   Sa 28   Su 29
2 of 7 done                              2 h 30 free
──▪▪──────▪───────┃14:10────────▪▪▪──             ← the day, in miniature
08    11      14       17      20

┌ Yest.  Zaplatit nájem                    Domov ○ ┐  ← overdue, above the grid
08 │ Ranní plán dne                          08:00
   │
10 │ Review Q4 report draft      10:30-11:30 · Práce
12 │
   ●─────────────────────────────────────── 14:10    ← the now line
14 │
   │ Zavolat na úřad             15:00-15:30 · Práce
16 ┆ Free · 2 h 30            drop a task here    ┆  ← dashed
   │
18 │ Gym — nohy                  18:00-19:30 · Zdraví
20 │
Anytime · drag into free time                        ← the undated strip
  ● Nakoupit na víkend      ● Přečíst kapitolu 4
Tomorrow · Tue 24                          3 tasks ›
```

**The grid itself.** Hours down the left, labelled every two. A task with a time is a block at that
time, as tall as it is long, tinted and outlined in its list's colour, showing its range and its
list. A task that is done still appears, quietly — struck through and dimmed, as "Ranní plán dne"
is in the mockups — because a day with its finished work erased is not a picture of the day.

**It runs 08:00 to 20:00, and stretches when it has to.** A task at 06:30 or one running to 22:00
would otherwise be invisible or clipped, which is the "grid and list disagree" anti-goal. The grid
spans from the earlier of 08:00 and the first task to the later of 20:00 and the last task's end.

**It fits the screen. It does not scroll.** An earlier draft of this document said it scrolled, and
that was wrong: the mockups show the whole day, the Anytime strip and the Tomorrow row together on
one screen, and they are right. A grid that scrolled would put the strip he drags *from* twelve
hours away from the gap he wants to drop into, and the core gesture would need the grid to
auto-scroll while his thumb is at the edge — which is both fiddly and the "dragging fights
scrolling" anti-goal arriving by another door.

The cost is that the day is compressed: an hour is a small number of pixels and a block is about
one line of text tall. That is what the mockups draw, and it is the right trade for a view whose
job is the *shape* of a day — where the crowding is, where the gaps are — with the exact times
written on each block for when the shape is not enough.

**Free slots** are the gaps between blocks inside that range, drawn dashed and labelled with their
length and "drop a task here". A gap shorter than 15 minutes is left as plain space: it is not
worth offering, and a slot too small to hit is a worse promise than none.

**Overdue sits above the grid**, as a tinted banner, because it has no place on today's clock and
burying it is what the Phase 3 hide-repeats work was careful not to do.

**The day's untimed tasks sit below it** under "Anytime · drag into free time", as chips in their
list's colour. That strip is the source: it is what he drags *from* to schedule something.

**"Untimed", not "undated"** — these are tasks dated this day that have no time yet, which is
exactly the List view's own "Anytime" section and exactly the two chips in the mockups. Not every
undated task in the app: that would put rows in the Day view that the List view does not show,
which is the "two views, one truth" anti-goal, and it would pour most of the Inbox into a strip
with no natural end. So a drop out of that strip sets a time and nothing else; the task was already
on this day.

**The bar under the week strip changes meaning.** In List view it is the split across lists; in Day
view it becomes the day in miniature — the same hours compressed to one line, each task a mark in
its list's colour, with the now marker on it.

### "2 h 30 free"

The glance line carries it in both views in the mockups, and the Phase 1 look plan parked it in so
many words: free time could not be computed without lengths. Lengths arrive here, so it does too —
which means **half one ends with something visible after all**, since the number needs lengths and
not the grid.

What counts as taken:

- **Anything on the day that has a time**, using its length, or half an hour when it has none.
- **Done tasks count as taken.** An hour spent this morning is not free time this afternoon.
- **Hidden repeats count as taken**, which keeps Phase 3's promise that the chip "changes which
  rows are listed and nothing that counts a day". Flipping it must not change where the free time
  is, or the number and the dashed slots would both move for a reason that is not about the day.
- Measured over the grid's own window — 08:00 to 20:00, stretched if a task falls outside it — so
  the number and the dashed slots in the grid are computed once and always agree.

### Hidden repeats in the grid

Phase 3 promised that hiding repeats never makes anything disappear silently, and in a grid a
hidden block would leave a hole that reads as free time. So hidden repeats **still occupy their
time**: no dashed slot appears where one sits, and the folded "3 repeats hidden" row moves down
beside the Anytime strip, where it keeps counting them and a tap still shows them.

### Dragging

**Long-press to lift.** A press-and-move would fight the grid's own scrolling, which is an
anti-goal outright. A long press lifts the block with a shadow and a haptic tick, the way
`docs/design.md`'s Motion section describes.

**Dropping sets the time.** The block follows his thumb; free slots under it light up. On release
the task's `dueMinute` becomes the dropped position, snapped to five minutes, and its date becomes
the day the grid is showing. Dragging a chip out of the Anytime strip is the same gesture and the
same result — that is how an undated task gets scheduled.

**Dropping on top of something is allowed.** Two tasks at the same time are drawn side by side at
half width. Refusing the drop would be the app telling him he cannot plan to do two things at once,
which is not its business.

**A drag can be abandoned.** Dropping outside the grid, or pressing back mid-drag, returns the
block to where it was and changes nothing.

**And a drop can be undone.** Every reschedule and every resize offers an undo, the way ticking a
task off already does — `CompletionUndo` and `rememberCompletionUndo` are the pattern, and the
previous date, time and length are what get put back. This is not optional politeness: the grid is
the only screen in this app where a slip of the thumb rewrites data, "a slip of the thumb rewrites
data" is an anti-goal above, and without it the only way back is opening task detail and
remembering what the time used to be. **My call, not Olda's** — the anti-goal and the existing
pattern between them make it the obvious answer, but it is extra plumbing and he may disagree.

**Dropping on another day is not in this half.** `docs/design.md`'s Motion section does say "a task
dragged to another day or into a free slot", and the week strip sits right above the grid already
being a target per day — so it is clearly coming. It is left out here because it writes a different
field, needs hit-testing outside the grid, and would have to decide what happens to a task's time
when its day changes. **My call**: get the grid into daily use first, then add it knowing how he
actually drags.

**The lower edge resizes.** A block carries a grab handle on its bottom edge; dragging it sets
`durationMinutes`, snapped to five minutes, with a floor of five. This is the third way in to a
length, and the one the grid invites.

### How tall a block is

At a legible scale a fifteen-minute task is a sliver, and the 44 px touch-target rule and
"sized by duration" cannot both hold for short tasks.

**Blocks are drawn to scale with a floor.** Nothing is drawn shorter than one line of text, so
everything can be grabbed, dragged and resized; the label always carries the true range
("15:00–15:15"), so the block never lies about what it is. Below that the picture is approximate
and the text is exact, which is the right way round: the grid is for seeing the shape of a day, and
the numbers are there when the shape is not enough.

**A floored block keeps its true start.** Two fifteen-minute tasks at 08:00 and 08:15 both floor to
one line and so overlap; they are then laid out side by side, exactly as two genuinely overlapping
tasks are. The alternative — pushing the later one down — would unpin the grid from its own hour
ruler, which is the one thing a time grid must not do.

### Switching between the views

`docs/design.md` asks for a morph: each row becomes its block rather than the screen cutting. The
switch becomes live — it is already drawn and already has its greyed-out state and its strings — and
the chosen view is remembered, as the hide-repeats choice is, so Today opens the way he left it.

The hide-repeats chip applies to both views, and goes on doing what Phase 3 decided: it changes
which rows are listed and nothing that counts a day, so the glance line's "2 of 7 done" and the
week dots are untouched.

**The switch is shown on every day, not only today.** It is drawn today only when the day being
shown is today, because that slot also holds "Back to today" — so the two have to stop sharing it.
Day view works on any day the week strip picks; on a day that is not today the grid simply has no
now line. The chosen view is remembered across days and across restarts, as the hide-repeats choice
already is.

### What half one has to touch underneath

Lengths are a new column to write, and three places assume they are not:

- `TaskDao.updateEditable` has a fixed list of editable columns and `durationMinutes` is not on it,
  so an edit on task detail would silently drop it.
- `TaskRepository.add` takes no length, so quick-add could not set one.
- `TaskRepository.observeDay` filters `done = 0`, so "a done task still appears, quietly" in the
  grid needs a read that does not exist yet. Only `observeDoneCount` looks at done tasks by day.

None of it is a schema change — the column has been there since version 1.

With Android's "Remove animations" on, the morph becomes a fade and everything still works.

## What is left to the builder

- The exact scale in dp per hour, and the floor height for a block.
- The snap increment (five minutes is the intent; the exact feel is the builder's).
- Spring constants for the lift, the morph and the snap-back.
- Whether the miniature bar is its own component or a variant of the existing one.
- How the side-by-side layout divides three or more overlapping tasks.
- Whether the Anytime strip scrolls sideways or wraps.
- The wording of every string, and the test tags.
- Which file the grid is split across; it should be several small ones, as this project's UI is.

## The decisions Olda made (29 Nov)

1. **Planning, with dragging** — not a read-only picture of the day.
2. **All three ways of setting a length**: the detail row, quick-add, and dragging a block's edge.
3. **Two halves**: lengths first, then the grid.
4. **The look is settled** by the mockups he supplied, which this document transcribes.
5. **Drop the vague duration phrases.** Bare `na hodinu` is out, because *hodina* also means a
   lesson and his titles are full of it. Only forms carrying an explicit quantity stay.

## The calls I made, for him to check while reading

The builder check raised eight things the mockups and the conversation did not settle. These are
mine, not his, and each is argued where it appears above:

1. The grid **fits the screen and does not scroll** — this reverses what an earlier draft said, and
   the mockups are what reversed it.
2. The Anytime strip holds **this day's untimed tasks**, not every undated task in the app.
3. **"2 h 30 free" is in scope**, and lands in half one, because it needs lengths and not the grid.
4. **Done and hidden tasks count as time taken**, so flipping the repeats chip never moves the free
   time.
5. **Hidden repeats keep their place in the grid**; the folded row moves beside the Anytime strip.
6. Two short blocks that floor to the same height **sit side by side**, keeping their true starts.
7. The **switch shows on every day**, which means it stops sharing its slot with "Back to today".
8. The **length chip in quick-add is tappable**, like the repeat chip — a fourth way in, not three,
   and the pattern that sheet already uses.

And two the check raised that were his but that I have answered myself rather than hold the work up:
**a drop can be undone**, and **dragging onto another day waits** for the half after this one.
