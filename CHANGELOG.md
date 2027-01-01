# Changelog

What changes for people using AppFiler. Technical detail is in the commit history.

## Unreleased

### Added
- A list of all your launchable apps. Tap one to open it. An app's new icon shows after an update.
- Tags: long-press an app to add or remove tags, or to create a new one, then tap "Done". An app can have as many as you like.
- Tag names of up to 20 characters, spaces and emoji included.
- A row of tags above the list, to show only the apps with that tag. Each app there shows its other tags. The list always opens at the tag's first app.
- "Untagged", next to "All", shows only the apps that don't have a tag yet.
- A home-screen widget that shows the apps of the tags you choose, in your order. Tap an app to open it. With several tags, they're in a column beside the apps, and a tap on one shows its apps. If a tag has more apps than a widget can hold, the widget says so, and a tap shows them all in AppFiler.
- A widget can be changed later: its tags, its text size, and whether app names show. With one tag, its name can show on top, and a tap on it opens the tag in AppFiler. Use the widget's edit button on Android 12 and later, where your home screen has one, or "Widgets" on the Tags screen.
- A Tags screen to create, rename, reorder and delete tags.
- Tagging several apps at once. After you add a tag to an app, "Add more apps to Games" lets you pick others for the same tag. It works with the phone held sideways too.
- With TalkBack, every app has a "Tag" action, so you don't need to double-tap and hold. The guide and the hints explain it when TalkBack is on.
- Reordering tags, and the apps within a tag, by dragging or with "Move up" and "Move down".
- A short guide for your first tag: four cards that point at what to tap next. Skip it any time, and tap "?" to see it again.
- Undo for tagging, moving and deleting, and for cancelling a selection of apps.
- AppFiler's own look: neutral greys with a bright green accent, the same on every phone. Light or dark follows the system.
- AppFiler's own icon: a green folder of apps.

### How your tags are kept
- Updating, disabling or archiving an app keeps its tags.
- If an app is renamed inside by an update, or removed, while you're choosing its tags, the tag sheet closes. What you had already tapped is kept.
- Uninstalling an app removes its tags, once AppFiler is open and has checked twice, a few seconds apart.
- Ejecting an SD card keeps the tags of the apps on it. Android can't tell AppFiler whether such an app was ejected or uninstalled, so uninstalling an app from a card keeps its tags too, out of sight.
- If the file that holds your tags is damaged, AppFiler starts again without them and tells you. It keeps the damaged file on your phone instead of deleting it.

### Privacy
- No permissions, and no networking code.
- Your home screen app can see the tags and apps in the widgets you add. AppFiler asks Android not to offer the widget on the lock screen.
