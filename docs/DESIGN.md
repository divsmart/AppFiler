# AppFiler design notes

This is the working design: what's decided, what's still open, and the order things get built in. The README says what AppFiler is for users; this file says how it's built. When a decision changes, change it here first.

## What AppFiler is, and isn't

AppFiler is an ordinary Android app that sorts installed apps under user-defined tags and opens them from home-screen widgets and shortcuts. It is **not a launcher**: it never registers as a home screen, and the user's launcher stays exactly as it is.

It stays small on purpose: small enough for one maintainer to keep working through each new Android release. A feature that doesn't help organize apps under tags doesn't go in, however nice it would be.

## Hard constraints

These are fixed. Any change that breaks one is wrong, however useful it seems.

- No `INTERNET` permission, and no library that brings network code with it
- No `QUERY_ALL_PACKAGES`; app discovery uses a `<queries>` element for `MAIN`/`LAUNCHER` intents only
- No usage-access, storage or other runtime permissions—the goal is zero permissions the user has to approve
- No proprietary dependencies. What ships in the APK is Kotlin, AndroidX and Jetpack Compose only, all Apache 2.0. Build and test tools that never ship may use other free, GPL-compatible licences, plus JUnit's EPL-1.0. Every dependency, shipped or not, needs the maintainer's approval first
- No self-updating code
- `android:allowBackup="false"`, plus data-extraction rules that exclude everything (Android 12+), so nothing goes to cloud backup
- No data leaves the app except through an export the user starts and saves through the system file picker. A widget is drawn by the home-screen app, so that app receives the tag names, app names and icons of each widget the user has placed, and nothing else. The widget's setup screen says so

The test for every release: `aapt2 dump permissions` on the built APK should list no permissions. Checking the source manifest isn't enough, because libraries can merge permissions in at build time (`androidx.core` adds one, which the manifest removes with `tools:node="remove"`).

## Platform

| Decision | Value |
|---|---|
| Language and UI | Kotlin, Jetpack Compose |
| Minimum Android | 8.0 (API 26) |
| Target | The current Android version, kept up to date each year |
| App ID | **`org.appfiler`** (decided: the project owns appfiler.org) |
| Licence | GPL-3.0-or-later |
| Primary test device | Pixel running GrapheneOS |

API 26 is the floor because three things the design depends on arrived in it: `PackageManager.getChangedPackages()` (detecting new installs without broadcasts), `ApplicationInfo.category` (the fallback for automatic tagging) and `ShortcutManager.requestPinShortcut()` (pinned tag shortcuts).

## Data model

- **App**: identified by package name plus launcher activity, since one package can have more than one launcher icon. Name and icon are read from the system each time, never stored.
- **Tag**: a name chosen by the user, with an order and an optional icon or colour.
- **Assignment**: links an app to a tag. Many-to-many: an app can have any number of tags. Each assignment records its source (user, rule or category) and the app's position within the tag.
- **Removed tag**: a record that the user removed a tag from an app by hand, so rules and categories never put it back. It's in the schema from version 1.
- **Apps on other storage**: which of the apps above were last seen on an SD card or other storage that can be taken out. Only their package names, to keep their tags while the card is out.
- **Rule**: a pattern and a tag, from the rule file.
- **Widget**: the tags a placed widget shows, which one is selected, its text size, whether app names show, and, with one tag, whether its name shows on top. It's in the same database as the tags, so that a widget can never point at the wrong tag after a damaged database is replaced.
- **Launch count**: per app, counting only launches made through AppFiler. Used for "most used" sorting.

**Tag names** have at most 20 user-visible characters: an emoji, a flag or an accented letter counts as one. The limit is a single constant in the app, not a database constraint. Spaces are allowed. Names are unique ignoring case, and can't contain tabs, newlines or other control characters, which would break the rule file's line format.

Storage is Room 2.x (AndroidX) in the app's private storage, with its code generated at build time by KSP. The database schema is exported and versioned from the first release. Every schema change ships with a migration and a test that it keeps existing tags, and destructive migrations are never used.

**A damaged database is kept, never deleted.** If SQLite reports the database as damaged, at opening or later, AppFiler moves it aside, with the files SQLite keeps beside it. They stay in the same private folder, which the backup rules exclude, under a name with the date and time. An earlier one is never overwritten. AppFiler then starts again with an empty database, and a message at the top of the list says so until the person closes it. It says the damaged file has been kept, and doesn't promise that the tags can be recovered. If the files can't be moved, they stay where they are, and AppFiler works from memory: the message then also says that new tags will be lost. AppFiler never removes the kept files. They go when it's uninstalled or its storage is cleared.

## How things work

**Finding apps.** Query the package manager for activities matching `MAIN`/`LAUNCHER`. That's every app with a launcher icon, and nothing else. Apps with no launcher activity never appear, and the README says so, so nobody expects more.

**New installs.** On each start, call `getChangedPackages()` with the last sequence number seen. New apps are matched against the rules; anything no rule matches goes to the "Other Apps" inbox. No permanent broadcast receiver is needed.

Sequence numbers restart when the phone reboots, so the last one is stored with the boot count (`Settings.Global.BOOT_COUNT`). If the boot count has changed, the stored number is ignored and AppFiler compares the full launcher query with the apps it knows. `getChangedPackages()` only ever adds apps to the inbox. It never causes a deletion.

**Updates, disabled, archived and uninstalled apps.** Each time AppFiler comes to the foreground, it compares the full launcher query with its stored tags. An app missing from that query is never taken as uninstalled on that evidence alone.

- An updated app keeps its tags. If an update renames the app's only launcher activity, the tags move to the new one.
- A disabled app, or an archived one (Android 15+), is hidden but keeps its tags. Re-enabling or restoring it brings it back where it was.
- Only an uninstall removes tags. It's confirmed by asking the package manager about that package: it must report the package as not installed twice, about 5 seconds apart, while AppFiler stays on screen. If AppFiler leaves the screen first, nothing is deleted, and the next refresh starts again.
- An app last seen on an SD card, or any other storage that can be taken out, is hidden when it goes missing and always keeps its tags. Android gives AppFiler the same answer for an ejected app as for an uninstalled one. So an app uninstalled from a card leaves its tags behind, hidden. An app moved to a card that is ejected before AppFiler next opens isn't protected, because AppFiler last saw it on the phone's own storage.
- A failed or empty query, or one that doesn't include AppFiler itself, changes nothing.
- Without `QUERY_ALL_PACKAGES`, "not installed" also covers an app that an update has made invisible, by removing its launcher icon. That app loses its tags, after the same two checks. It has no launcher icon at that point, so it couldn't appear in AppFiler anyway.

**Automatic tagging.** Rules first, then Android's own category (game, audio, video, image, social, news, maps, productivity) for apps whose developer set one. See "Interaction design" for how user choices take priority.

**Widgets.** There is one widget type. When it's placed, the user picks which tags it shows. With one tag there's no tab column, and it works as a per-tag widget, with the tag's name on top unless that's turned off. Tapping the name opens the tag in AppFiler. With several tags it adds a vertical tab column, in the order set in AppFiler. A tab shows the tag's name, which can be just an emoji. Favorites is an ordinary tag: AppFiler doesn't create it or treat its name specially, and whoever wants it first drags it to the top of the Tags screen. Each widget instance remembers its selected tab. Widgets scroll vertically only. Tapping an icon opens that app directly. Widget text size and an option to show icons with or without names are part of the first widget version. Widgets are built with plain `RemoteViews`. Glance (AndroidX) would add four permissions and a library that isn't under Apache 2.0.

A scrolling tab column beside a scrolling app grid works on the Pixel, tested with a throwaway widget. The details of sizes, redraws and empty widgets are in `docs/plans/milestone-3.md`. In summary:

- **Sizes.** The tab column is always wide enough to read a name like "Favorites" at the normal font size, and a longer name wraps onto a second line. A widget with one tag can be smaller, since it has no column.
- **How many apps fit** depends on the phone's display, because Android limits the memory of a widget's images. When a tag has more, the widget says so, and a tap opens the whole tag in AppFiler.
- **What can be out of date.** The widget is redrawn when something changes in AppFiler, when it's used, and when Android asks. Nothing listens for apps being installed or removed while AppFiler is closed. So an uninstalled, disabled or updated app can look as it was until then. Tapping one that's gone says so.
- **The widget only reads.** It never runs the uninstall check and never deletes a tag.
- **Not on the lock screen.** AppFiler asks Android not to offer the widget there, since anyone holding the phone could read it.

**Shortcuts.** Pinned shortcuts that open AppFiler straight to one tag, or to the inbox.

**Export and import.** Through the system file picker, so no storage permission is needed. One plain-text file holds tags, assignments and rules, readable by a person.

## Interaction design

The aim: organizing should be close to effortless. The user should rarely have to file anything by hand, and when they do, it should take one or two taps.

**First use.** AppFiler opens straight on the list of apps, with no welcome screen. A short beginner's guide goes with the person through their first tag: four cards, one at a time, each pointing at the real control. They are "Press and hold an app", "Make your first tag", "Put more apps in Games" and "Tap apps, then Add to Games", always with the real tag's name. A card closes when the person does that step, and the next one appears when they reach it. Nothing is dimmed or blocked, and every control keeps working. "Skip for now", on every card, ends the guide, and the "?" button in the list's top bar starts it again.

**The "Untagged" view.** Next to "All", "Untagged" shows only the apps without any tag. It isn't a tag: it can't be renamed, reordered or given to a widget. In milestone 4, the inbox replaces it.

**Hints for people without the guide.** Where a card isn't showing, the one-line hints do its job: on the list, "Long-press an app to tag it.", which goes once any app has a tag, and in multi-select, a line above the button.

**Tapping an app opens it. Long-pressing it opens its tag sheet**, so tagging an app takes two taps: long-press, then tap the tag.

**Automation first.** From milestone 5, on first run, rules and Android's categories file every app they can. The app reports the result ("48 apps filed, 12 waiting in the inbox") rather than presenting everything unsorted.

**The inbox is the to-do list.** Untagged apps wait in "Other Apps", each showing suggested tags as chips. One tap accepts a suggestion. An empty inbox means everything is organized.

**Tag chips for filing.** An app's tag sheet shows the tags as chips that toggle on and off with a tap. Because an app can carry several tags, chips are faster than dragging an app to each tag in turn. Each tap is saved at once. A "Done" button at the bottom of the sheet closes it just as swiping down does. It is always in sight, except while a new tag's name is being typed. In the list, each app shows the tags it has. A tag's own view leaves that tag out and shows only the app's other tags.

**Multi-select.** From an app's tag sheet, "Select more apps" starts selecting. Then a tag can be applied to, or removed from, all of them in one action. The next step is always in sight: a full-width "Choose tags for 5 apps" button at the bottom opens the tag sheet for the selection, and until a second app is selected a line says "Tap the apps you want to tag." Once the sheet has changed a tag, selecting is done.

**The tag carries over.** If exactly one tag was just added to the app in its sheet, "Select more apps" becomes "Add more apps to Games", and the button at the bottom becomes "Add to Games", which adds the tag to the selected apps that lack it and ends selecting. The button always names the tag the apps will get. "Choose other tags", under it, opens the tag sheet instead.

**A selection isn't lost by accident.** "Cancel" or Back leaves multi-select. If two or more apps were selected, Undo brings the selection back, with its carried tag.

**The tag sheet remembers how it opened.** Turning a tag back to how it was when the sheet opened restores exactly what was there, for one app or a selection: an app turned off and on again keeps its place in the tag and the source of its tag, and a tag turned on and off again leaves no record of a removal.

**AppFiler learns from manual filing.** When the user files an app by hand, AppFiler offers to turn that into a rule, for example: "File other apps from dev.soupslurpr under Writing too?" Accepting adds a line to the rule file. Declining changes nothing, and the app can be told not to ask again for that developer.

**Drag and drop for ordering.** Drag to reorder apps within a tag and the tags themselves; widgets follow that order. Dragging an app onto a tag also files it, as a shortcut. Home-screen widgets can't support dragging inside them (Android only lets launchers move or resize a whole widget), so all rearranging happens in AppFiler.

**Undo instead of confirmations.** Every change that is hard to reverse by hand can be undone for a few seconds, so no action needs an "Are you sure?" dialog. Creating and renaming a tag have no Undo: they are easily reversed by hand, by renaming it back or deleting the new tag, and they end any Undo still on offer. Changes made in the tag sheet are undone together, from one "Undo" shown when the sheet closes. A Move made from the sheet is undone together with them. Cancelling a selection of two or more apps can be undone too, although it changes no tags. Only the latest undo is on offer.

**Tags created in place.** A new tag can be created from inside the chip list, without leaving the current screen.

**Accessible alternatives.** Every drag action has a menu equivalent for people who can't drag easily or use a screen reader. The tag sheet (on long-press) and the tag actions offer "Move up", "Move down", "Move to top" and "Move to bottom", and TalkBack offers the same as custom actions.

**Tagging with TalkBack.** Every app row has a "Tag" action in TalkBack's actions, first in the list, which opens the tag sheet. Nobody has to double-tap and hold. When TalkBack is on, the guide's first card and the list's hints describe that action instead of a long-press.

**Accessibility.** AppFiler follows the system theme, light or dark, in its own colours (see "Look and feel"), and the system font size, with nothing cut off at the largest size. Touch targets are at least 48dp. Every control has a TalkBack label, and a selection or a change is announced.

**User choices win.** Tags the user sets or removes by hand are never overridden by rules or categories. Each tag on an app records where it came from: user, rule or category.

Drag-to-reorder must be built with what Compose provides, without adding a reordering library, in line with the dependency rule.

Dragging an app onto a tag to file it isn't part of milestone 2. When it's built is still to be decided.

## Look and feel

Nothing in AppFiler should look as if it came from a different app. So its colours are its own, the same on every phone and every Android version, and never the wallpaper's (dynamic colour). Light or dark follows the system. Both schemes are in `ui/theme/Theme.kt` and set every colour role, so no Material default shows.

- **Backgrounds, sheets and bars** are neutral greys with no tint: charcoal in dark, near-white in light.
- **The accent** is `#79FF79`, with `#10240F` on it. Bright green is never text, or a lone icon, on a light background: there, `#10240F` takes its place.
- **Filled buttons** are `#79FF79` with `#10240F` text in both themes, and stand out most on any screen.
- **Text buttons** are `#10240F` in light and `#79FF79` in dark.
- **Snackbar buttons** such as "Undo" take whichever of the two is readable there. A snackbar is dark in the light theme and light in the dark one, so that's `#79FF79` in light and `#10240F` in dark.
- **Disabled buttons** are grey.
- **Hints**, lines that say what to do or why a list is empty, have a `#79FF79` bar down the leading edge and text in the normal text colour. They have no fill or outline, so they don't look like buttons.
- **Solid green is something you tap, and charcoal with green text is something you read.** Guide cards and buttons never share a look, so nobody mistakes one for the other. "Skip for now" is the one exception: a quiet text button on the card.
- **The beginner's guide** has charcoal cards (`#242424`) in both themes, with an arrow pointing at the control. The title, icon, step count and "Skip for now" are `#79FF79`, and any smaller text is light grey (`#C4C4C4`). In dark, a `#79FF79` outline goes around the card and its arrow; in light there's none, because charcoal stands out by itself. The control has a `#79FF79` ring with thin `#10240F` edges, a small gap away from it, so it stands out around a green button too. The ring pulses three times, then stays still, and doesn't pulse if the system's animations are off.
- **"On" chips, the selected filter and selected rows** have a quiet green tint. A tick or a checkbox shows the state too, so it never depends on colour alone.
- **Tags** are that same darker, quiet green by default: `#29422A` in dark, and its light counterpart `#D8F0D8` in light. When tag colours arrive in milestone 3, a tag without a chosen colour keeps it. `#79FF79` is never offered as a tag colour: it stays reserved for buttons, hints and the beginner's guide, along with the small control details below.
- **Checkboxes, the text cursor and a focused field's outline** are `#10240F` in light and `#79FF79` in dark. Other outlines and icons are grey.
- **Errors** are red, the one other colour.
- **The launcher icon** is a `#79FF79` folder with four apps cut out of it, on dark slate (`#2A2E35`). That slate is used only there: the app's own backgrounds stay neutral grey. The folder fits the 66dp safe zone, so no icon shape clips it, and the same drawing is the monochrome layer for themed icons.
- **Contrast**, in both themes: at least 4.5:1 for text, and 3:1 for icons and for outlines that show a control or its state. A unit test checks the schemes.

Every button and hint is one of the shared components in `ui/Controls.kt`, including the ones added later.

## Rule file format (draft)

```
# Comments start with #
dev.soupslurpr.appverifier   Security
dev.imranr.obtainium         Security
dev.soupslurpr.*             Tools
```

- One rule per line: an app ID or pattern, whitespace, then a tag name
- A trailing `*` matches any app ID with that prefix
- An app matching several rules gets every matching tag
- Lines that don't parse are reported to the user, never silently dropped

You never need to edit the rule file. Filing happens in the app, and the file is for power users and for sharing.

The line format is decided (see "Decisions"). Details not yet settled, such as the pattern syntax, are open for comment on the forum: https://discuss.appfiler.org. They may change before milestone 5.

## Build order

Each milestone ends with a working build installed on a real phone, and the hard constraints checked.

1. **Skeleton.** Empty Compose app, final app ID, manifest with no permissions, release signing set up. Builds and installs.
2. **App list and tags.** List launchable apps; create, rename, reorder and delete tags (including in place from the chip list); assign apps with tag chips and multi-select; drag to reorder; menu equivalents; undo; the beginner's guide and the hints. The plan is `docs/plans/milestone-2.md`.
3. **Widgets, then tag colours.** First, one widget type with optional tag tabs, opening apps in the order set in AppFiler, and the "Untagged" view. **The first alpha comes after that.** Then, in the next version, an optional colour for each tag (see "Look and feel" for the default). The plan is `docs/plans/milestone-3.md`.
4. **Inbox.** New-install detection and the "Other Apps" view, with suggested-tag chips. It replaces milestone 3's "Untagged" view.
5. **Rules.** Rule file parsing, automatic tagging, Android-category fallback, the first-run summary, and offering to turn manual filing into rules.
6. **Export and import.**
7. **Shortcuts and polish.** Pinned tag shortcuts, "most used" sorting.
8. **First release.** Signed APK on GitHub Releases with the certificate fingerprint in the README and the APK checksum in the release notes; the release checks above passed; `assetlinks.json` live on appfiler.org; submitted to Privacy Guides' Verified Apps; split APKs ready for Accrescent.

## Open decisions

- **Rule file pattern syntax**: whether a trailing `*` prefix match is enough, pending feedback.
- **Tag names with spaces in the rule file**: spaces in tag names are allowed (see "Decisions"). Proposal for the rule file: everything after the first run of whitespace is the tag name, so `app.id   Bible study` works.

## Decisions

- **2026-11-24: rule file format.** Plain `app.id Tag` lines. Decided in [GitHub Discussion #5](https://github.com/divsmart/AppFiler/discussions/5) with DryfterX.
- **2026-11-24: starter rules.** A starter rule file covers stock apps only, starting with GrapheneOS's own apps. It's offered at first run and never applied silently. Every package name is verified before it goes in. Decided in [GitHub Discussion #5](https://github.com/divsmart/AppFiler/discussions/5) with DryfterX.
- **2026-11-26: tags, not labels.** AppFiler calls them tags. Tags is the modern word (hashtags, tag clouds, Kvaesitso's tags), shorter on widgets and buttons, and makes it clear one app can carry several. Labels came from Apps Organizer/Apps2Org, whose README already called it "label/tag based". Agreed in the open on the forum: https://discuss.appfiler.org/d/6-tags-or-labels
- **2026-11-26: one widget type, with optional tag tabs.** This settles the old open question of one widget per tag versus one widget with tag tabs: the single widget type does both, depending on how many tags it's given to show. See "Widgets" under "How things work". Thanks to DryfterX for the mockup in [GitHub Discussion #4](https://github.com/divsmart/AppFiler/discussions/4).
- **2026-11-27: release signing key created.** Details under "Release and signing". The fingerprint is published now, ahead of the first release, so it can be checked against every future build.
- **2026-12-30: milestone 2 plan approved.** Decided by the maintainer. The details are in `docs/plans/milestone-2.md`. In summary:
  - **Dependency licences.** "Apache 2.0 only" covers what ships in the APK. Build and test tools may use other free, GPL-compatible licences, plus JUnit's EPL-1.0, because it's never shipped. Each still needs approval.
  - **Room 2.8, with KSP.** Approved as the storage library and its build-time code generator.
  - **Schema version 1** records each assignment's source, and the tags the user removed by hand.
  - **Tag names**: at most 20 user-visible characters, spaces allowed (see "Data model").
  - **Disabled and archived apps** are hidden and keep their tags. Only an uninstall confirmed twice removes them (see "How things work").
  - **Work profiles and other users**: AppFiler shows the apps of the profile it runs in. Each profile's copy has its own tags, and there's no cross-profile view. It's tested in the main profile only, and other profiles aren't treated as bugs.
  - **First use, tap and long-press, accessibility**: see "Interaction design".
  - **No F-Droid distribution.** AppFiler isn't distributed through F-Droid.
- **2027-01-01: the tag carries into multi-select, and cancelling a selection can be undone.** A first-time user test showed that, after making a tag and selecting more apps, it wasn't clear which tag they would get, and that ✕ lost the selection. See "Interaction design", and step 12a in `docs/plans/milestone-2.md`.
- **2027-01-01: AppFiler's own colours, not the wallpaper's.** This replaces the dynamic colour chosen on 2026-12-30, so that the whole app has one look. See "Look and feel".
- **2027-01-01: a beginner's guide.** This replaces "no tour", decided on 2026-12-30. There's still no welcome screen. The first user test is why: with only one-line hints, a first-time user couldn't tell which tag the apps they were selecting would get, and lost the selection by tapping ✕. Step 12a fixed those two points; the guide shows the whole way through. The guide points at the real controls while the person does the real thing, so there's nothing to read first and remember. It also covers the "first-run explanation" planned for milestone 7, which is dropped from there. See "First use", and step 12b in `docs/plans/milestone-2.md`.
- **2027-01-01: a damaged database is kept.** The SQLite library AppFiler ships deletes a damaged database by default. Nothing else holds a copy of the tags, so AppFiler sets it aside instead and tells the person. See "Data model".
- **2027-01-01: milestone 3 plan approved.** Decided by the maintainer. The details are in `docs/plans/milestone-3.md`. In summary: widgets use `RemoteViews`, not Glance; Favorites is an ordinary tag, not pinned (this changes what was said in [Discussion #4](https://github.com/divsmart/AppFiler/discussions/4)); tabs are names, which can be an emoji, not icons; the home-screen app receives what a placed widget shows; no widget on the lock screen; no periodic refresh; seven tag colours.
- **2027-01-01: the first alpha comes after the widgets.** Tag colours, the second half of milestone 3, follow in the next version. Before this, the alpha was to have both.

## Release and signing

- The release key was created on 2026-11-27: RSA 4096, PKCS12, alias `appfiler`, owner `CN=AppFiler, O=AppFiler`. It lives outside the repository and is backed up offline. Losing it means users can't update, so the backups are tested by restoring them before the first release.
- The maintainer generates and uses the key by hand. AI tools never create, read or handle it or its password.
- Gradle reads the key's path and password from `keystore.properties`, which is git-ignored, like the key file itself.
- SHA-256 certificate fingerprint: `61:50:B0:89:BC:ED:7C:AB:6C:54:D7:D8:C8:12:82:1E:2A:B2:94:1F:20:3F:A7:2B:87:31:F2:DC:58:E4:E9:22`. It's published in the README, on the website and in release notes. Only SHA-256 is published, never SHA-1.
- `https://appfiler.org/.well-known/assetlinks.json` publishes the package name and fingerprint. It's served directly on the bare domain, not through a redirect to www, so that verifiers can fetch it.
- With the first release, AppFiler is submitted to Privacy Guides' Verified Apps database (github.com/privacyguides/verified-apps, app-submission issue).

Before every release, these checks must pass. They're run by hand at first, and become a script once releases are regular:

1. `aapt2 dump permissions` on the built APK lists no permissions.
2. The merged manifest has `android:allowBackup="false"` and the data-extraction rules excluding everything.
3. `apksigner verify --print-certs` shows the published SHA-256 fingerprint, not a debug key.
4. No new dependency has come in, directly or transitively, since the last release without being reviewed.
