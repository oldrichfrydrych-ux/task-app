# Backup to a file — Design

Nov 29, 2026 · for Olda's task app · a small change
Spec this serves: `docs/design.md`, the Phase 6 roadmap row ("backups"), and the three places that
say local-only data is "covered by the backup".

## Intent and why

`docs/design.md` says it three times and has never been true: "Tags, priorities and headings exist
only on the phone, so a backup to a file protects them." Phase 4 makes that urgent rather than
tidy. Once sync is on, Google holds the title, notes, date and done status of every task — and
holds **nothing else**. Tags, priorities, groups, headings, durations, repeat rules and the Inbox's
own structure exist in exactly one place: one SQLite file on one phone.

This is brought forward from Phase 6 deliberately, and Olda agreed to that on 29 November. The
week-long sync trial is precisely when his local-only data is most exposed, and this session has
already uninstalled the app off his phone some thirty times running device tests.

**Done when:** he can write a copy of everything to a file he chooses, and put it back.

## Goals

- **One file, everything in it** — tasks, lists, groups, headings, tags, settings. There is no
  reason to copy less than all of it.
- **He chooses where it lands** — Drive, Downloads, a memory card.
- **It can be put back.** A backup that cannot be restored is theatre.
- **A corrupt or wrong file is refused**, loudly, before it touches his data.

## Non-goals

- **Automatic backups.** Olda picked the button first on 29 November. The automatic version is
  built on this one's machinery and can follow.
- **A readable export.** See Approaches.
- **Restoring part of a backup** — one task, one list. All or nothing.
- **Anything off the phone by itself.** The app writes where he points it and no further.

## Anti-goals

It has failed, even if it technically works, if:

- **A backup is quietly incomplete.** A file that looks right and is missing his last few changes
  is worse than no file, because he would trust it.
- **A restore eats the data it was meant to protect.** Replacing a live database is the one
  genuinely dangerous thing here.
- **It needs a storage permission.** Android has not needed one for this in years.

## Constraints

- Minimum SDK 29, so no `VACUUM INTO` (SQLite 3.27+; API 29 ships 3.22). The copy is a file copy.
- **The database keeps recent writes in a side file (`-wal`).** On his phone that file was 24 kB
  against a 102 kB database — a naive copy of the main file alone would have missed a great deal.
- `data/` stays free of `android.*` and of `Context`, as `CLAUDE.md` requires.
- Room validates the schema it opens. A backup from a *newer* version of the app cannot be opened
  by an older one, so that case is refused rather than attempted.

## Approaches

| Approach | What you get | Trade-off | Verdict |
| --- | --- | --- | --- |
| **A. Copy the database file** | Perfect fidelity with almost no code. An old backup opens in a newer app because Room's migrations already run on open — and those migrations are tested | Opaque: he cannot read it or edit it outside the app | **Picked** |
| B. A readable JSON export | He could open it, inspect it, keep it in version control | A serialiser for seven tables, kept permanently in step with the schema, plus its own import path and its own migration story. Against the anti-goal about the codebase outgrowing what we can follow | Rejected |
| C. Android's own auto-backup | Free | Already on (`allowBackup="true"`) and exactly the thing that has never protected him: it is invisible, unverifiable, and tied to a Google account's backup quota | Rejected |

Picked A, which is also the only one where "did it work?" has a checkable answer.

## How it works

### Backing up

Settings → **Back up now**:

1. **Flush the side file first.** `PRAGMA wal_checkpoint(TRUNCATE)` moves every pending write into
   the main database file. This is the whole reason a single-file backup is correct, and skipping
   it is the "quietly incomplete" anti-goal.
2. Android's own file picker opens, suggesting `tasks-2026-11-29.db`.
3. The database file is copied to wherever he pointed it.
4. **The copy is verified**, not assumed: it is re-read, must begin with SQLite's `SQLite format 3`
   header, and must be the size that was written. Settings then says when it was done.

### Putting it back

Settings → **Restore from a file**:

1. He picks a file. It is checked **before anything is touched**: the SQLite header must be there,
   and the schema version stored in the file must be one this app can open — equal to or older
   than its own. A newer one is refused by name ("this backup is from a later version of the app").
2. A confirmation says plainly that everything now on the phone will be replaced.
3. The file is copied into the app's own storage as a **staged** file; the live database is not
   touched at all.
4. The app restarts itself. **On the next start, before Room opens anything, the staged file is
   swapped into place.** The dangerous moment therefore happens when nothing has the database
   open, which is the point of staging rather than replacing in place.
5. If the swap fails, the staged file is left where it is and the old database is untouched.

### Where the code goes

```
data/backup/BackupFile.kt     pure: the header check, the schema-version check. JVM tests
platform/DatabaseBackup.kt    Android: checkpoint, copy, stage, swap, restart
ui/settings/                  two rows and a confirmation
```

The decision about whether a file is acceptable is pure Kotlin and tested on the PC; only the
plumbing needs the phone.

## What is left to the builder

- The exact wording of every string.
- Whether the two rows sit above or below the Google section.
- How the restart is done (restarting the activity against exiting the process).
- Whether "Back up now" shows a spinner; at 102 kB it will not be visible.
- The MIME type offered to the picker.

## The decisions Olda made (29 Nov)

1. **Bring it forward from Phase 6**, rather than waiting for the sync week to finish.
2. **A button, not automatic backups** — with the automatic version to follow on top of it.
