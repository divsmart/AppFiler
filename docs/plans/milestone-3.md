# Milestone 3 plan: widgets and tag colours

Status: **approved on 2027-01-01**, revision 6. Revision 5 took in the points of a second review, during step 2. Revision 6, before step 4, adds "Show tag name", makes Small the default text size, puts the first alpha after pull request 1, and takes in reviews of steps 2 and 3. The maintainer accepted every recommended answer in §1, with additions (questions 1, 12 and 13), and asked for the "Untagged" filter. The widget test is complete, and its results are in §2.

Milestone 3, from DESIGN.md "Build order": *One widget type with optional tag tabs, opening apps in the order set in AppFiler. An optional colour for each tag.*

It's two pull requests: the "Untagged" filter and widgets (steps 1 to 7), then tag colours (steps 8 to 10). **The first alpha comes after the first one.** Tag colours follow in the next version. Work goes one step at a time, and each step stops for review.

Out of scope: the inbox (milestone 4), rules (5), export (6), launch counts and pinned shortcuts (7).

## Already decided

| # | Decision | Where |
|---|---|---|
| 1 | `RemoteViews`, not Glance, which would add four permissions and a BSD-3-Clause library. No new permission and no new library. | §8 |
| 2 | One widget type. One tag gives a plain grid; several add a scrolling tag column beside the scrolling grid. | §3 |
| 3 | Widget text size, and icons with or without names, are in the first version. | §3 |
| 4 | Tag colours are a small fixed set, readable in light and dark. The darker green is the default. `#79FF79` is never offered. | §7 |
| 5 | No background receiver for uninstalls. | §4 |
| 6 | An "Untagged" filter in the list. | §10, step 1 |

## 1. Questions, all answered by the maintainer on 2027-01-01

Answers 2 and 3 were looked at again after the small-size check (§2), and stand.

| # | Question | Answer |
|---|---|---|
| 1 | **What is "Favorites"?** DESIGN.md and the README promise it at the top of the tag column, but AppFiler has no such thing. | **An ordinary tag.** Anyone who wants favourites makes a tag with that name, or any other, and drags it to the top of the Tags screen. AppFiler never creates it, and never treats the name specially, which would break in other languages and on a rename. DESIGN.md's "pinned at the top" is changed to say this. |
| 2 | **Does the first tag stay fixed while the others scroll?** That's what "pinned" suggests, and it was promised in [Discussion #4](https://github.com/divsmart/AppFiler/discussions/4). | **No: it's first, and scrolls with the rest.** The smallest widget has room for about four tags, so a fixed one would leave three places for all the others. The cost: with many tags, getting back to the first one can take a swipe. |
| 3 | **Can a tab be an icon?** DESIGN.md says "text, an emoji or an icon". | **Not in this milestone.** A tag's name can already be just an emoji, which gives a small tab. Icons would need a set of drawings and a picker. |
| 4 | **Is it all right for the home screen to receive tag names?** A widget is drawn by the home-screen app, so that app gets the widget's tag names, app names and icons. It can see the apps already, but a tag such as "Health" is new to it. | **Yes, because the person places the widget.** Write it into DESIGN.md next to "No data leaves the app". The setup screen says it in one line. |
| 5 | **May the widget appear on the lock screen?** Recent Android versions can offer home-screen widgets there, where anyone holding the phone could read it. | **No.** AppFiler opts out. Android leaves it to each lock screen to respect that. |
| 6 | **Should the widget also refresh by itself every so often?** Without it, an uninstalled app's icon can stay until the widget or AppFiler is next used. | **No.** Android allows it at most every 30 minutes, and it would run AppFiler in the background all day for a rare case. |
| 7 | **Where are widgets managed in AppFiler?** | **A "Widgets" button on the Tags screen.** It lists the placed widgets, to change each one, and has "Add a widget". Android's own "edit widget" button isn't on every version or launcher. |
| 8 | **How does a first-time user hear about the widget?** | **One line, once:** after the first tag has an app, "Put Games on your home screen", with "Add widget" and "Close". It waits for the guide to finish, and doesn't add a fifth card. |
| 9 | **How do we test Android 8 to 12?** They fill widget lists in a different way, which the Pixel can't show faithfully. It needs the Android emulator and an Android 8 image: a large download, with a licence only you can accept. | **Yes, before the first alpha**, in step 7. If not, the README says widgets are untested on Android 8 to 12. (The question first said 8 to 11; the widget test moved Android 12 to this group.) |
| 10 | **Which colours?** | **Seven:** Green (the default), Teal, Blue, Purple, Pink, Orange, Yellow. No red, which means an error, and no grey, which means disabled. The values are in §7. |
| 11 | **Where do colours show?** | **Wherever a tag's name is a chip or a tab:** the list, the tag row, the tag sheet, the Tags screen and the widget. Never on app rows, buttons or hints. |
| 12 | **What if a tag has more apps than a widget can hold?** (Added by the maintainer.) | The limit is **worked out from the phone's current display**, never a fixed number. The widget **says when some apps aren't shown**, and a tap opens the full tag in AppFiler. |
| 13 | **How small can a widget be?** (Added by the maintainer.) | With a tag column, never so narrow that "Favorites" can't be read at the normal font size. A long name wraps onto two lines before it's cut. A widget with one tag can be smaller, and the setup screen says so. |

## 2. What the widget test showed

From `~/Projets/AppFiler-widgettest/RESULTS.md`, outside the repository. Pixel 8a, GrapheneOS, Android 17, stock launcher.

- **Scrolling:** the tag column and the grid scroll separately.
- **Changing tag:** the column stays where it was, which is right. The grid stays scrolled down too, which is wrong: the new tag opened at item 22. Sending it to the top in the same update (`setScrollPosition`) fixes that. Putting in a fresh grid doesn't work: the launcher leaves it empty.
- **Speed:** about 0.3 seconds from the tap to the new grid, and 0.9 if Android had stopped the app. Sending only part of the update isn't faster.
- **The app stopped by Android:** the widget stays, and tapping a tag works (8 of 8).
- **Force-stopped:** Android blanks the widget until the app is opened. It then comes back on the same tag.
- **The older way of filling lists, on this phone:** the highlighted tag fell behind the grid in 3 of 4 taps in one check. So it's used only where it's needed.
- **Memory:** an icon takes about 76 KB at this phone's display setting, so about 200 reach the limit.
- **The smallest size** is about 164 × 203dp: four tags and one column of icons. Both lists still scroll separately, and a change of tag is as fast. At 30% of the width, the tag column cut names to one letter, so the real widget has a minimum width for it (§3).
- **Two copies** keep their own tags, also after the app is killed or force-stopped. Tapping one never changed the other.
- **After a force stop,** the tag column is back at its top, so the selected tag can be out of sight (§3).

**Not tested there:** a restart, large text, TalkBack, resizing in use, light theme on the home screen, other launchers, and any Android but 17. Steps 2 to 7 cover them, except TalkBack (§9), other launchers, and Android versions between 8 and 17.

Read in Android's source (Android 16, and 10 for the memory limit), not run:

- **Pinning skips setup.** When an app asks the stock launcher to add a widget, the launcher doesn't open the widget's setup screen. It only tells the app that the widget was added. §6 depends on this.
- **Icons have a memory limit:** 6 bytes for each pixel of the screen, for all the images in one widget. Going over makes the update fail. §3 says what AppFiler does.
- **Android asks for an update** when a widget is added, after a restart, and after AppFiler is updated or leaves the "force stopped" state.

## 3. The widget

### Choosing its tags

- Adding the widget from the launcher opens AppFiler's setup screen: every tag with a checkbox, in AppFiler's order, then the text size (Small, Medium, Large; Small is the default), "Show app names" and, with one tag only, "Show tag name". The button at the bottom reads "Add widget", and is enabled once a tag is ticked.
- **One line says who sees it:** "Your home screen app can see the tags and apps in this widget."
- **Back cancels**, and the launcher then removes the widget.
- **No tags yet:** the screen says so, and its button opens AppFiler instead. No empty widget is left behind.
- **Tags keep AppFiler's order**, in the widget too. Reordering is done in one place, the Tags screen.
- The setup activity has to be open to other apps, because launchers start it. So it first checks that the widget number it's given belongs to an AppFiler widget, and closes if not. It gives nothing back but that number.

### Changing them later

The same screen, with "Save" instead of "Add widget". Three ways in:

1. long-press the widget and tap the launcher's edit button, on Android 12 and later, where the launcher has one;
2. AppFiler's Widgets screen (§6), which works everywhere;
3. tap the widget when it has nothing to show (§5).

### Layout and sizes

- **One tag:** the grid, with the tag's name on top. Tapping the name opens that tag in AppFiler. "Show tag name" is on by default, and turning it off leaves the grid alone, so a small widget holds more apps. The setting doesn't appear with several tags, since the column shows the names. (Added by the maintainer after step 3.)
- **Several:** the tag column at the start edge and the grid beside it. Each scrolls by itself.
- **Tapping a tag** shows its apps and is remembered for that widget, also when it showed already for being the first. The column stays where it is, and the new grid starts at the top. So does the grid when the widget falls back to another tag. The selected tag has a filled background and bold text, so it doesn't depend on colour.
- **Default size** 4 × 3 cells. It can be resized both ways, down to one cell wide and two high. AppFiler works out the number of icon columns, and whether the tag column fits, again when Android says the size has changed.
- **The tag column is at least 84dp wide,** and wider with larger text if "Favorites" needs it, up to 45% of the widget. Measured in Roboto, Android's usual font, "Favorites" in bold takes 50, 58 and 67dp at the widget's three text sizes (12, 14 and 16sp), and the margins take 14dp. So it fits on one line at all three, at the normal font size. From 280dp wide, the column takes 30% instead.
- **A longer name wraps** onto a second line, then ends with "…".
- **With a tag column, a widget needs 160dp:** the column, the margins and one column of 48dp icons. The smallest two-cell widget on the Pixel is 164dp, so it still fits there. Where cells are narrower, it needs three.
- **With one tag, it can be one cell wide.** When several tags are ticked, the setup screen says: "To fit the tag names, this widget needs to be at least two or three squares wide. A widget with one tag can be smaller."
- **Android sets one minimum for all of an app's widgets**, so AppFiler can't stop someone making one with several tags too narrow. It then shows the selected tag's apps without the column, and a line under them: "Make wider to see tags". Nothing is lost: widened again, the column is back.
- **After a restart or a force stop,** the column scrolls to the selected tag, so it's in sight. The column is a grid with one column, because a new list ignores being scrolled before it's first drawn. Tested in step 3 with a new view; the restart itself is for the phone test. On Android 8 to 12 it starts at the top instead, which is accepted: a list that is still empty there ignores the request.
- **Icons** are drawn at 48dp.
- **Names break only at a space,** over two lines at most, for apps and for tags. A word that's too long stays on one line and ends with "…". AppFiler splits the name itself, into two texts of one line each, because Android would break a word in the middle. (Added after the phone test of step 2.)
- **The columns of apps** are wide enough for an ordinary long name like "Accrescent" at the system's text size, even if that means one column fewer. So AppFiler sets their number, at most eight, from the width that Android gives for the phone held upright. Android 8 to 11 don't let a widget set it, so there each number has its own layout.
- **Every app is equally high,** with room for two lines of text. A grid in a widget takes a row's height from its last app alone, so a longer name elsewhere would touch the icon below.
- **How many apps fit** is worked out at every redraw, from the display as it is then: half of Android's memory limit (6 bytes × its width × its height, in pixels), divided by the size of one icon at the current density. That's about 100 on the Pixel 8a, so your tag of 74 apps fits. A larger "Display size" setting makes icons bigger, so fewer fit. Half, because Android works its own limit out only once, when the phone starts, so after a change of resolution, or on a folding phone, it can be lower than the current display suggests. If an update is refused all the same, AppFiler tries again with half as many.
- **When a tag has more,** the first ones in the tag's order show, and a line under the grid, always in sight, says "100 of 140 apps. See all". Tapping it opens that tag in AppFiler.
- **Colours** are AppFiler's own, and follow light and dark by themselves, because they're resources that the launcher resolves. They go in `values/` and `values-night/`, and a test checks that they match `Theme.kt`, which stays the one source.

### Not on the lock screen

The widget's description file tells Android not to offer it there (`not_keyguard`), in a copy for Android 16 and later, where that setting exists. Each lock screen has to respect it.

### Filling the lists

- **Android 12L (API 32) and later:** all the rows go with one full update (`RemoteCollectionItems`).
- **Android 8 to 12 (API 26 to 31):** a `RemoteViewsService`. Up to Android 11 it's the only way. Android 12 has the newer one too, but AndroidX's own library avoids it there as inefficient. Each tag's grid has its own address, so it should start at the top; the tag column keeps one, so it should stay where it is. Scrolling may briefly show "Loading". Every redraw also tells Android that the lists have changed, or they'd keep their old rows, but only once the new rows have been read. The home screen can also ask for rows when AppFiler's process is new, or when its data can't be read. The service then gives the last good rows if they're still in memory, and otherwise one row, "Open AppFiler", which opens it. It catches every error, and never shows a tag as empty because a read failed. It's protected by Android's `BIND_REMOTEVIEWS`, which AppFiler requires of the caller and doesn't request, so the APK still lists no permission.
- Both use the same code to build a row. `androidx.core:core-remoteviews` would hide the difference, but it's a new library.

### Opening apps

- Tapping an icon starts a small invisible activity of AppFiler's, not open to other apps, which opens the app and ends at once.
- It has a task of its own and stays out of Recents, so a tap never brings AppFiler's own window forward.
- **Why not directly:** a list in a widget shares one click target, and Android requires such a changeable target to name a fixed component. And Android restricts opening an app from a receiver, which runs in the background.
- It checks that what it's given is a launcher activity before it starts it, so the home screen can't use it to open anything else.
- If the app is gone or disabled, it says "Couldn't open Signal", as the list does, and redraws the widget.
- Milestone 7's launch counts will be added here.

## 4. Keeping it current

**The widget only reads.** It never runs the uninstall check and never deletes a tag. That stays with AppFiler on screen (DESIGN.md, "Updated, disabled, archived and uninstalled apps").

**It's redrawn when:**

| What happens | How |
|---|---|
| Tags, their order or their apps change in AppFiler, including by Undo | After every saved change, grouped over about half a second |
| AppFiler comes to the front, or an app changes while it's on screen | With the list's own refresh |
| A tag in the widget is tapped | Always; it reads the apps again |
| An app is opened from the widget | Just after opening it |
| The phone restarts, or AppFiler is updated | Android asks for it |
| AppFiler is opened after a force stop | Android asks for it |
| The widget is resized | Android says so |
| The widget is added or its settings are saved | Directly |

Every redraw asks Android for the current apps, and shows only the tagged apps that are there.

**What can be out of date**, until one of those happens:

- an uninstalled, disabled or archived app still shows. Tapping it says so, and then it goes;
- an app that was re-enabled or reinstalled is missing;
- an updated app keeps its old icon or name;
- after a change of system language, app names may stay in the old one.

A newly installed app has no tag, so nothing is missing for it.

**To be exact about "no background receiver":** every Android widget is a receiver in the manifest, and this one is too. It listens only to Android's widget messages and to taps on its own tags, never to apps being installed or removed. It's the first receiver of AppFiler's own.

**Two safeguards:**

- If the tags can't be read, or the query for apps fails, is empty or lacks AppFiler itself, AppFiler sends nothing, so the widget keeps what it shows. This is the list's own rule. It can't hold when the home screen has nothing to keep: when Android itself asked for the drawing, as after a restart, the widget says "Open AppFiler" instead. On Android 8 to 12, so does the list, unless its last rows are still in memory (§3).
- The work runs off the main thread, within the time Android gives a receiver (about 10 seconds). Loading 74 icons from a cold start is timed in step 2.

## 5. When there's nothing to show

| Case | The widget shows | Tapping it opens |
|---|---|---|
| A tag without apps, or whose apps are all hidden | "No apps in Games" | Games, in AppFiler |
| One of several tags is deleted | The others. If it was the selected one, the first tag | – |
| Its last tag is deleted | "Choose tags for this widget" | Its settings |
| Never set up, or added by pinning and not yet filled | The same | Its settings |
| Before the first drawing after a restart | "Loading…" | – |
| The tags or apps can't be read, and there's nothing older to show | "Open AppFiler" | AppFiler |

- **Undo of a deleted tag** brings it back in every widget that had it, and selects it again where it was selected.
- **A damaged database** can be found by a redraw, by the setup screen or by a tap on a tag. None of them crashes, writes to the file, or says that there are no tags. (If a `-wal` file was left over, SQLite itself may write it into the database as the opening fails, as in milestone 2.) A redraw keeps what the widget shows, or says "Open AppFiler" as above. The setup screen says that the tags couldn't be read, with a button that opens AppFiler, and a tap on a tag says "Open AppFiler" in the widget. AppFiler deals with the damage when it next opens, also when only the widget's own tables are damaged (DESIGN.md, "A damaged database is kept"). Its new database knows no widgets, so each then shows "Choose tags for this widget".
- **If only the widget's tables are damaged** and every tag can still be read, AppFiler copies the tags into the new database, so only the widgets' settings are lost. That means everything the list needs: the tags, their apps, the tags removed by hand, and the apps on other storage. If any of it can't be read, AppFiler starts again without tags, as now. The damaged file is set aside in both cases. (Step 5. Until then, this case loses the tags too, in the file that's kept.)

## 6. How people find the widget

- **The hint** (question 8) is at the top of the list, in the shared hint style: "Put Games on your home screen", with "Add widget" and "Close". It names the first tag that has apps. It shows only when the guide is finished or skipped and no widget is placed, and never again after "Close" or a first widget. That's one yes/no value, in the guide's preferences file.
- **The Widgets screen**, from a button on the Tags screen, lists the placed widgets by their tags ("Games, Work") and has "Add a widget".
- **"Add to home screen"** is also in each tag's own menu, next to Rename.
- **Adding from AppFiler** uses Android's pin request: the launcher shows its own "Add to home screen" dialog. It skips the setup screen, so AppFiler asks first (the hint and the tag's menu already know the tag), and saves the choice when the launcher reports the widget added.
- **If the launcher doesn't support it**, those buttons are replaced by one line: "Long-press your home screen, choose Widgets, then AppFiler." Launchers word this differently.
- **In the launcher's widget list**, it has a name, a description and a preview with made-up tags and plain shapes, never the person's own.

## 7. Tag colours

Each colour has a fill with its text, for chips and the selected tab, and a stronger mark, for a dot beside a tag that isn't filled.

| Key | Light: fill, text, mark | Dark: fill, text, mark |
|---|---|---|
| `green` (default) | `#D8F0D8` `#10240F` `#2E7D32` | `#29422A` `#D8F5D8` `#6FBF73` |
| `teal` | `#CDEFEC` `#1B1B1B` `#0B766E` | `#1C4543` `#E8E8E8` `#4DB6AC` |
| `blue` | `#D5E5FB` `#1B1B1B` `#2563B8` | `#233F60` `#E8E8E8` `#7FB0EE` |
| `purple` | `#E7DCF9` `#1B1B1B` `#7A46BE` | `#453260` `#E8E8E8` `#B794E8` |
| `pink` | `#FBDAE7` `#1B1B1B` `#B93570` | `#5C2C43` `#E8E8E8` `#EE8FB5` |
| `orange` | `#FCE0C8` `#1B1B1B` `#A85410` | `#593616` `#E8E8E8` `#EBA15E` |
| `yellow` | `#F5EAB0` `#1B1B1B` `#7E6900` | `#484012` `#E8E8E8` `#D6BD3C` |

- **Contrast, computed:** text on its fill is at least 8.5:1. Marks are at least 4:1 on every grey AppFiler uses and on their own fill. The rule is 4.5:1 and 3:1. `ThemeTest` will check every pair. How they look side by side is for your eyes, in step 8.
- **Choosing one:** tap a tag on the Tags screen, then "Colour". The seven are listed with their names, with a tick on the current one, so nobody has to tell colours apart. It's saved at once. Like a rename, it has no Undo.
- **Never colour alone:** the tag's name is always there, and "on" and "selected" keep their tick or bold text.
- **Two tags may share a colour.**

## 8. The database

Version 1 is frozen. Each later change is a new version, with its migration.

**Version 2, widgets (step 2):**

```
widget
  widget_id        INTEGER PRIMARY KEY     -- Android's number for the placed widget
  selected_tag_id  INTEGER                 -- may name a deleted tag: then the first tag shows
  text_size        TEXT NOT NULL           -- 'small' | 'medium' | 'large'
  show_names       INTEGER NOT NULL

widget_tag                                 -- a widget shows a tag
  widget_id        INTEGER NOT NULL REFERENCES widget(widget_id) ON DELETE CASCADE
  tag_id           INTEGER NOT NULL REFERENCES tag(id) ON DELETE CASCADE
  PRIMARY KEY (widget_id, tag_id)
  INDEX (tag_id)
```

**Version 3, "Show tag name" (step 4):** `widget` gains `show_tag_name INTEGER NOT NULL`. Widgets placed before it look the same afterwards: it's off for them, and their text size becomes `small`, which is how they were drawn. New widgets start with it on.

**Version 4, colours (step 8):** `tag` gains `color TEXT`, empty for the default. It holds the key, not the value, so a shade can be adjusted later. A key AppFiler doesn't know shows as the default.

- **Why not a preferences file:** after a damaged database, tag numbers start again. Numbers kept elsewhere would then point at the wrong tags.
- **Undo of a tag delete** also keeps the tag's `widget_tag` rows. It puts back only those whose widget still exists, or it would fail.
- **Removed widgets:** their rows go when Android reports the removal. Android can miss that, so AppFiler also compares with the placed widgets each time it opens.
- **The migration may run from the widget**, not the app: after an update, Android redraws widgets before anyone opens AppFiler. All three are quick. They only add, except that version 3 sets the text size of placed widgets.
- **Migration tests without `room-testing`**, which would be a new library: an instrumented test builds a real version 1 file from the SQL in `1.json`, fills it, opens it through Room and compares every row. Room itself refuses to open a database whose tables don't match.

**No new library.** `RemoteViews`, `AppWidgetManager` and `RemoteViewsService` are part of Android.

## 9. Accessibility

- **Large text:** the widget's text size multiplies the system's. Tags are at least 48dp high and grow. A name takes up to two lines, in the column and under an icon, then ends with "…". With larger system text the column widens, up to 45% of the widget, so in a small one even "Favorites" can end with "…"; the full name is always in the TalkBack label. At the largest sizes a narrow widget shows few tags, and "Show app names" can be turned off.
- **TalkBack:** a tag reads "Games, selected" or "Games", and an app reads its name, with names hidden too. Tags come before apps. A widget can't announce a change, so after a tag is tapped its new label is what's read. The setup, Widgets and Colour screens follow the app's rules.
- **Not claimed:** milestone 2's TalkBack pass is still to be done by a daily user. The widget joins that list.
- **Right-to-left:** the column moves to the right and the grid fills from the right. All margins are start and end, never left and right.

## 10. Steps

**After every step:** `./gradlew assembleDebug assembleRelease lint test` passes with no new lint warning, and `connectedDebugAndroidTest` on the Pixel. **After steps 2, 3, 4, 7 and 10**, which change the manifest or finish a pull request, also CLAUDE.md's two permission checks. Every step adds its line to `CHANGELOG.md`. Checks that disable, update or remove an app use only `org.appfiler.testapp`.

### Pull request 1: "Untagged" and widgets (about 5,300 lines)

Estimated at 4,800 to 5,800 changed lines, with tests, this plan and Room's generated schema. If it passes 7,000 by the end of step 5, step 6 moves to a pull request of its own.

**Step 1: the "Untagged" filter**
- First, a documentation commit of its own: this plan and the changes in §12.
- A choice in the tag row, right after "All", showing the apps without any tag, in alphabetical order. Like the row itself, it appears once a tag exists. It's first because it's small, changes nothing in the database, and helps with tagging apps before trying widgets.
- Tagging an app there takes it out of the view. Selecting several apps works as in "All". When nothing is left, it says "Every app has a tag."
- It isn't a tag: it can't be renamed, reordered or given to a widget. Milestone 4's "Other Apps" inbox shows the same apps, with suggested tags, and is to replace this filter, not sit beside it.
- *Tests:* which apps show; hidden apps don't; the choice survives Android stopping AppFiler; tagging from it, and Undo.
- *On the phone:* choose "Untagged", tag an app and see it go, then Undo. Tag several at once. Rotate the phone: the choice stays.

**Step 2: a widget with one tag**
- Version 2 and its migration; the widget, its setup screen with a single choice of tag, the grid and opening apps.
- *Tests:* the migration keeps every row; which apps show, and in what order; how many apps fit, for several display sizes and densities; a refused update is tried again with fewer; the "100 of 140" line; a bad widget number or a target that isn't a launcher activity is refused; the colours match `Theme.kt`; the setup screen with a damaged database, found at opening or while choosing; the service's rows when a read fails. The built APK contains the lock screen setting.
- *On the phone:* update over your existing build: every tag is still there. Add a widget, choose a tag, scroll, open an app. With AppFiler open behind, tap an icon, then look at Back and Recents: AppFiler doesn't come forward. Cancel the setup: no widget is left. Try your largest tag, in light and dark. To see the "See all" line, I give you a debug build with a low limit.

**Step 3: several tags**
- Checkboxes in the setup screen, with the line about size, the tag column, the remembered tag.
- *Tests:* the selected tag for each widget; falling back to the first; no column, 84dp or 30%, by width, on both sides of each limit; a tap on a tag with a damaged database; the row labels.
- *On the phone:* a widget with five tags beside one with a single tag. Tap through the tags, scroll both sides, resize to two cells wide: "Favorites" is whole, and a longer name has two lines. Then one cell wide, and back. Swipe sideways over each list: the home screen still turns its page. Switch between light and dark. Restart the phone: each widget is on the tag you left, and that tag is in sight, even the last of a long column.

**Step 4: changing a widget**
- Text size, app names on or off, the tag's name on or off, the launcher's edit button, the Widgets screen with "change" only. Until step 6 that screen says how to add a widget from the home screen. Version 3 of the database.
- *Tests:* saving changes only that widget; the settings survive closing the process; the migration keeps every row and the look of placed widgets; the tag's name shows only with one tag.
- *On the Android 8 emulator,* before the phone test, once the maintainer has accepted its licence (answer 9): the phone tests of the database and the widget, where the home screen gets its rows from the service.
- *On the phone:* after the update, the placed widgets look the same. Tap a tag's name on top of a widget. Change one of two widgets from the launcher, then from AppFiler. Try all three text sizes, with and without names.

**Step 5: staying current**
- Redraws after changes (§4), empty and deleted tags (§5), Undo, clean-up of removed widgets, the damaged database, including keeping the tags when only the widget's tables are damaged.
- *Tests:* deleting a tag and undoing it, with the widget still there and removed meanwhile; a failed query or damaged database changes nothing; with only the widget's tables damaged, every tag is still there and the file is set aside (this replaces what `onlyTheWidgetsTablesAreDamagedAtOpening` expects), and with a tag's table damaged too, AppFiler starts again as now; one redraw for a burst of changes.
- *On the phone:* reorder, tag and untag apps, and see the widget follow. Delete its tag, then Undo. Uninstall the test app with AppFiler closed: its icon stays, tapping it says so, and it goes.

**Step 6: finding the widget**
- The hint, "Add a widget", "Add to home screen", the preview.
- *Tests:* when the hint shows; the tag is saved when the launcher reports the widget; a launcher without pinning.
- *On the phone:* clear the debug app's data and go from the first tag to a placed widget without being told how. Best tried by the same first-time tester.

**Step 7: final checks for widgets**
- No new feature. Largest font and display size, right-to-left, restart, AppFiler's own update, two copies, Android 8 in the emulator, once you've accepted its licence (answer 9), including reordered and removed apps, rows asked for by a new process, and a damaged database; then the release checks of milestone 2's step 13: merged manifest, permissions, libraries, and network code.
- *On the phone:* a full pass on the release build, which you sign.
- Once the pull request is merged, the first alpha is released from main.

### Pull request 2: tag colours (about 1,800 lines)

Starts from main, once the first is merged. It's for the version after the first alpha.

**Step 8: choosing a colour**
- Version 4 and its migration, the seven colours, "Colour" in a tag's menu, the dot on the Tags screen.
- *Tests:* the migration keeps tags and widgets; every contrast; an unknown key; no colour is `#79FF79`.
- *On the phone:* give each colour to a tag and compare them in light and dark. Nothing else has changed colour.

**Step 9: colours everywhere**
- The chips in the list, the tag row and the tag sheet, and the widget's tags.
- *Tests:* the widget's colours match `Theme.kt`, for all seven.
- *On the phone:* change a colour and see it in the list and the widget. Check selected chips, a selected row, and a tag without a colour.

**Step 10: final checks for colours**
- As step 7, for what changed. Milestone 3 is then done.
- *On the phone:* one pass of the whole app and the widget, in light and dark.

## 11. Against the hard constraints

| Constraint | How this plan keeps it |
|---|---|
| No `INTERNET`, no network code | Nothing added. Checked in steps 7 and 10. |
| No `QUERY_ALL_PACKAGES` | The widget uses the list's own query. |
| No permissions in the APK | None is requested. `BIND_REMOTEVIEWS` is required of the caller, not requested; the test widget's APK, built the same way, lists none. |
| No new dependency | None, for the app or for tests (§8). |
| No cloud backup | The new tables are in the same excluded database. |
| No data leaves the app | The home-screen app receives what a widget shows, once the person has placed it. Accepted (answer 4). |
| No `ContextCompat.registerReceiver(…, RECEIVER_NOT_EXPORTED)` | Not used. The widget's receiver is in the manifest, and not open to other apps. |
| No destructive migration | Three migrations. None removes a row or a column. |
| Colours come from `Theme.kt` (CLAUDE.md) | The widget needs copies as resources. A test fails if they differ. |

## 12. Changes to other documents

Made in step 1's documentation commit, except where a step is named:

- **DESIGN.md, "Widgets":** `RemoteViews`, and why; Favorites as an ordinary tag, first in AppFiler's order; tabs are text or emoji; the smallest sizes; how many apps fit; what can be out of date; no lock screen. "Widgets library" leaves the open decisions.
- **DESIGN.md, "Interaction design" and milestone 4:** the "Untagged" filter, and the inbox that replaces it.
- **DESIGN.md, "Hard constraints":** what a placed widget shows is given to the home-screen app.
- **DESIGN.md, "Build order":** the first alpha comes after the widgets, and tag colours in the next version (step 4).
- **DESIGN.md, "Data model" and "Look and feel":** a widget's settings; the seven colours (step 8).
- **README.md:** "with Favorites at the top" becomes "in the order you choose". Widgets move to "Working now" in step 7.
- **CLAUDE.md:** the widget's colour resources mirror `Theme.kt` (step 2). The home-screen app is the one exception to "No data leaves the app" (step 2).
- **Discussion #4:** a short reply about Favorites, posted by you, since it was promised there.
