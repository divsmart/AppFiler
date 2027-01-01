# Milestone 2 plan: app list and tags

Status: **approved on 2026-12-30**, revision 3, with the maintainer's changes A and B and answers to every question in revision 2. The decisions are recorded in `docs/DESIGN.md` by the docs commit (step 0) that adds this plan. Work goes one step at a time, and each step stops for review.

Milestone 2, from DESIGN.md "Build order": *List launchable apps; create, rename, reorder and delete tags (including in place from the chip list); assign apps with tag chips and multi-select; drag to reorder; long-press menu equivalents; undo.*

Milestones 2 and 3 together make the first alpha. This plan covers milestone 2 only.

Out of scope here, and left to their own milestones: the inbox and `getChangedPackages()` (4), rules and categories (5), export (6), launch counts and shortcuts (7).

## Decisions

The maintainer decided all of these on 2026-12-30. Each one is worked out in the section named.

| # | Decision | Where |
|---|---|---|
| 1 | Room, with KSP as its build-time processor, is approved in principle. Every new dependency is listed with its version, licence and transitive dependencies. | §7 |
| 2 | Schema v1 records tags the user removed by hand. Each assignment records its source: user, rule or category. | §4 |
| 3 | A tag name has at most 20 user-visible characters, and an emoji counts as one. The limit is one constant in the app, not a database constraint. Spaces are allowed. | §5 |
| 4 | An updated app keeps its tags. A disabled or archived app is hidden but keeps its tags. Only a real uninstall removes them. | §2 |
| 5 | Sequence numbers restart at reboot. A failed or empty app query never deletes tags. | §3 |
| 6 | First use opens on the app list with one hint (and, since step 12b, a beginner's guide). Long-press opens the tag sheet. Multi-select, creating tags in the sheet, and undo instead of confirmations. | §6 |
| 7 | Accessibility: system theme and font size, 48dp targets, TalkBack labels, and a menu equivalent for every drag action. | §6 |
| 8 | No F-Droid distribution. The F-Droid comment in `app/build.gradle.kts` is reworded in its own commit, naming no store. The README's F-Droid sentence stays as it is. | Step 1 |
| A | The tag sheet compares each app's tag with its state when the sheet opened. Going back to that state restores the exact original rows in `app_tag` and `app_tag_removed`, including position and source, for one app and for a selection. | §4, §6 |
| B | A single `NotFound` never deletes anything. The package is looked up again about 5 seconds later, and deleted only if it's still `NotFound`. If AppFiler leaves the screen first, nothing is deleted, and the next refresh starts again. | §2 |

Answers to revision 2's questions:

1. Room 2.8.5.
2. "Apache 2.0 only" covers what ships in the APK. Build and test tools may use other free, GPL-compatible licences, plus JUnit's EPL-1.0, because it's never shipped. Each still needs the maintainer's approval. Everything listed in §7 is approved.
3. An app that an update makes invisible loses its tags, after the second check in B.
4. Tapping an app opens it.
5. Dragging an app onto a tag is left out of milestone 2.
6. The `dependenciesInfo` comment names no store.
7. The DESIGN.md changes are drafted as a separate docs commit before step 1, including answer 2, with CLAUDE.md updated to match.
8. Room's generated schema file stays as it is, with no header and no sidecar file.
9. The `.debug` application-ID suffix is approved.
10. Current profile only, with no profile column.
11. ~~Wallpaper colours (dynamic colour) on Android 12+.~~ Replaced by the maintainer on 2027-01-01: AppFiler's own colours on every Android version (step 12c).

## 1. Getting the list of launchable apps, with no permissions

**The manifest.** Add one `<queries>` element with one intent: action `MAIN`, category `LAUNCHER`.

- On Android 11 and later, this makes exactly the packages that declare a launcher activity visible to AppFiler. On Android 8–10, every package is visible anyway.
- `QUERY_ALL_PACKAGES` is never requested, and no `<uses-permission>` is added.

**The query.** `PackageManager.queryIntentActivities(Intent(ACTION_MAIN).addCategory(CATEGORY_LAUNCHER), 0)`. On API 33+ this uses the `ResolveInfoFlags` overload.

- Each result is one launcher activity, identified by package name plus activity name. A package with two launcher icons gives two entries, and each is tagged separately, as DESIGN.md says.
- The name and icon are read from the `ResolveInfo` each time and never stored.
- The query and the icon loading run off the main thread. Icons are cached in memory only, for as long as the process lives. Each is kept with the app's install path (`ApplicationInfo.sourceDir`), which Android changes at every update, so an updated app's icon is read again, even if the update came while AppFiler was closed.
- Apps with no launcher activity never appear. That's the scope rule.

**Keeping the list current, with no manifest receiver, no permission and no background work.**

1. **When AppFiler comes to the foreground.** On every `ON_START`, AppFiler runs the query again and reconciles it with the database (§2). That catches every install, update and removal made while AppFiler was closed. A few hundred entries take milliseconds.
2. **While AppFiler is on screen.** A `LauncherApps.Callback` is registered in `onStart` and unregistered in `onStop`.
   - Any callback only triggers the same full refresh as point 1, debounced by about 500 ms so the burst of callbacks an update produces gives one refresh.
   - The callback isn't a broadcast receiver. It needs no permission, nothing in the manifest, and not `ContextCompat.registerReceiver`, so the CLAUDE.md warning about `RECEIVER_NOT_EXPORTED` doesn't apply.
   - *To verify on the Pixel (step 7):* that the callback fires under package visibility. If it doesn't, point 1 alone is enough, and the list is current as of the last time AppFiler came to the front.
3. **No other mechanism.** No WorkManager (it merges in permissions and a boot receiver), no manifest `<receiver>`, no service. No `getChangedPackages()` in milestone 2 (§3).

## 2. Updated, disabled, archived and uninstalled apps (decision 4)

**The principle.** An app missing from the launcher query is never taken as uninstalled. Apps being updated, disabled apps and archived apps (Android 15+) can all drop out of that query. Tags are deleted only after a specific per-package check says the package isn't installed.

**How the cases are told apart, without `QUERY_ALL_PACKAGES`.** Every app AppFiler has stored data for (an assignment or a removal record, §4) is in one of these states after a refresh:

| What AppFiler sees | Meaning | Action |
|---|---|---|
| Its launcher activity is in the query | Present, including after an ordinary update | Shown. Nothing to do. |
| Missing from the query. `getApplicationInfo(pkg, MATCH_DISABLED_COMPONENTS)` finds it, with `enabled == false` | **Disabled** | Hidden. Tags kept. |
| Missing. Found with `MATCH_ARCHIVED_PACKAGES` (API 35+), and `ApplicationInfo.isArchived` is true | **Archived** | Hidden. Tags kept. |
| Missing. Found, enabled, and the package now has **exactly one** launcher activity in the query, which has no stored data yet; the package had exactly one stored activity | **Update that renamed its launcher activity** | Move the assignments and removal records to the new activity, keeping position and source. |
| Missing. Found, enabled, and the package has several launcher activities in the query, or none | Ambiguous: a multi-icon rename, an app that hid its own icon, or an app mid-update | Hidden. Tags kept. No guess. |
| `getApplicationInfo` throws `NameNotFoundException` for the first time | **Possibly uninstalled** | Hidden. **Nothing deleted yet.** Recheck in about 5 seconds (decision B, below). |
| `NameNotFoundException` again, on a full refresh at least 5 seconds later, with AppFiler on screen the whole time | **Uninstalled** (but see the limit below) | Delete its assignments and its removal records. |
| `NameNotFoundException`, and the app was last seen on **storage that can be taken out**, such as an SD card | Maybe only ejected, failed or not mounted yet: Android gives the same answer as for an uninstall | Hidden. Tags always kept. |
| `getApplicationInfo` throws anything else | The system couldn't answer | **Abort the whole reconcile**: no changes at all this time (§3). |

Notes:

- **An update that keeps its activity name** never reaches this table. The key doesn't change, and while the update is being installed the package is still installed, so `getApplicationInfo` finds it.
- **`MATCH_DISABLED_COMPONENTS`** is what makes a disabled app findable at all. Without it, a disabled app throws `NameNotFoundException` and would look uninstalled. It's in a unit test (fake lookup) and in the Pixel check below.
- **`MATCH_ARCHIVED_PACKAGES`** matters for the same reason on Android 15+. It's added only on API 35+, with the `ApplicationInfoFlags` overload.
- **`MATCH_UNINSTALLED_PACKAGES` is not used.** An app uninstalled for this user but kept for another user, or uninstalled with `-k` (keep data), counts as uninstalled here. That's a real uninstall from this user's point of view.
- **Visibility.** On Android 11+, `<queries>` visibility follows the intent filters declared in the target's manifest, not whether they're currently enabled. So a disabled app, or one that disabled its own launcher component, should still be visible. That's verified on the Pixel. If a disabled app turns out not to be visible, it would look uninstalled, and I'd stop and ask before going further.

**The limit, stated plainly.** Without `QUERY_ALL_PACKAGES`, `NameNotFoundException` means "uninstalled **or no longer visible to AppFiler**".

- If an update removes an app's `MAIN`/`LAUNCHER` intent filter from its manifest, the app stops being visible, and AppFiler deletes its tags as if it had been uninstalled.
- The app has no launcher icon at that point, so by the scope rule it can't appear in AppFiler anyway. If a later update brings the icon back, the app comes back untagged.
- Decided (answer 3): its tags are deleted, after the second check below.

**SD cards, decided by the maintainer on 2027-01-01.** An app on an SD card formatted as internal storage gives `NameNotFoundException` while the card is out, exactly as if it had been uninstalled, and AppFiler can't see the difference without `QUERY_ALL_PACKAGES`. So it goes by where the app was last seen.

- **How it knows.** At each successful refresh, and with every tag it saves, AppFiler notes each tagged app that isn't on the phone's own storage: `ApplicationInfo.storageUuid` differs from `StorageManager.UUID_DEFAULT`, or `FLAG_EXTERNAL_STORAGE` is set. The note goes when the app is seen on internal storage again.
- **Checked in Android's source** (8, 15 and 16): an app on such a card is installed under `/mnt/expand/<volume ID>/`, and `storageUuid` is made from that ID. For an app on internal storage it's `UUID_DEFAULT`.
- **Accepted:** an app uninstalled from a card leaves its tags behind, hidden. They come back if it's installed again.
- **Accepted:** an app moved to a card that is ejected before AppFiler next opens isn't protected. AppFiler last saw it on internal storage.
- **Not used:** the system's "fully removed" broadcast. It would tell the two cases apart, but it would wake AppFiler in the background and make it keep a note of uninstalls.

**The second check (decision B).** A single `NotFound` never deletes anything.

- When a refresh first sees a package as `NotFound`, it records the time, from the monotonic clock `SystemClock.elapsedRealtime()`. The package is hidden, and nothing is deleted.
- About 5 seconds later, a **full** refresh runs again: query and lookups, with every guard in §3. The package is deleted only if that refresh, at least 5 seconds after the first sighting, finds it `NotFound` again.
- A refresh triggered sooner by the `LauncherApps` callback doesn't count as the second check, however many times it sees the package missing.
- If any refresh finds the package installed, in any state, its record is dropped. A later `NotFound` starts again from the beginning.
- A failed or aborted refresh (§3) deletes nothing and doesn't count as a check. The record stays, and the next successful refresh at least 5 seconds after the first sighting is the second check. Until one succeeds, AppFiler tries again every 5 seconds while it's on screen, not in a tight loop.
- **If AppFiler leaves the screen first** (`ON_STOP`), the scheduled recheck is cancelled and every record is cleared. Nothing is deleted, and the next refresh starts again. The records are held only in memory, so a process death clears them too.

**Where the logic lives.** In one plain-Kotlin class, `AppReconciler`, with no Android imports. Its inputs:

- the query result, typed as `Ok(activities)` or `Failed`,
- the stored keys,
- a lookup function returning `Installed(enabled, archived)`, `NotFound` or `LookupFailed`,
- the first-`NotFound` times (`Map<package, Long>`) and the current clock reading.

It returns either `Skipped`, with the reason, when nothing may change (§3), or `Done`, with: the remaps (old activity to new activity), the packages to delete, an outcome for each missing package (disabled, archived, ambiguous, pending uninstall, remapped or uninstalled; every outcome but remapped and uninstalled means hidden with tags kept), and the updated first-`NotFound` times. `InstalledApps` does the Android calls and maps exceptions to those types. The repository applies the remaps and deletions in **one transaction**.

A small plain-Kotlin `UninstallCheck` holds the first-`NotFound` times between refreshes. It clears them on `ON_STOP`, and says when the next recheck is due. The ViewModel runs that recheck in a coroutine that is cancelled on `ON_STOP`. So every row of the table above, and every rule of the second check, is a JVM unit test with a fake clock.

**Pixel checks for decision 4.** These need tagging in the UI, so they're in steps 8, 9 and 13 (§8). Step 8 checks tags in the "All" view. The parts marked *(step 9)* need a tag view, which step 9 builds.

**Test app rule (set by the maintainer on 2026-12-30).** Every disable, archive, update, uninstall and reinstall check, in this step and every later one, uses only the throwaway test app in `~/Projets/AppFiler-testapp`, outside the repository: package `org.appfiler.testapp`, one launcher icon, no permissions, no dependency beyond the Android platform. It's built by its `build.sh` with the SDK's own tools (`aapt2`, `javac`, `d8`, `apksigner`), and `./build.sh 2` gives a higher version for the update checks. **No other app on the Pixel is ever disabled, archived, uninstalled or reinstalled**, except AppFiler debug and its own test APK. Where the table below says `<pkg>`, it means `org.appfiler.testapp`, and `<apk>` means one of its builds. The one exception is the "Real store update" row below: the maintainer does it by hand on the phone, through the store, when a real update is pending. It isn't on hold, and no step waits for it.

**Simulated input rule (set by the maintainer on 2026-12-30).** Before every simulated tap or swipe (`adb shell input`), check that AppFiler debug is the app in the foreground (`topResumedActivity` is `org.appfiler.debug/…`), and don't send the input if it isn't. Never tap an app row unless the check needs it, and then only the row of `org.appfiler.testapp`: a tap on a row opens that app. A tap meant for a filter chip hit a row's tag label during step 12 and opened another app, which then received the swipes meant for AppFiler.

| Case | How to produce it | Expected |
|---|---|---|
| Update, AppFiler closed | Tag the app, close AppFiler, `adb install -r <apk>` | Tags kept. *(step 9)* Its position in each tag kept. |
| Update, AppFiler on screen | The same, with AppFiler open on the "All" view (the callback refresh fires mid-update). *(step 9)* Again, with AppFiler open on that tag's view. | Tags kept. The app may flicker out and back, and is never untagged. *(step 9)* In the tag view, it comes back at its position. |
| Real store update *(done by the maintainer when a real update is pending; no step waits for it)* | Update through Accrescent or Obtainium when one is pending | Tags kept |
| Disabled | `adb shell pm disable-user --user 0 <pkg>` | Hidden from the list and its tags. `adb shell pm enable <pkg>` brings it back with the same tags. *(step 9)* In each tag view, it's back in the same place. |
| Archived (Android 15+) | `adb shell pm archive <pkg>`, then restore it by reinstalling the APK with `adb install` | Hidden while archived. Back with its tags. **If GrapheneOS refuses `pm archive`** (it can need an installer that supports unarchiving), this case is covered by the reconciler unit test only, and I'll note that in the step. |
| SD card ejected | Tag an app on an SD card formatted as internal storage, then eject the card, with AppFiler open and again with it closed | Hidden while the card is out, for however long. Back with its tags when the card is. **Not tested on a real card:** the Pixel has no slot. Covered by `AppReconcilerTest` and `EjectedCardTest`, which play Android's answers. |
| Uninstalled, AppFiler on screen | `adb uninstall <pkg>` while AppFiler shows it | It disappears at once. After about 5 seconds its tags are deleted: reinstalled, it appears untagged. |
| Uninstalled, AppFiler leaves first | Close AppFiler, `adb uninstall <pkg>`, open AppFiler and press Home within 2 seconds, reinstall the app, open AppFiler | Its tags are still there: the recheck was cancelled and nothing was deleted. |
| Reinstalled within the 5 seconds | With AppFiler on screen, `adb uninstall <pkg> && adb install <apk>` | Its tags are still there. |
| Reboot | `adb reboot`, unlock, open AppFiler straight away | Every tag still there (§3) |
| AppFiler's own update | `adb install -r` a newer debug build | Every tag still there |

## 3. Reboots, failed queries, and `getChangedPackages()` (decision 5)

**Milestone 2 doesn't use `getChangedPackages()`.** The reconcile in §2 is stateless: each time, it compares the full launcher query with the database and stores no sequence number. A reboot, which restarts the sequence numbers, has nothing to invalidate. The Pixel reboot check in §2 confirms it.

**For milestone 4**, recorded now so the inbox design starts from it:

- Store the last sequence number together with `Settings.Global.BOOT_COUNT` (API 24+, readable with no permission; to be confirmed on the Pixel in milestone 4).
- On start, if the stored boot count differs from the current one, the stored sequence number is meaningless. Ignore it and fall back to a full diff of the launcher query against the known apps. Do the same if `getChangedPackages()` returns null in a case where the boot count suggests it shouldn't.
- Then store the new sequence number and boot count.
- `getChangedPackages()` only ever **adds** candidates to the inbox. It never drives a deletion. Deletions only ever come from the reconciler's two `NameNotFoundException` checks (§2).

**A failed or empty query never deletes tags.** The reconcile is skipped entirely, with no hide, remap or delete, when any of these happens:

1. The query throws (for example a `DeadSystemException` or a binder failure).
2. The query returns an empty list.
3. The query doesn't contain **AppFiler's own launcher activity**. AppFiler always has one, so a valid result always includes it. This catches truncated or filtered results as well as empty ones.
4. Any per-package lookup throws something other than `NameNotFoundException`. One unanswered lookup aborts the whole reconcile, not just that package.

Even a successful query and lookup can't delete on its own: a deletion always needs the second check in §2.

In those cases, the screen shows a one-line message, "Couldn't read the list of apps", with "Try again". Stored tags are untouched, and the next `ON_START` tries again.

All four are JVM unit tests on `AppReconciler` with a fake lookup. They can't be produced on demand on a real phone, so no Pixel check for them is planned. A debug-only switch to fake a failed query is possible, but it's not proposed: it adds code to test a path the unit tests already cover.

## 4. Data model and storage (decision 2)

Storage is **Room**, as DESIGN.md decides, in the app's private storage (`databases/`, including its `-wal` and `-shm` files). The backup rules already exclude the `database` domain from both cloud backup and device transfer.

**Schema version 1:**

```
tag
  id        INTEGER PRIMARY KEY AUTOINCREMENT
  name      TEXT NOT NULL                -- as the user typed it, after normalising (§5)
  name_key  TEXT NOT NULL UNIQUE         -- NFC, lowercase(Locale.ROOT): the uniqueness key
  position  INTEGER NOT NULL             -- order of tags

app_tag                                  -- an app carries a tag
  package_name   TEXT NOT NULL
  activity_name  TEXT NOT NULL
  tag_id         INTEGER NOT NULL REFERENCES tag(id) ON DELETE CASCADE
  position       INTEGER NOT NULL        -- order of apps within the tag
  source         TEXT NOT NULL           -- 'user' | 'rule' | 'category'
  PRIMARY KEY (package_name, activity_name, tag_id)
  INDEX (tag_id, position), INDEX (package_name)

app_tag_removed                          -- the user removed this tag from this app by hand
  package_name   TEXT NOT NULL
  activity_name  TEXT NOT NULL
  tag_id         INTEGER NOT NULL REFERENCES tag(id) ON DELETE CASCADE
  PRIMARY KEY (package_name, activity_name, tag_id)
  INDEX (tag_id), INDEX (package_name)

app_on_other_storage                     -- last seen on storage that can be taken out (§2)
  package_name   TEXT PRIMARY KEY
```

Why each choice:

- **`app_tag_removed` in v1** (decision 2). In milestone 5, rules and categories never add a tag that has a row here. Recording it from the first build means no hand removal is ever lost, including the alpha testers'. A separate table keeps every "which tags does this app have" query a plain join, with no state filter.
- **`app_on_other_storage` in v1** (added in place on 2027-01-01, before any release). It holds only package names, and only of apps that have a row in one of the other tables. It isn't a column on `app_tag`, because an undo puts old `app_tag` rows back and must not put back where the app was. A note whose app has no data left goes at the next refresh with no Undo pending.
- **`source` from v1.** Everything milestone 2 writes is `user`. It's stored as stable text, not an enum ordinal, so reordering the Kotlin enum can never corrupt data. An unknown value read back is an error, not a silent default. Room can't express a `CHECK` constraint on an entity, so the type converter enforces it.
- **No length limit in the schema** (decision 3). The limit is an app constant (§5). Milestone 6's import must check names with the same validator.
- **`name_key` rather than `COLLATE NOCASE`.** SQLite's `NOCASE` folds ASCII only, so "Église" and "église" would both pass a `NOCASE` unique index. The key column makes the database enforce the same rule as the Kotlin validator, and a case-only rename still works.
- **Package and activity in separate columns.** The reconciler matches on the package, and remaps the activity.
- **`AUTOINCREMENT`.** Tag ids are never reused, so undoing a tag delete can re-insert the tag under its old id without colliding with a newer tag.
- **`position` columns.** The user's order for tags, and for apps within a tag, which widgets follow in milestone 3. The "All" view is sorted alphabetically with a locale-aware `Collator`.
- **Hidden apps keep their position.** Reordering acts on the visible list, but renumbers the whole tag, with hidden apps keeping their place relative to their neighbours. When a disabled app comes back, it's where it was.
- **Removing an app from a tag leaves a gap; nothing is renumbered.** Positions are only an order. So a removed row can be put back at its old position (decision A, and every undo) without moving anyone else. Only a reorder renumbers.
- **Left out of v1**, each added later by a tested migration: tag icon or colour (milestone 3), launch counts (milestone 7), known-apps and sequence state for the inbox (milestone 4).
- **No profile or user column** (answer 10). AppFiler shows the apps of the profile it runs in. Installed in a work profile, another user or private space, it's a separate copy with its own data, because Android gives each profile its own app data. Other profiles aren't tested, as DESIGN.md says. If a cross-profile view is ever wanted, it comes with a tested migration that adds the column.

**One invariant: a pair (app, tag) is never in both `app_tag` and `app_tag_removed`.** Every write path keeps it:

| Change | `app_tag` | `app_tag_removed` |
|---|---|---|
| User adds a tag to an app (sheet, new tag in place, multi-select) | Insert, `source = user`, appended at the end of the tag | Delete the pair, if present |
| User removes a tag from an app | Delete | Insert the pair, **only if** an `app_tag` row existed |
| Multi-select remove | Delete for each selected app that had it | Insert one row for each of those apps |
| Undo of any of the above | Restore the exact previous rows, including position and source | Restore the exact previous rows |
| Delete a tag | Cascade | Cascade |
| Undo a tag delete | Re-insert from the snapshot | Re-insert from the snapshot |
| Reconciler remap (activity renamed) | Move to the new activity | Move to the new activity |
| Tag sheet: an app's tag goes back to its state when the sheet opened (decision A) | Restore the exact original row, or none, including position and source | Restore the exact original row, or none |
| Reconciler delete (uninstalled, after the second check) | Delete all of the package's rows | Delete all of the package's rows |

**Migration rule** (DESIGN.md "Data model"):

- `exportSchema = true`. The schema JSON goes in `app/schemas/` and is committed. It's generated JSON, which can't carry an SPDX header, and it stays as Room writes it (answer 8).
- **Version 1 is frozen once milestone 2 merges**, because from then on the Pixel holds real tags. Any change after that is version 2, with a `Migration` and a test that existing tags survive it.
- `fallbackToDestructiveMigration` is never used, in any build type.
- `room-testing`, which provides the migration test helper, is requested at the first migration, not now.

**Layers:**

- `data/`: entities, DAO and `AppFilerDatabase`. `TagRepository` is the only place that writes. Every multi-row change (reorder, multi-select, tag delete, reconcile, undo) is one transaction.
- `apps/`: `InstalledApps`, which wraps the query, the lookups and the `LauncherApps` callback, and `AppReconciler`.
- `tags/`: `TagName`, the name rules and the length constant.
- `ui/`: one `MainViewModel`, obtained with `by viewModels()`. Its state flows are collected with `collectAsStateWithLifecycle`. Both libraries are already on the classpath (§7).

**Undo** (DESIGN.md: undo instead of confirmations):

- Every change returns its inverse as an undo action, held in the ViewModel. A snackbar offers "Undo". A new change replaces the pending undo.
- An undo puts back a snapshot, so it applies only while nothing else has been written since its change. A change that offers no undo of its own (a new tag, a rename, a tap in the sheet, a reconcile that remapped or deleted rows) clears the pending undo, and its snackbar goes. Opening the sheet writes nothing, so it doesn't. The pending undo is offered, taken and cleared on the same single worker thread as the writes, in their order, so an Undo tapped while a newer change is still being written does nothing, instead of overwriting that change. (Added after step 12, when tracing how an Undo could fail to apply.)
- The slot can also hold a cancelled selection (step 12a, §6). That isn't the inverse of a write: it holds the selected apps and the carried tag's ID, and its Undo writes nothing to the database. It's offered, taken and cleared on the same worker thread, and every write clears or replaces it. Starting a new selection clears it too, but never clears the undo of a write, such as the one the sheet has just offered.
- Deleting a tag keeps a snapshot of the tag row and all its `app_tag` and `app_tag_removed` rows. Undo re-inserts them in one transaction with the same ids and positions.
- No soft-delete columns. Undo is lost if the process dies within those few seconds, which is acceptable.

## 5. Tag names (decision 3)

- **One constant:** `const val TAG_NAME_MAX_LENGTH = 20` in `tags/TagName.kt`. Nothing else holds the number. The database has no constraint.
- **What counts as one character:** one *grapheme cluster*, the unit a person sees. "é" written as e plus a combining accent is one. A flag (🇫🇷), a family emoji joined with zero-width joiners (👨‍👩‍👧), an emoji with a skin tone (👋🏽) and a keycap (1️⃣) are each one.
- **How it's counted:** with `android.icu.text.BreakIterator.getCharacterInstance()`, behind a small `GraphemeCounter` interface.
  - The JVM unit tests can't count real graphemes. They run on JDK 17, whose `java.text.BreakIterator` doesn't handle extended grapheme clusters (that came in JDK 20), and `android.icu` isn't available off the device. So the unit tests use a fake counter, and the real emoji cases are an instrumented test on the Pixel.
  - On Android 8, the ICU version is older, so an emoji newer than the device may be counted as two or more. The name is then refused at a shorter length on that device only. That's acceptable.
- **Normalising**, before counting and storing: Unicode NFC, trim, and collapse each run of whitespace to one ordinary space. **Spaces inside a name are allowed** ("Bible study").
- **Refused:** an empty name, more than 20 graphemes, control characters (tabs, newlines and the rest of category Cc) and line or paragraph separators, because they would break the rule file's line format. Zero-width joiners and variation selectors are allowed, because emoji need them.
- **Unique ignoring case**, through `name_key`. Renaming a tag to a different case of its own name ("bible study" → "Bible study") is allowed.
- **In the UI:** the name field shows a live counter, "7/20". Typing past 20 isn't blocked, because filtering text while a keyboard is still composing it misbehaves with emoji and with Chinese, Japanese and Korean keyboards. Instead, past 20 the counter turns to the error colour, the field shows "20 characters at most", and the confirm button is disabled. A duplicate name works the same way. The rename dialog uses the same field.

## 6. Screens, first use and accessibility (decisions 6 and 7)

There's one activity and no navigation library. Screens are switched by state, and `BackHandler` handles Back. Icons are vector drawables in `res/drawable`, with no icons library.

**First use.** AppFiler opens straight on the app list, "All" view, every launchable app alphabetically. Above the first row is the first card of the beginner's guide (step 12b, "The guide" below). Without the guide, there's one line of hint instead: **"Long-press an app to tag it."**

- The hint shows while no app has a tag, and goes once one does. It's derived from the data, so nothing extra is stored for it. The guide stores one number.
- No welcome screen, no dialogs. ("No tour" was replaced by the guide, by the maintainer on 2027-01-01, after the first user test.)

**The guide** (step 12b). Four cards, one at a time, each just above the real control it points at, which has a ring around it:

| Step | Where | Card | Points at | Done when |
|---|---|---|---|---|
| 1 | The list, in All | "Press and hold an app" | the first row | a tag sheet opens for an app |
| 2 | One app's sheet | "Make your first tag", "For example, Games"; if tags exist, "Tap a tag, or make a new one" | "+ New tag"; if tags exist, all the chips | a tag is added to the app |
| 3 | The same sheet, with a carried tag | "Put more apps in Games" | "Add more apps to Games" | multi-select starts with a carried tag |
| 4 | Multi-select with a carried tag | "Tap apps, then Add to Games" | "Add to Games" | the tag is added to apps |

- The tag's real name is used everywhere, except in step 2's example.
- **Progress** is one integer, the highest step finished (0 to 4). Which card shows depends on where the person is, and it shows only if its step is higher than that number. So finishing a later step finishes the earlier ones too. Nothing shows, hints included, until the number is loaded, which is before the list is.
- Step 2 is hidden while a new tag is being named. A tag counts as added as it does for the carried tag: turning one off and on again isn't adding.
- If "Done" is tapped at step 3, the card waits for the next sheet with a carried tag. With several tags added, nothing is carried, so steps 3 and 4 don't show.
- Adding the carried tag through "Choose other tags" finishes step 4 too.
- **"Skip for now"**, on every card, sets the number to 4. The **"?"** button next to "Tags", read as "Show the guide", sets it back to 0, selects All and scrolls to the top.
- While a card shows, the hint it replaces is hidden: the list's at step 1, the bottom bar's at step 4.
- **TalkBack** announces a card when it appears, and reads it, then "Skip for now", then the control.
- **With TalkBack on**, card 1 doesn't say "Press and hold". It says "Tag an app", and under it "Open the TalkBack menu on an app (swipe down then right), then choose Actions, then Tag". The list's hints name the "Tag" action in the same way, instead of a long-press. (Step 13a.)
- **Large text:** the cards on the list and in the sheet scroll with the rest, and step 3 scrolls into view when it appears. In multi-select the bottom bar takes at most half the screen while it has a card, and the card scrolls inside it, so the buttons and some apps stay in sight.
- **Short screens** (under 480dp high, such as a phone held sideways): card 4 would be squashed to a sliver, so the one-line hint shows there instead. The step still counts when it's done.
  In multi-select there, the top bar's "Cancel", count and actions share one line, and so do the hint and the buttons at the bottom, so at least two apps stay in sight at the normal font size. Whatever doesn't fit wraps onto another line. (Step 13.)

**App list (home).**

- A top bar with a "Tags" button.
- Under it, a row of filter chips: **All**, then each tag in order. The row appears once the first tag exists.
- **All**: every launchable app, alphabetical. Each row shows the icon, the name and the app's tags as small chips, which wrap onto a second line rather than being cut off.
- Each view, All or a tag's, opens at its first app. (Step 13.)
- **A tag selected**: that tag's apps in their custom order, each with a **drag handle** to reorder. The rows don't repeat that tag, only the app's other tags, in multi-select too. (Step 12a.)
- **Tap a row**: opens the app (answer 4).
- **Long-press a row**: opens the **tag sheet** for that app. **Tagging an app takes two taps**: long-press, then tap the tag.

**Tag sheet** (bottom sheet, for one app or a selection).

- Header: the app's icon and name, or "5 apps selected".
- Every tag as a toggle chip. Each tap is saved at once, so nothing is lost if the sheet is swiped away.
- The last chip, **"+ New tag"**, turns into the name field in place, with its counter. Confirming creates the tag, applies it straight away, and leaves the sheet open. That's "tags created in place".
- Below the chips, the actions that DESIGN.md's "long-press menu" calls for:
  - **"Select more apps"**, which enters multi-select with this app already selected. If exactly one tag was added in this sheet, it reads **"Add more apps to Games"** and carries that tag over (step 12a, "The carried tag" below);
  - in a tag view, **"Move up"**, **"Move down"**, **"Move to top"** and **"Move to bottom"**, the menu equivalents of dragging.
- For a selection, each chip shows on, off or mixed. Tapping a mixed or off chip adds the tag to every selected app, and tapping an on chip removes it from all of them. A chip that was mixed when the sheet opened cycles: mixed → on for all → off for all → back to the original mix.
- At the bottom, a full-width filled button, **"Done"**, for one app and for a selection. (Added to step 12a by the maintainer on 2027-01-01: on the phone, after ticking a tag, nothing showed what to do next, and swiping down was the only way out.)
  - It does exactly what swiping down does: the same close, the same Undo, and a selection ends if a tag changed.
  - It's always shown, so the layout doesn't jump when a tag is ticked, except while the new-tag name field is open. Then "Add" is the only button, so a typed name isn't lost.
  - It stays visible above the navigation bar, and everything above it scrolls when it doesn't fit. So the sheet always opens at its full height, never half-way.
  - "Select more apps" and the Move actions stay above it, as plain text rows, secondary to it.

**The sheet compares with its opening state (decision A).** When the sheet opens, it takes a snapshot of every `app_tag` and `app_tag_removed` row for its app or apps. Each chip tap then decides, separately for each app:

- **If the app's tag now differs from the snapshot**, the ordinary write path in §4 applies. Adding inserts a row with `source = user` and deletes any removal record. Removing deletes the row and writes a removal record.
- **If the app's tag is back to its state in the snapshot**, the app's original rows are restored exactly, in both tables: the same position and the same source, and a removal record only if there was one before.
- So, for one app or for a selection:
  - **off, then on, then off** leaves no removal record (unless the app had one before the sheet opened, which is kept);
  - **on, then off, then on** puts the app back at its old position, with its old source (a `rule` assignment stays `rule`);
  - a chip that was **mixed** and cycles back to mixed leaves every selected app exactly as it was.
- **Appending never collides with a restore.** A tag newly added to an app goes at one past the highest position in either the tag or the sheet's snapshot of it. A position freed in the sheet is never reused while the sheet is open.

**Undo for the sheet.** A snackbar would sit under the modal sheet, out of sight. So inside the sheet, a tap is undone by tapping again, which the rule above makes exact. When the sheet closes, if anything changed, **one** snackbar offers to undo the whole sheet: "Signal: 2 tags changed · Undo". Undo restores the snapshot for every app, and deletes any tag created in the sheet.

- **Closing by "Select more apps" or "Add more apps to Games"** is an ordinary close: the sheet's undo is offered, and stays available while selecting.
- **A Move from the sheet** (in a tag view, step 11) closes the sheet first, which ends its session, so no later tap can restore a position the move has renumbered. If chips were changed in that sheet, **one** undo reverses both, in one transaction: the move, then the whole sheet, back to the exact rows from when it opened, deleting any tag created in it. The snackbar names both: "Moved Signal to position 2 and changed 1 tag · Undo". If the sheet changed nothing, the undo is the move's alone. (Decided by the maintainer on 2026-12-30, after step 11 showed that the move's undo would otherwise replace the sheet's.)

**An app that changes under the sheet.** When a refresh finds that the sheet's app, or any app of a selection's sheet, has left the list (renamed by an update, uninstalled, disabled or archived), the sheet closes and offers no Undo, because its snapshot holds the old name. An Undo still showing from an earlier sheet on that app goes too. (Added on 2027-01-01, after a code review.)

- **What was tapped before is kept.** It was saved at once, so it moves with a renamed app, or follows the uninstall check (§2) like any other tag.
- **What the person sees:** the sheet closes by itself, and the list shows the app with the tags it has now. In multi-select, the selection stays, without the app that left.
- **Other undos stay.** Undoing a tag delete must still bring the tag back, with its hidden apps.
- **Tags that arrive under the sheet.** The sheet also closes when a renamed app's tags are moved onto its app. That can happen when a refresh lists the new name but can't finish, and the sheet is opened before the next one. Its snapshot would lack those tags, and tapping one crashed AppFiler. (Found by the cloud review.)
- A sheet doesn't open on an app that left the list just before the long-press.
- **Tests:** instrumented (`SheetAppGoneTest`), with a made-up list of apps.

**Multi-select.**

- Entered from "Select more apps" or "Add more apps to Games" in the sheet. In selection mode, a tap or a long-press toggles a row. Back or "Cancel" leaves.
- A contextual top bar shows a "Cancel" text button, "N selected" and "Select all". In a tag view, it also offers "Remove from *tag*".
- At the bottom, without a carried tag, a full-width filled button, "Choose tags for 1 app" or "Choose tags for 5 apps", opens the tag sheet for the selection. It's disabled while nothing is selected. It sits on an opaque bar that reaches the bottom edge of the screen, under the navigation bar, and the snackbar shows above it. While only the first app is selected, the bar also says "Tap the apps you want to tag."; the line goes for good once a second app is selected. The list's own "Long-press an app to tag it." is hidden while selecting, and returns when selection mode ends if nothing is tagged yet. (Changed by the maintainer on 2026-12-30, after a phone test showed that a "Tag…" action at the top didn't make the next step obvious.)
- On a selected row, the tag chips take the page's colour and an outline, because the row's tint is the chips' usual colour.
- Outside multi-select too, the list and the Tags screen have an opaque strip under the navigation bar, so the last row scrolls clear of it and the three navigation buttons stay readable.
- Details settled in step 10, and approved by the maintainer on 2026-12-30:
  - When the selection's sheet closes, multi-select ends if any tag was changed, and the snackbar offers Undo; if nothing was changed, the selection stays as it was. (Changed by the maintainer on 2026-12-30; it used to stay on.) "Remove from *tag*" ends it, because the apps leave the view.
  - The filter can change while selecting. Apps selected in another view still count in "N selected", and the "Tag" button applies to them too.
  - "Select all" adds every app shown in the current view to the selection.
  - A selected app that is uninstalled, disabled or archived drops out of the selection.
  - A mixed chip has a dash, and a selected row a checkbox and a tint, so neither depends on colour alone.

**The carried tag** (step 12a). In a first-time user test, after making a tag and selecting more apps, the tester couldn't tell which tag they would get, and tapping ✕ lost the selection.

- **What is carried.** A tag counts as *added* in a sheet if the app has it now and didn't when the sheet opened, whether it was tapped or created there. A tag turned off and on again isn't added, and removing other tags makes no difference. With exactly one added tag, the sheet's action reads "Add more apps to Games" and multi-select starts with that app selected and Games carried. With none, or several, it stays "Select more apps" and carries nothing.
- **The bottom bar with a carried tag.** A full-width filled button, **"Add to Games"**, and under it a text button, **"Choose other tags"**, which opens the selection's tag sheet. "Add to Games" is enabled only when a selected app lacks the tag, and "Choose other tags" when any app is selected. Until a second app is selected, the hint above them says "Tap the apps to add to Games."
- **"Add to Games"** adds the tag with `TagRepository.addTag`, in list order, and only to the selected apps that lack it. Multi-select ends, and the snackbar says "Added Games to 3 apps", counting only those apps, with Undo.
- **"Choose other tags"** follows the ordinary rule for a selection's sheet: if a tag was changed, multi-select ends; if not, the selection and its carried tag stay.
- **The tag is held by ID**, and its name is read from the current tags. If it disappears (for example, the sheet's Undo deletes the tag created there), it's dropped, the selection stays, and the bar goes back to "Choose tags for 5 apps". "Add to Games" checks again just before writing: if the tag is gone by then, it writes nothing.

**Cancelling a selection** (step 12a).

- If "Cancel" or Back ends a selection of two or more apps, a snackbar offers "Selection cancelled" with Undo, which restores the selection and its carried tag. Nothing is written to the database.
- This offer replaces any pending undo, so the undo of the sheet that started the selection is no longer available. With fewer than two apps selected, nothing is offered and the pending undo stays.
- Any later write or new selection clears the offer. Other ways out of multi-select ("Add to Games", "Remove from *tag*", a change in the selection's sheet) aren't cancellations and never make it.
- Restoring drops apps that are no longer listed, and the carried tag if it no longer exists. If no app is left, multi-select doesn't start. The hint doesn't come back.
- If Undo is tapped on the Tags screen, AppFiler goes back to the list, where the restored selection is.

**Tags screen.**

- Tags in order, each with its app count and a drag handle.
- Tapping a tag opens a small sheet: "Rename", "Delete", "Move up", "Move down", "Move to top" and "Move to bottom".
- Rename opens a dialog with the same name field. That dialog does the editing, so it isn't a confirmation.
- Delete happens at once, with an "Undo" snackbar: "Deleted Games (12 apps)". There's no "Are you sure?".
- A "New tag" button.

**Undo.** A snackbar with "Undo", `SnackbarDuration.Long`. Material 3 lengthens snackbar timeouts to follow the system's "Time to take action" accessibility setting. Whether "Undo" can be reached with TalkBack before the snackbar goes is **still to be checked, not assumed** (step 13). If it can't, I'll report back before changing anything.

**Accessibility (decision 7).**

- **System theme.** Light or dark follows the system, as `MainActivity` already does. The colours are AppFiler's own on every Android version, never the wallpaper's (DESIGN.md, "Look and feel"; step 12c).
- **Font size.** All text uses the theme's typography in `sp`. No text sits in a fixed-height box. Rows grow, and chips wrap. Checked at the largest font size together with the largest display size.
- **48dp touch targets.** Material 3 chips and buttons enforce this already. Custom clickable things (rows, drag handles, the hint's area) get `Modifier.minimumInteractiveComponentSize()`.
- **TalkBack labels.**
  - Every icon-only button has a `contentDescription` from `strings.xml`.
  - An app row is read as one item: "Signal. Tags: Chat, Work." In a tag's view it names only the other tags, like the row itself: "Signal. Tags: Work." in Chat.
  - A tag chip in the sheet is a tri-state toggle, read as "Games, checked", "not checked" or "partially checked".
  - **"Tag" is a custom action on every app row**, in All and in a tag's view, first in the list, before the moves. It opens the tag sheet, as a long-press does, so tagging never depends on double-tap and hold. It isn't offered in multi-select. (Step 13a.)
  - In selection mode, each row reads its selected state, and "N selected" is a polite live region, so changes are announced. The hint in the bottom bar is announced when it appears.
  - The failed-query message is announced too.
- **A menu equivalent for every drag.** Reordering apps in a tag and reordering tags each have "Move up", "Move down", "Move to top" and "Move to bottom", in the sheets above and as `semantics { customActions }` on the row. TalkBack users get them from the actions menu without dragging or long-pressing.
- **Right-to-left.** `supportsRtl` is already on. Compose mirrors the layout, and the drag handle moves with it.
- **No automated accessibility tests.** Compose's UI-test libraries would be a new dependency, and their accessibility checks can pull in Google's Accessibility Test Framework. The checks are done by hand on the Pixel, listed in each UI step.

**Not in milestone 2:** dragging an app onto a tag to file it (answer 5). DESIGN.md mentions it, and the docs commit records that it isn't part of milestone 2.

## 7. New dependencies (decision 1)

**Approved by the maintainer on 2026-12-30: everything listed in this section** (answer 2). Anything else that shows up, shipped or not, needs a separate approval.

Versions are the latest stable releases, read on 2026-12-30 from `maven-metadata.xml` on Google's Maven repository and Maven Central.

- **Dependency lists** come from each artifact's published `.pom` or Gradle `.module` file. These are what each artifact *asks for*. Gradle can resolve a higher version when something else asks for one, so a version marked "resolved in step N" is recorded from Gradle's own output at that step.
- **Licences** come from the same POMs, or from their parent POMs where the artifact's own POM names none (commons-codec, auto-value-annotations, failureaccess, listenablefuture, hamcrest-core).
- **The authoritative checks** are Gradle's resolved trees: the shipped classpath in step 4, the test classpaths in step 3, and the KSP processor and plugin classpaths in step 4. If any of them shows something not listed here, I stop and ask.

`releaseRuntimeClasspath` for main was resolved on 2026-12-30 to give the "already present" column below.

### Room: 2.8.5, not Room 3 (answer 1)

- `androidx.room` 2.8.5 (9 September 2026) is the current stable release of the line DESIGN.md names.
- Room 3 (`androidx.room3`, stable 3.0.3, 3.1.0 at release candidate) is a separate major version under a new package, built for Kotlin Multiplatform. It needs a SQLite driver chosen explicitly, and drops some of 2.x's Android-only API.
- Decided: **2.8.5**. It has had 2.x's years of Android use, and the schema it produces is the thing that matters long-term. Moving to Room 3 later would be its own reviewed change, with its own migration test.

### Shipped in the APK (`releaseRuntimeClasspath`)

| Artifact | Version | Licence | Status |
|---|---|---|---|
| `androidx.room:room-runtime` (+ `room-runtime-android`) | 2.8.5 | Apache 2.0 | **New** |
| `androidx.room:room-common` (+ `room-common-jvm`) | 2.8.5 | Apache 2.0 | **New** |
| `androidx.sqlite:sqlite` (+ `sqlite-android`) | 2.6.2 | Apache 2.0 | **New** |
| `androidx.sqlite:sqlite-framework` (+ `sqlite-framework-android`) | 2.6.2 | Apache 2.0 | **New**. It wraps the platform's own SQLite and bundles no native SQLite. |
| `androidx.annotation:annotation-experimental` | 1.4.1 → **1.5.0** | Apache 2.0 | Already present, **bumped** by Room |
| `androidx.annotation:annotation` 1.10.0, `androidx.arch.core:core-runtime` 2.2.0, `androidx.collection:collection` 1.6.0, `kotlinx-coroutines-android`/`-core` 1.9.0, `org.jspecify:jspecify` 1.0.0, `kotlin-stdlib` | unchanged | Apache 2.0 | Already present. Room asks for the same or older versions. |

**Declared directly, but already on the classpath** (no new artifact; listed because CLAUDE.md says "of any kind"):

| Artifact | Version | Why |
|---|---|---|
| `androidx.activity:activity-ktx` | 1.13.0 | `by viewModels()` |
| `androidx.lifecycle:lifecycle-viewmodel` | 2.10.0 | `ViewModel`, `viewModelScope` |
| `androidx.lifecycle:lifecycle-runtime-compose` | 2.10.0 | `collectAsStateWithLifecycle`, the `ON_START` observer |
| `org.jetbrains.kotlinx:kotlinx-coroutines-core` | 1.9.0 | `Flow`, `Dispatchers.IO` |

They're declared only if the code fails to compile without them, at the versions already resolved, so the classpath diff stays empty for them.

**Room's merged-in manifest.** I unzipped the `room-runtime-android` 2.8.5 AAR. Its manifest declares no permission. It declares one component: `androidx.room.MultiInstanceInvalidationService` (`exported="false"`, `directBootAware="true"`). AppFiler never calls `enableMultiInstanceInvalidation()`, so the service is removed in `app/src/main/AndroidManifest.xml` with `tools:node="remove"`, like the `androidx.core` permission. The `sqlite-framework` AAR's manifest declares nothing.

### Build time only, never in the APK

| Artifact | Version | Licence | Pulls in |
|---|---|---|---|
| KSP plugin `com.google.devtools.ksp` | 2.3.16 (16 Dec 2026) | Apache 2.0 | `symbol-processing-gradle-plugin`, `symbol-processing-api`, `symbol-processing-common-deps`, and, when processing runs, `symbol-processing-aa-embeddable` (KSP2, with the Kotlin Analysis API bundled in), all 2.3.16 and Apache 2.0; `kotlin-stdlib` 2.3.20. The plugin marker is on **Maven Central**, so `pluginManagement`'s existing `google()` and `mavenCentral()` are enough, with no Gradle Plugin Portal. |
| `androidx.room:room-compiler` (on the `ksp` configuration) | 2.8.5 | Apache 2.0 | See below |

KSP 2.3.x is no longer tied to a Kotlin version. Its release notes record AGP 9 built-in Kotlin support (2.3.1), Kotlin 2.4 module-name and R-class fixes (2.3.10), and a fix for an implicit task-dependency error with AGP built-in Kotlin (2.3.16). Step 4 proves it builds with this project's AGP 9.5.2 and Kotlin 2.4.21 before any code relies on it.

`room-compiler` 2.8.5 pulls in, for the build only:

| Artifact | Version | Licence |
|---|---|---|
| `androidx.room:room-compiler-processing`, `room-migration` (+ `-jvm`), `room-common` | 2.8.5 | Apache 2.0 |
| `androidx.room:room-external-antlr` (a repackaged ANTLR, used to parse SQL in `@Query`) | 2.8.5 | **BSD-3-Clause** |
| `org.xerial:sqlite-jdbc`: SQLite with native libraries, which Room runs at build time to check every `@Query` against the schema. It unpacks a native library into a temporary directory and downloads nothing. | 3.41.2.2 | Apache 2.0 |
| `com.squareup:kotlinpoet` (+ `-jvm`, `kotlinpoet-javapoet`) | 2.0.0 | Apache 2.0 |
| `com.squareup:javapoet` | 1.13.0 | Apache 2.0 |
| `com.google.auto:auto-common` | 1.2.1 | Apache 2.0 |
| `com.google.auto.value:auto-value-annotations` | 1.6.3 | Apache 2.0 |
| `com.google.guava:guava` | 33.2.1-jre | Apache 2.0 |
| Guava's own: `failureaccess` 1.0.2, `listenablefuture` (empty), `error_prone_annotations`, `j2objc-annotations`, `com.google.code.findbugs:jsr305` 3.0.2 | | Apache 2.0 |
| Guava's `org.checkerframework:checker-qual` | 3.42.0 | **MIT** |
| `org.jetbrains.kotlin:kotlin-metadata-jvm` | 2.2.0 | Apache 2.0 |
| `org.jetbrains.kotlin:kotlin-reflect` | 2.0.10 (resolved in step 4) | Apache 2.0 |
| `org.jetbrains.kotlinx:kotlinx-serialization-json` (+ `-core`) | 1.8.1 | Apache 2.0 |
| `commons-codec:commons-codec` | 1.15 | Apache 2.0 |
| `com.intellij:annotations` | 12.0 | Apache 2.0 |
| `com.google.devtools.ksp:symbol-processing-api` | **2.0.10-1.0.24** on the processor classpath, as `room-compiler` asks (resolved in step 4; approved). KSP itself runs on its own 2.3.16 API from `kspPluginClasspath`. | Apache 2.0 |

**Also on the processor classpath, resolved in step 4 and approved by the maintainer on 2026-12-30.** §7 didn't name these before step 4 resolved the tree. All are Apache 2.0 and build time only:

| Artifact | Resolved version | Licence | What it is |
|---|---|---|---|
| `org.jetbrains:annotations` | 13.0 | Apache 2.0 | JetBrains' nullability annotations |
| `org.jetbrains.kotlinx:kotlinx-serialization-bom` | 1.8.1 | Apache 2.0 | A BOM: a POM of version constraints, with no code |
| `androidx.annotation:annotation` (+ `annotation-jvm`) | 1.9.1 | Apache 2.0 | Also in the APK, at 1.10.0 |
| `org.jspecify:jspecify` | 1.0.0 | Apache 2.0 | Also in the APK |
| `org.jetbrains.kotlin:kotlin-stdlib` | 2.2.0 | Apache 2.0 | Kotlin's standard library, for the processor |

The resolved processor classpath is `kspReleaseKotlinProcessorClasspath`. KSP's analysis engine, `symbol-processing-aa-embeddable` 2.3.16, comes through a configuration Gradle's reports don't show.

Two build-time artifacts aren't Apache 2.0: `room-external-antlr` (BSD-3-Clause) and `checker-qual` (MIT). Both are free and GPL-compatible, neither reaches the APK, and both are approved (answer 2).

**The Room Gradle plugin isn't used.** The schema directory is set with a KSP argument, `room.schemaLocation`, which avoids one more plugin. The plugin's advantage is that it tracks the schema directory as a proper Gradle input. If you prefer it, it's `androidx.room` 2.8.5, Apache 2.0, depending only on `kotlin-stdlib`.

### Tests only, never in the APK

| Artifact | Version | Licence | Used for |
|---|---|---|---|
| `junit:junit` | 4.13.2 | **EPL-1.0** | JVM tests (`testImplementation`). It also comes in through `androidx.test`. |
| `org.hamcrest:hamcrest-core` (through JUnit) | 1.3 | **BSD-3-Clause** | |
| `androidx.test:runner` | 1.7.0 | Apache 2.0 | Instrumented tests on the Pixel |
| `androidx.test.ext:junit` | 1.3.0 | Apache 2.0 | `AndroidJUnit4` |
| Through those: `androidx.test:core` 1.7.0, `androidx.test:monitor` 1.8.0, `androidx.test.services:storage` 1.6.0, `androidx.tracing:tracing` (asks for 1.1.0; resolved in step 3), `androidx.concurrent:concurrent-futures-ktx` 1.2.0 (+ `concurrent-futures`), `com.google.guava:listenablefuture` 1.0, `androidx.lifecycle:lifecycle-common`, `kotlinx-coroutines-core-jvm`, `androidx.annotation` | | Apache 2.0 | |

- JUnit 4 is needed because AndroidX Test's `AndroidJUnitRunner` is built on it. Using it for the JVM tests too keeps one framework. JUnit (EPL-1.0) and Hamcrest (BSD-3-Clause) aren't Apache. They go only into the JVM test classpath and the separate test APK (`org.appfiler.debug.test`), never into `app-release.apk`. Both are approved (answer 2): Hamcrest as a free, GPL-compatible licence, and JUnit by its named exception.
- `androidx.test:core` declares test activities in its own manifest. They merge into the test APK only, not into the app.
- **Not added:** `room-testing` (until the first migration), `kotlinx-coroutines-test` (repository tests use `runBlocking`, and JVM tests cover plain functions only), Compose UI test (§6), Robolectric (it downloads Android jars at test time), Mockito (fakes instead), material-icons, navigation-compose, WorkManager, DataStore, any reordering library.

### No network code, no permission: how it's checked, not just asserted

1. **AAR manifests**: read for `room-runtime-android` and `sqlite-framework-android` (done above): no `<uses-permission>`.
2. **Classpath diff**: `./gradlew :app:dependencies --configuration releaseRuntimeClasspath` before and after step 4 shows only the four new artifacts and the `annotation-experimental` bump.
3. **Merged manifest**: no `uses-permission`, and the component diff against main shows only `<queries>` (Room's service removed).
4. **`aapt2 dump permissions`** on the release APK prints only the package line.
5. **Network references in the code**: the release APK's dex is searched for networking classes, and the count compared with main's baseline. It must not grow:

   ```bash
   BT="$(ls -d ~/Android/Sdk/build-tools/* | sort -V | tail -1)"
   "$BT"/dexdump -d app/build/outputs/apk/release/app-release*.apk \
     | grep -oE 'Ljava/net/(Socket|ServerSocket|URL|URLConnection|HttpURLConnection|InetAddress|DatagramSocket)|Ljavax/net/|Landroid/net/http/' \
     | sort | uniq -c
   ```

## 8. Steps

Each step builds, passes its tests, and is reviewable as one commit. Work goes one step at a time. After each step I stop and show the diff, the test results and what to check on the phone. I commit only when you ask, with no `Signed-off-by`.

**After every step, at least:** `./gradlew assembleDebug assembleRelease lint test` passes with no new lint warnings.

**After every step that touches the manifest or the dependencies** (steps 2, 3, 4 and 6), also the CLAUDE.md checks:

```bash
grep -n "uses-permission" app/build/intermediates/merged_manifest/release/processReleaseMainManifest/AndroidManifest.xml
"$(ls -d ~/Android/Sdk/build-tools/* | sort -V | tail -1)"/aapt2 dump permissions app/build/outputs/apk/release/app-release*.apk
```

The first prints nothing. The second prints only the package line.

Steps with instrumented tests also run `./gradlew connectedDebugAndroidTest` on the Pixel. Thanks to step 2, that only ever installs and uninstalls the **debug** app.

### Step 0: Docs commit

- **Files:** `docs/plans/milestone-2.md` (new, this plan, public), `docs/DESIGN.md`, `CLAUDE.md`, `README.md`.
- DESIGN.md records the decisions above, including answer 2's licence rule. CLAUDE.md's dependency rule is updated to match it. In README.md, only the dependency sentence under "No proprietary code" changes, to match answer 2.
- **Tests:** none; documentation only.
- **On the phone:** nothing.

### Step 1: Baseline, and the F-Droid comment (decision 8)

- **Baseline, before any change, not committed:** build the branch's starting point, which is main's commit, and save these in **`~/Projets/AppFiler-baseline/`**, outside the repository:
  - the merged release manifest;
  - the `releaseRuntimeClasspath`, `debugUnitTestRuntimeClasspath` and `debugAndroidTestRuntimeClasspath` trees, and `buildEnvironment`;
  - the `aapt2 dump permissions` output and the dexdump network count.

  They can be regenerated from main at any time.
- **Files:** `app/build.gradle.kts`, the comment above `dependenciesInfo` only. Wording:

  ```kotlin
  // Don't embed the dependency metadata block in the APK or bundle. It's
  // encrypted with a Google key, so only Google can read it, and an app
  // that sends nothing anywhere has no reason to carry it.
  ```

  It gives the privacy reason, and names no store (answer 6). The F-Droid sentence in `README.md` stays as it is.
- **Tests:** none exist yet. The build and lint must pass.
- **On the phone:** nothing changes.

### Step 2: Debug build installs beside the real one (approved, answer 9)

- **Files:** `app/build.gradle.kts` (`applicationIdSuffix = ".debug"` for debug), `app/src/debug/res/values/strings.xml` (`app_name` "AppFiler debug", with an SPDX header).
- **Why:** `connectedDebugAndroidTest` uninstalls the app it tested. Without the suffix, every test run would delete the real AppFiler and its tags, and a run fails outright if a release-signed build is installed.
- The release app ID stays `org.appfiler`. The permission removal uses `${applicationId}`, so it applies to both.
- **Tests:** build. Permission checks on release. The merged **debug** manifest also has no `uses-permission`.
- **On the phone:** install the debug build. "AppFiler debug" appears beside AppFiler, and the release install is untouched.

### Step 3: Tag-name rules, with the test framework

- **Files:**
  - `gradle/libs.versions.toml` and `app/build.gradle.kts`: JUnit, `androidx.test:runner` and `androidx.test.ext:junit`, and `testInstrumentationRunner`;
  - `app/src/main/java/org/appfiler/tags/TagName.kt`: `TAG_NAME_MAX_LENGTH`, normalising, validation and the `name_key`;
  - `tags/GraphemeCounter.kt`: the interface and the ICU implementation;
  - `app/src/test/java/org/appfiler/tags/TagNameTest.kt`;
  - `app/src/androidTest/java/org/appfiler/tags/IcuGraphemeCounterTest.kt`.
- **Tests:**
  - JVM, with a fake counter: trimming, collapsing whitespace, internal spaces kept, empty refused, 20 accepted and 21 refused, control characters and line separators refused, zero-width joiner allowed, NFC, case-insensitive keys ("Église"/"église"), case-only renames allowed;
  - On the Pixel: "e" plus a combining accent, 🇫🇷, 👨‍👩‍👧, 👋🏽 and 1️⃣ each count as 1; a 20-emoji name counts 20.
- **Checks:**
  - the `releaseRuntimeClasspath` diff is **empty**, since test dependencies don't reach the APK;
  - before/after diffs of `debugUnitTestRuntimeClasspath` and `debugAndroidTestRuntimeClasspath` show only the test artifacts in §7, with their resolved versions recorded;
  - the permission checks.
- **On the phone:** the instrumented tests pass. No visible change.

### Step 4: Room, KSP and schema v1

This step pauses part-way. First the build changes alone: I show the classpath and merged-manifest diffs, and wait for your go-ahead if anything differs from §7. Then the schema code. Both parts make one commit.

- **Files:**
  - `gradle/libs.versions.toml`, `build.gradle.kts` (KSP `apply false`), `app/build.gradle.kts` (KSP plugin, Room dependencies, `room.schemaLocation`);
  - `app/src/main/AndroidManifest.xml`: remove `MultiInstanceInvalidationService` with `tools:node="remove"`, with a comment saying why;
  - `app/src/main/java/org/appfiler/data/`: `TagEntity.kt`, `AppTagEntity.kt`, `AppTagRemovedEntity.kt`, `TagSource.kt` (with its converter), `TagDao.kt`, `AppFilerDatabase.kt`;
  - `app/schemas/org.appfiler.data.AppFilerDatabase/1.json` (generated).
- **Tests** (instrumented, in-memory Room database):
  - create, rename and delete a tag;
  - unique `name_key`, including "Église"/"église";
  - several tags per app;
  - deleting a tag cascades to both `app_tag` and `app_tag_removed`;
  - `source` round-trips all three values, and an unknown value fails;
  - foreign keys are enforced.
- **Checks:**
  - the `releaseRuntimeClasspath` diff matches §7;
  - the KSP processor classpath (`./gradlew :app:dependencies --configuration kspReleaseKotlinProcessorClasspath`) shows `room-compiler`'s tree as in §7, with resolved versions recorded;
  - `./gradlew buildEnvironment` before and after shows only the KSP plugin's artifacts added to the build classpath;
  - the merged manifest has no Room service and no `uses-permission`; aapt2;
  - the dexdump network count hasn't grown.
- **On the phone:** the instrumented tests pass. The app opens as before; the database isn't opened by the UI yet.

### Step 5: Tag repository and undo

- **Files:** `data/TagRepository.kt`, `data/TagDao.kt` (the queries the repository needs), `data/Positions.kt` (plain Kotlin), `data/UndoAction.kt`, tests.
- **Tests:**
  - JVM (`Positions`): append; move up, down, to top and to bottom; renumbering keeps hidden apps in their place relative to their neighbours.
  - Instrumented, for every row of the write-path table in §4:
    - adding deletes a removal record;
    - removing writes one, but only when a tag was really there;
    - multi-select apply and remove are one transaction, with one removal record per app;
    - every undo restores the exact rows, positions and sources;
    - undoing a tag delete brings back the same id, assignments, positions and removal records;
    - the invariant holds after a random sequence of operations.
- **On the phone:** the instrumented tests pass. No visible change.

### Step 6: Finding apps, and the reconciler

- **Files:**
  - `AndroidManifest.xml`: the `<queries>` element;
  - `apps/LaunchableApp.kt`, `apps/InstalledApps.kt`, `apps/AppReconciler.kt`, `apps/PackageState.kt`;
  - `TagRepository`: applying reconcile actions in one transaction;
  - tests.
- **Tests:**
  - JVM, on `AppReconciler`, with a fake lookup:
    - present;
    - updated with the same activity;
    - a single activity renamed and remapped, keeping position and source, including removal records;
    - a rename onto an activity that already has stored data is ambiguous: the old activity is hidden, its data kept, and nothing is merged (§2). `TagRepository` still merges without duplicates if it's ever asked to remap onto such a key, but that's only a safety net, tested on the Pixel in `TagRepositoryReconcileTest`;
    - an ambiguous rename keeps the data;
    - disabled and archived keep the data;
    - a first `NotFound` deletes nothing and hides the app;
    - a second `NotFound` 4.9 seconds after the first deletes nothing; at 5 seconds, it deletes both tables' rows;
    - a callback refresh before 5 seconds never deletes;
    - a package found between the two checks clears its record, and a later `NotFound` starts again;
    - a failed or aborted refresh between the checks deletes nothing and doesn't count as a check;
    - `UninstallCheck`: `ON_STOP` clears every record, so `NotFound`, stop, start and `NotFound` again deletes nothing; after a first `NotFound`, the next recheck is due at the first sighting plus 5 seconds;
    - a package with two launcher activities gives two entries;
    - nothing is changed when the query fails, is empty, or lacks AppFiler's own activity, or when one lookup fails.
  - Instrumented: a reconcile is all-or-nothing.
- **Checks:** the merged-manifest diff against the baseline adds only `<queries>`. The permission checks.
- **On the phone:** no visible change yet. The instrumented tests pass.

### Step 7: The app list

- **Files:**
  - `MainActivity.kt`;
  - `ui/theme/Theme.kt` (system light or dark, moved out of `MainActivity.kt`; dynamic colour on 12+, removed in step 12c);
  - `ui/MainViewModel.kt`, `ui/AppListScreen.kt`, `ui/AppRow.kt`, `ui/IconCache.kt`;
  - `res/values/strings.xml` and `res/drawable/` icons.
  - It adds the `ON_START` refresh, the `LauncherApps` callback, the 5-second recheck (cancelled on `ON_STOP`), the failed-query message, the first-use hint, and tap to open.
- **Tests:** JVM: alphabetical sorting with `Collator` (accents, case); the hint shows only while nothing is tagged.
- **Checks:** the CLAUDE.md permission checks, and **the networking check on the release APK, repeated** (§7, point 5). Until this step nothing opens the database, so R8 removes all of Room from the release APK, and the check in step 4 couldn't cover Room's code. From this step it's in the APK. The count must still be no higher than the baseline's.
- **On the phone:**
  - The list matches the launcher's apps, and an app with two icons shows twice. Tapping opens the app. The hint shows.
  - Install an app while AppFiler is closed: it's there on return. Install one while AppFiler is on screen: it appears (this is the callback check from §1). Uninstall one: it goes at once.
  - `pm disable-user` hides an app. `pm enable` brings it back. This is the visibility check from §2.
  - Dark and light, by the system setting. Largest font and display size: nothing is cut off.
  - TalkBack reads each row as one item.

### Step 8: Tag sheet, tags created in place, undo

- **Files:** `data/SheetEdits.kt` (plain Kotlin: the per-app decision of decision A), `TagRepository` (applying a sheet tap and restoring a snapshot, in one transaction), `ui/TagSheet.kt`, `ui/TagNameField.kt` (the counter and limit), `ui/UndoSnackbar.kt`, ViewModel changes.
- **Tests:**
  - JVM, `SheetEdits`, for **one app and for a selection**: which apps get the ordinary write and which get their snapshot back, after each tap; the mixed cycle; an appended position is above both the tag's and the snapshot's highest.
  - Instrumented, decision A against a real database:
    - one app, off → on → off: no removal record; and with a removal record from before the sheet opened, that record is still there, unchanged;
    - one app, on → off → on: the same position and the same source as before (seeded as `rule` to prove it isn't rewritten as `user`);
    - a selection of three apps (on, off, and off with a removal record), mixed → on → off → mixed: every app's rows in both tables are exactly as before;
    - a selection, on → off → on: every app back at its own old position, with no position shared by two apps;
    - closing the sheet and undoing restores the opening state for every app, and deletes a tag created in the sheet.
  - JVM: the ViewModel's undo slot (a new change replaces the pending undo; one sheet session gives one undo), and the name field's state (counter, error, confirm enabled) with the fake counter.
- **On the phone:**
  - Long-press an app, tap a tag: tagged in two taps. The hint goes.
  - Create a tag from the sheet. Past 20, the counter shows the error and confirm is disabled. An emoji counts as one. "Bible study" works. A duplicate name in a different case is refused with a message.
  - Type a name with the emoji keyboard, and with a Chinese or Japanese keyboard if one is installed: composing text isn't cut or doubled, and the counter is right once it's committed.
  - Tap a chip on, then off: the app is back to how it was. (The "same place in the tag" check needs a tag view, so it's in step 9.)
  - Toggle chips in the sheet, close it, and undo: everything done in that sheet is reversed in one step.
  - The TalkBack checks for this step are in step 13.
  - **Decision 4 checks, now that tags exist:** every row of the Pixel table in §2 except the parts marked *(step 9)*, and except the reboot and archive rows, which are in step 13.

### Step 9: Tag views and the tags screen

- **Files:** `ui/TagFilterRow.kt`, `ui/TagsScreen.kt`, `ui/TagActionsSheet.kt`, `ui/RenameDialog.kt`, ViewModel changes.
- **Tests:** JVM: the filter state (All or a tag, and what happens when the selected tag is deleted).
- **On the phone:**
  - The filter row appears with the first tag.
  - Selecting a tag shows its apps in order.
  - Create, rename (including a case-only rename) and delete a tag.
  - Deleting a tag shows "Deleted *Games* (*n* apps)". Undo brings back the tag, its apps and their order.
  - Largest font: tag names of 20 wide emoji don't break the layout.
  - **Moved here from step 8, because they need a tag view:**
    - In a tag view, long-press an app, tap that tag's chip off, then on: the app is back at the same place in the tag, not at the end.
    - The parts of the decision 4 table in §2 marked *(step 9)*: after an update, each app keeps its position in its tags; an update with AppFiler open on that tag's view; a re-enabled app is back in the same place in each tag.
  - The TalkBack checks for this step are in step 13.

### Step 10: Multi-select

- **Files:** `ui/SelectionTopBar.kt`, changes to `AppListScreen.kt` and `TagSheet.kt` (multi mode), and the ViewModel.
- **Tests:** JVM: the tri-state of a chip for a selection (on, off, mixed), and what each tap shows. The data side of decision A for selections is already tested in step 8.
- **On the phone:**
  - "Select more apps" from the sheet, then select five apps. Tag them in one go, and undo. Remove a tag from them in a tag view, and undo.
  - With a selection where some apps have a tag and some don't, tap the mixed chip three times: it goes on, off and back to mixed, and in that tag's view the apps are in their old order.
  - With TalkBack, "N selected" is announced and mixed chips read "partially checked".
  - Back leaves selection mode.
- **Changed after step 12 (maintainer, 2026-12-30):** the "Tag 5 apps" button at the bottom replaces "Tag…" at the top, with the hint line while only one app is selected; closing the selection's sheet after a change ends multi-select; chips on a selected row get an outline; and an opaque strip under the navigation bar on the list and the Tags screen. JVM tests: when the hint shows, and the selection after the sheet closes. On the phone, with screenshots: light, dark and wallpaper colours (removed in step 12c), the largest font, gesture and three-button navigation, the last row clear of the bottom bar in both modes, and the snackbar above the button.
- **Changed again by step 12a:** the button's label, ✕, and the carried tag.

### Step 11: Reordering through menus

The accessible path comes first, so it's never missing.

- **Files:** the sheets' Move actions, `semantics { customActions }` on app rows (in tag views) and tag rows, `UndoAction.Combined` and `TagRepository.undo` for a Move from the sheet (§6, "Undo for the sheet"), and ViewModel changes.
- Menus and TalkBack offer only the moves that do something: the first item has no "Move up", the last no "Move down", and a single item none. The undo snackbar says where the item went ("Moved Signal to position 2"), which TalkBack announces.
- **Tests:**
  - JVM: the `Positions` edge cases (first, last, a single item, hidden neighbours), and which moves a menu offers.
  - Instrumented, a Move from the sheet after chip changes: one undo restores the exact opening rows in both tables, positions and sources included, and deletes a tag created in the sheet; the same after the moved tag's own chip was turned off and on; a sheet that changed nothing gives the move's undo alone; and a combined undo is all-or-nothing.
- **On the phone:**
  - Move apps and tags with the menu actions, and undo each move.
  - In a tag view, change a chip in an app's sheet, then Move from the same sheet: the snackbar names both, and one Undo reverses both. Change a chip, then "Select more apps": the sheet's undo is still offered.
  - With TalkBack: the actions menu on a row offers the moves, and each one works and is announced.
  - The widget-facing order (the tag view order) matches.

### Step 12: Drag to reorder

- **Files:** `ui/reorder/DragReorder.kt` (Compose foundation gestures only, no library), the handles on app rows in tag views and on tag rows.
- **Tests:** JVM: the target index from a drag offset, with rows of different heights (large fonts).
- **On the phone:**
  - Drag apps within a tag, and drag tags, including past the edge of the screen in a long list. Undo a drag.
  - Each handle is a 48dp target.
  - The right-to-left, TalkBack and hidden-app checks for this step are in step 13.

### Step 12a: Carry the tag into multi-select, and undo a cancelled selection

Added by the maintainer on 2027-01-01, after a first-time user test. The rules are in §6, "The carried tag" and "Cancelling a selection". No schema change, dependency or permission.

- **Files:** `data/SheetEdits.kt` (which tags were added), `ui/TagSheet.kt` (the action's label, and "Done"), `ui/SelectionTopBar.kt` ("Cancel", the bottom bar and the selection rules), `ui/UndoSnackbar.kt` (the two new messages, and a cancelled selection in the undo slot), `ui/TagFilterRow.kt`, `ui/AppRow.kt` and `ui/AppListScreen.kt` (the tags shown on a row), `MainViewModel.kt`, `strings.xml`, `CHANGELOG.md`. `res/drawable/ic_close.xml` goes, since nothing uses it any more. `TagRepository` doesn't change.
- **Tests:**
  - JVM:
    - the carried tag: one added by tap or created; none; two; one added and turned off again; one turned off and on again; one added and another removed;
    - which selected apps lack the tag, in list order, and when "Add to Games" is enabled;
    - a carried tag that disappears is dropped and the selection kept;
    - when cancelling offers Undo (two or more apps), and what it restores: apps no longer listed and a deleted tag are dropped;
    - the undo slot: a cancelled selection replaces a pending undo; a write clears it; a new selection clears it but not the undo of a write;
    - the tags shown on a row, in All and in a tag's view.
  - Instrumented, the real ViewModel against a real database (`CarriedTagTest`):
    - "Add to Games" writes only the apps that lacked the tag, in list order, and Undo restores the exact rows;
    - Undo that deletes the carried tag, with "Add to Games" tapped straight after: nothing is written, and the selection stays;
    - Cancel with two apps, then Undo: the selection and its carried tag are back, and the database is unchanged;
    - Cancel with one app: the sheet's undo is still offered.
    - a new selection clears a cancelled one.
- **On the phone:**
  - Create a tag in an app's sheet, tap "Add more apps to…", select three more apps and add them. The snackbar counts three, and Undo removes the tag from those three only.
  - Do the same, but tap Undo on the sheet's snackbar while selecting: the button becomes "Choose tags for…", and the selection stays.
  - Cancel a selection, with the button and with Back, and undo each.
  - "Done" in the tag sheet, for one app and for a selection, does what swiping down does, with the same Undo. It hides while a new tag's name is typed. With many tags or the largest font, it stays in sight and the rest scrolls.
  - Cancel a selection, open Tags, then tap Undo: AppFiler goes back to the list, with the selection restored.
  - In a tag's view, the rows don't repeat that tag.
  - At the largest font and display size, with a 20-character tag name, every label wraps, nothing is cut off, and some of the list still shows above the bottom bar.
  - With TalkBack: the hint is announced when multi-select starts, along with "1 selected", and the rows in a tag's view are read without that tag.

### Step 12b: A beginner's guide

Added by the maintainer on 2027-01-01, after the same user test, and built after step 12c. The rules are in §6, "The guide", and the look is in DESIGN.md, "Look and feel". No schema change, dependency or permission.

- **Changed after the first build (maintainer, 2027-01-01):** the cards are charcoal with bright green text, not solid green, so they don't look like buttons. Their colours are in `ui/theme/Theme.kt`.
- **Files:** `ui/Guide.kt` (which card shows, and the stored progress), `ui/Controls.kt` (`GuideCard`, `guideRing` and the icon button), `ui/AppListScreen.kt` (step 1 and "?"), `ui/TagSheet.kt` and `ui/TagActionsSheet.kt` (steps 2 and 3), `ui/SelectionTopBar.kt` (step 4), `MainViewModel.kt` (what finishes each step), `res/drawable/ic_guide.xml` and `ic_help.xml`, `strings.xml`, `CHANGELOG.md`.
- **Tests:**
  - JVM (`GuideTest`): each step, skipping, replaying, "Done" at step 3, several tags added, steps finished out of order, and nothing before the progress is loaded. `ThemeTest`: the ring and the cards stand out on every surface, and the cards' text is readable.
  - Instrumented (`GuideProgressTest`), the real ViewModel: what finishes each step and what doesn't, and that progress, a skip and a replay are stored.
- **On the phone:**
  - Go through the four steps with a new tag. Each card closes as its step is done.
  - Skip on any card; then "?" starts again from step 1, at the top of All.
  - With TalkBack: each card is announced, and read just before its control, and "Skip for now" can be reached.
  - At the largest font and display size, with a 20-character tag name; in a right-to-left language; in light and dark; and with the system's animations off.
- **Result (maintainer, 2027-01-01):** passed a user test. The same tester who got stuck on 2026-12-30 now gets through the guide, and used "Skip for now" and "?" without trouble. Step 12b and the card colours are approved.

### Step 12c: One look and feel

Added by the maintainer on 2027-01-01. The rules are in DESIGN.md, "Look and feel". No new dependency or permission.

- **Files:** `ui/theme/Theme.kt` (AppFiler's light and dark schemes, every role set; dynamic colour removed), `ui/Controls.kt` (the shared buttons and the shared hint), every screen that has a button or a hint, `res/values/colors.xml`, `res/values-night/colors.xml` and `themes.xml` (the window's background while AppFiler starts), `CLAUDE.md`, `CHANGELOG.md`.
- **Tests:** JVM (`ThemeTest`), for both schemes: no role is bluish or left at a tinted Material default; backgrounds, sheets and bars are pure greys; text has a contrast of at least 4.5:1, and icons and outlines 3:1, on every surface they're used on.
- **On the phone, with screenshots in light and dark:** the list, a tag view, the tag sheet, multi-select and the Tags screen, including the hints and a snackbar.

### Step 13: Final checks on the release APK

No new code. Any fix this step turns up is its own commit, with its own diff for you.

1. `./gradlew clean assembleDebug assembleRelease lint test connectedDebugAndroidTest` passes, with no new lint warnings.
2. The source manifest's only `<uses-permission>` is the existing `tools:node="remove"` entry: `grep -rn "uses-permission" app/src`.
3. **The CLAUDE.md permission checks on the release APK:**

   ```bash
   grep -n "uses-permission" app/build/intermediates/merged_manifest/release/processReleaseMainManifest/AndroidManifest.xml
   "$(ls -d ~/Android/Sdk/build-tools/* | sort -V | tail -1)"/aapt2 dump permissions app/build/outputs/apk/release/app-release*.apk
   ```

   The grep prints nothing. `aapt2` prints only the package line.
4. The merged release manifest still has `android:allowBackup="false"` and `android:dataExtractionRules="@xml/data_extraction_rules"`, and that file still excludes every domain from both `<cloud-backup>` and `<device-transfer>`.
5. Merged-manifest component diff against the step-1 baseline in `~/Projets/AppFiler-baseline/`: only `<queries>`. Components that were there before, such as Compose's `androidx.startup.InitializationProvider` and profileinstaller's `ProfileInstallReceiver`, are named as already present on main.
6. `releaseRuntimeClasspath` diff against the baseline: only the artifacts in §7.
7. The dexdump network count is no higher than the baseline's.
8. **On the Pixel:**
   - the whole decision 4 table in §2, including the three uninstall rows, the **reboot** row and the **archive** row;
   - `adb install -r` of a newer debug build keeps every tag;
   - one pass of the whole app with TalkBack, and one at the largest font and display size, in dark mode;
   - **the TalkBack checks moved here from steps 8 and 9:**
     - in the tag sheet, the chips read "checked" and "not checked", and "Undo" can be reached in time after the sheet closes;
     - the filter row's chips read as tabs, selected or not;
     - on the Tags screen, each tag is read with its app count, and "Undo" can be reached in time after deleting a tag.
   - **the checks moved here from step 12:**
     - in a right-to-left language, the drag handles are on the other side and dragging works the same;
     - with TalkBack, each handle reads "Reorder *name*", and the Move actions from step 11 still do the same job;
     - in a tag view, disable `org.appfiler.testapp` (`adb shell pm disable-user`), drag other apps past its slot, then enable it again: it is back in its old place.

   The release-over-release check uses builds you sign by hand.

**Results (2027-01-01, on the Pixel, Android 17).** Everything that doesn't need the maintainer's hands has been run, on the build with the two fixes below.

- **Points 1 to 7: passed.**
  - 1: 147 JVM tests and 69 instrumented tests, none failed. Lint has the same single warning as the baseline (`ObsoleteSdkInt`).
  - 2 to 4: as described above.
  - 5: the only difference is `<queries>`.
  - 6: only the artifacts in §7: Room, androidx.sqlite, and `annotation-experimental` 1.4.1 → 1.5.0.
  - 7: 0 network references, the same as the baseline.
- **The §2 table**, with `org.appfiler.testapp` in the middle of a tag of 74 apps:

  | Case | Result |
  |---|---|
  | Update, AppFiler closed | Passed: same tags, same position |
  | Update, AppFiler on screen, in All and in the tag's view | Passed: same tags, same position |
  | Disabled, then enabled | Passed: hidden, then back in its place |
  | Archived | Partly checked, on 2027-01-01. `pm archive` is refused for an app with no installer on record. With one set, the test app was archived, and AppFiler's lookup reported it as archived, which keeps its tags. Archiving it with tags on, and restoring it, was not checked on the phone; the reconciler unit test covers the rule. |
  | Uninstalled, AppFiler on screen | Passed: hidden at the first reading, 4 seconds later; tags deleted within 8 seconds; untagged once reinstalled |
  | Uninstalled, AppFiler leaves first | Passed: hidden, nothing deleted, tags and position back once reinstalled |
  | Reinstalled within the 5 seconds | Passed: same tags, same position |
  | AppFiler's own update (`adb install -r` of a newer debug build) | Passed: every stored row identical |
  | Reboot | Passed, checked by the maintainer: every tag still there |
  | Real store update | Not run: the maintainer's |

- **The hidden slot (step 12):** passed. With the test app disabled, another app was dragged past its slot. Enabled again, it was back in the same slot.
- **Largest font and display size, dark mode, 20-character tag names:** passed on the list, a tag's view, the tag sheet, multi-select, the Tags screen and its dialogs, and the guide's four cards. Everything wraps or scrolls, and one whole app stays in sight above card 4.
- **Right-to-left** (Arabic, for AppFiler debug only): passed. The handles are on the left and dragging works the same. The arrows of cards 1 to 3 point down from the right, and card 4's from the middle.
- **The guide with the system's animations off:** passed. The four cards work and the ring stays still. With animations on, it pulses three times.
- **Fixed, each to be its own commit:**
  - Held sideways, multi-select showed no whole app while the hint was up. Now at least two whole apps show, with and without a carried tag, in All and in a tag's view, at font sizes 1.0 and 1.15, and with a 20-character tag name. Until the tag sheet's Undo message goes (about 10 seconds), it covers part of the second one. At the largest font and display size held sideways, every button stays whole and in reach, but All shows about one app, and a tag's view none, while the hint is up.
  - A tag's view could open scrolled past its first app: All and the tags shared one scroll position. Each view now opens at its first app, so going back to All also starts at the top.
- **TalkBack: not done.** The maintainer couldn't complete these checks by hand. The TalkBack pass, the TalkBack checks above, and every "with TalkBack" check in steps 10 to 12b are left to someone who uses TalkBack daily, during the alpha. Until then, AppFiler doesn't count as tested with TalkBack. The one thing checked is the "Tag" action, through Android's accessibility API (step 13a).
- **Still to do, by hand:** the real store update, and release over release.

### Step 13a: Tagging with TalkBack

Added by the maintainer on 2027-01-01. When the maintainer tried TalkBack for step 13, rows were read aloud, but double-tap and hold didn't open the tag sheet.

- **What was found.** Read through Android's accessibility API on the Pixel, with TalkBack off, a row was already long-clickable, with the label "tag", and performing that action opened the sheet. So nothing wrong was found in AppFiler, and the gesture itself is the likely cause. That isn't proven: the gesture can't be simulated without TalkBack.
- **What changed anyway.** "Tag" is a custom action on every app row, and with TalkBack on, card 1 and the list's hints explain it (§6, "The guide" and "TalkBack labels"). That includes the line in an empty tag's view, which also said "Long-press". "TalkBack on" means the system's touch exploration is on, and the wording follows it at once. No schema change, dependency or permission.
- **Files:** `ui/TalkBack.kt` (new), `ui/AppRow.kt`, `ui/AppListScreen.kt`, `strings.xml`, `CHANGELOG.md`.
- **Tests:** instrumented (`AppRowAccessibilityTest`), on a made-up app, read as accessibility nodes: "Tag" is offered and opens the sheet; it comes before the moves; the long-click still works, with its label; "Tag" isn't offered in multi-select. All 73 instrumented tests pass on the Pixel.
- **Checked on the Pixel, through Android's accessibility API and with TalkBack off:** the "Tag" action is on the test app's row, in All and in a tag's view, and performing it opens the sheet. Card 1's new wording showed while touch exploration was on, and went when it was off. The reworded hints weren't seen on screen.
- **Not done, with TalkBack itself:** opening the sheet with "Tag", in All and in a tag's view; hearing the new card and hints; and double-tap and hold. To be tested by someone who uses TalkBack daily, during the alpha.

### Step 13b: Fixes from the code reviews

Done on 2027-01-01, each with tests that failed before the fix:

- the tag sheet closes when its app is renamed or removed, or is given another name's tags (§6);
- tags of apps on an ejected SD card are kept (§2), not tested on a real card;
- a failed uninstall check is retried every 5 seconds, not in a tight loop (§2);
- Delete or Rename on a tag that has just gone does nothing, where it crashed;
- an app's new icon shows after an update (§1). Not checked by eye with a real update.

After them, all 153 JVM tests and 94 instrumented tests pass on the Pixel, lint gives the same one warning, and the release APK and its merged manifest have no permissions.

Two findings were left as they are, by the maintainer's choice: `Guide.kt` uses a core-ktx helper that `IconCache.kt` avoids, and `TagRepository` writes a few rows in two places.

### Required before the first alpha: a damaged database

Found by a code review on 2027-01-01, and built the same day. The SQLite library AppFiler ships deletes a database that SQLite reports as damaged, and AppFiler started again empty without a word. Nothing else holds a copy of the tags, by design.

- **Never deleted.** `KeepDamagedFactory` replaces the library's reaction to damage: it only notes it. The operation that failed ends first, then `AppFilerDatabase.startAgain` moves the files, closes the old database and opens a new one. In that order, because closing first can change the files. One change is SQLite's own: if opening fails, it writes a left-over `-wal` into the database as it closes it, before AppFiler can move them. Nothing in it is lost.
- **Where they go.** `databases/appfiler.db` becomes `databases/appfiler-damaged-2027-01-01-101500.db`, with its `-wal` and `-shm`, and its `-journal` on phones where Room uses one. If the name is taken, `-2` is added. If one file can't be moved, those already moved go back.
- **If they can't be moved,** AppFiler uses a database in memory until it stops, and tries again at the next start. The damaged database is then left open, since closing it could change the files. It does the same if a new database is damaged before it was ever read, so a failing phone can't fill up with damaged files.
- **In the app.** Everything in `MainViewModel` that reads or writes tags goes through `withTags`. What was being done is dropped, not repeated: it was about tags that are gone. The tag sheet, the selection and the pending undo go too.
- **The message** is at the top of the list, in every view, until it's closed. Whether it's due is read from the kept files, so it isn't lost if Android stops AppFiler. Only the names of the files the person was told about are stored, in `damaged.xml`.
- **What isn't covered.** Only damage that SQLite reports. A file emptied to zero bytes looks like a new database to SQLite, which reports nothing.
- **Tests:** `DamagedFilesTest` (JVM) for the moves; `DamagedDatabaseTest` (on the phone) damages the real file, at opening in three ways and in use in six, and checks the kept file against the damaged one, byte for byte.
- **Results (2027-01-01, on the Pixel):** all 157 JVM tests and 106 instrumented tests pass, lint gives the same one warning, and the release APK and its merged manifest have no permissions. Checked on screen with a damaged file: the message shows, stays after a restart, and doesn't come back once closed. Not checked: Android versions other than the Pixel's.
- **To check during the alpha, with TalkBack:** the person who uses TalkBack daily also tries this message. It should be read aloud when it appears, and "Close" should be easy to reach and should close it.

No schema change, dependency or permission.

## 9. Check against the hard constraints

Checked against every hard constraint in DESIGN.md, and the rules in CLAUDE.md that come from them.

| Constraint | How this plan keeps it | Checked in |
|---|---|---|
| No `INTERNET` permission, no library with network code | Room and androidx.sqlite only talk to the platform's SQLite. No other runtime library is added. | §7: AAR manifests read; steps 4 and 13: classpath diff, aapt2, dexdump count |
| No `QUERY_ALL_PACKAGES`; `<queries>` for `MAIN`/`LAUNCHER` only | One `<queries>` intent. `getApplicationInfo` only ever sees packages that intent makes visible. No `MATCH_UNINSTALLED_PACKAGES`. The cost of this is stated in §2. | Steps 6 and 13: merged manifest |
| No runtime permissions of any kind | The query, `getApplicationInfo`, `LauncherApps.Callback`, starting another app's launcher activity, and (milestone 4) `Settings.Global.BOOT_COUNT` need none. | aapt2 after steps 2, 3, 4, 6 and 13 |
| No proprietary dependencies. What ships is Kotlin, AndroidX and Compose only, Apache 2.0; build and test tools may use other free, GPL-compatible licences, or JUnit's EPL-1.0 | The APK gains only AndroidX Room and androidx.sqlite (Apache 2.0). Build and test tools add BSD-3-Clause and MIT artifacts, and JUnit (EPL-1.0), none of them shipped, all approved. | §7; step 13 classpath diff |
| No new dependency without approval | Everything is listed in §7 and approved. Steps 3 and 4 stop if a resolved tree has anything more. | Steps 3, 4 and 13 |
| No self-updating code | Nothing downloads or checks for anything. | — |
| `allowBackup="false"` and data-extraction rules excluding everything | Unchanged. The Room database and its WAL files are in the excluded `database` domain. Two SharedPreferences files are added. `guide.xml` (step 12b) holds one integer, how far the beginner's guide got, and no tags or app names. It's in the `sharedpref` domain, which the rules already exclude. Damaged databases are kept in the `database` domain, and `damaged.xml`, which holds only their file names, is in `sharedpref`: both excluded. | Step 13, point 4 |
| No data leaves the app except a user-started export | No export in milestone 2. Opening an app sends only an intent naming its launcher activity. | — |
| Builds stay offline (CLAUDE.md) | The KSP plugin and Room come from Maven Central and Google's repository, already configured. No Plugin Portal. Room's `sqlite-jdbc` unpacks a bundled native library at build time and downloads nothing. Lint's network checks stay off. | Step 4 |
| `ContextCompat.registerReceiver(…, RECEIVER_NOT_EXPORTED)` not used (CLAUDE.md) | `LauncherApps.Callback` isn't a broadcast receiver. | Code review of step 7 |
| Destructive migrations never used (DESIGN.md "Data model") | `fallbackToDestructiveMigration` never called. v1 is frozen at merge. | Code review of step 4 |
| Drag-to-reorder without a library (DESIGN.md) | Compose foundation gestures only. | Step 12 |

Nothing in this plan needs a constraint broken.

## 10. Changes to DESIGN.md, CLAUDE.md and README.md

Made in the step 0 docs commit, for review with the rest of that diff:

- **Hard constraints** (DESIGN.md and CLAUDE.md): the dependency rule becomes answer 2. What ships in the APK is Kotlin, AndroidX and Compose only, all Apache 2.0. Build and test tools may use other free, GPL-compatible licences, and JUnit's EPL-1.0. Every dependency needs approval.
- **Data model:** a tag name's rules (decision 3), the source on each assignment, and the record of tags removed by hand (decision 2). Storage names Room 2.x, with KSP at build time.
- **How things work:** a new "Updates, disabled, archived and uninstalled apps" paragraph (decisions 4 and B), and the reboot and failed-query rules under "New installs" (decision 5).
- **Interaction design:** first use and the hint, tap to open, long-press for the tag sheet, multi-select from the sheet, the sheet's return-to-opening-state rule (decision A), the menu equivalents, and a new accessibility paragraph (decision 7).
- **Build order:** milestone 2 adds the first-use hint (and, since step 12b, the beginner's guide). Dragging an app onto a tag is marked as not part of milestone 2, with no milestone chosen yet.
- **Open decisions:** disabled apps and work profiles become decisions. Tag names with spaces stays open only for the rule-file syntax.
- **Decisions:** dated entries for 2026-12-30, including "no F-Droid distribution".
- **README.md**, one sentence under "No proprietary code": "The only dependencies are Kotlin, AndroidX…" becomes "The only dependencies shipped in the app are Kotlin, AndroidX and Jetpack Compose, all under the Apache 2.0 licence." Nothing else in the README changes.

## 11. Questions for the maintainer

None open. Every question in revision 2 is answered (see "Decisions" above). The later README.md question was answered too: its dependency sentence now says "shipped in the app" (§10).
