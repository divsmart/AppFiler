# AppFiler

A tag-based app organizer for Android that works *alongside* your launcher, not instead of it. Built for GrapheneOS first, with privacy as the one non-negotiable.

Website: https://www.appfiler.org · Forum: https://discuss.appfiler.org

> **A word to our French-speaking users:** yes, we know. In French, *filer quelqu'un* means to tail them, the way the police shadow a suspect—and an app that follows you around is the last thing this project wants to be. The name is English: a filer is someone who files things away. AppFiler files your apps under tags, and the only thing it ever follows is your rule file.
>
> *Rassurez-vous : aucune filature ici. AppFiler range vos applis, rien de plus.*

> **Status:** in development. Listing, tagging and reordering apps work in development builds. Widgets come next. There's no release to download yet. Much of this README is still the design, posted for comments while the features are built.
>
> AppFiler is an independent project, built and tested on GrapheneOS but not affiliated with or endorsed by the GrapheneOS project.
>
> **How it's built:** the code is written with Claude Code, Anthropic's AI coding tool, and every commit it helped with says so in a `Co-Authored-By` line. The design, the privacy rules and the decision to merge are human, and every change is reviewed before it goes in. Hand-written contributions are just as welcome—see [CONTRIBUTING.md](CONTRIBUTING.md#youre-responsible-for-what-you-submit).

## Why

Anyone who used Android a decade ago may remember Apps Organizer and its fork Apps2Org. You gave each app as many labels as you liked (AppFiler calls them tags), put a widget for each label on your home screen, and kept whichever launcher you preferred. New apps landed in an "Other Apps" bucket so nothing got lost. It was a simple idea, well ahead of its time, and it's been unmaintained since 2013. It won't even install on a modern phone.

The stock GrapheneOS launcher is good at its job and it's staying where it is. What's missing is a way to organize apps by *what they're for*—Banking, Travel, Church, Tools—without manually juggling folders, and without handing a third-party launcher the keys to the phone.

If you've used an iPhone, the closest thing is Apple's App Library, which sorts your apps into categories Apple chooses. AppFiler starts from the same idea but leaves you in charge: you choose the tags, one app can carry several, and your launcher stays as it is.

AppFiler aims to bring that workflow back, rebuilt for current Android.

## Privacy first

An app organizer sees every app you have installed and which ones you open. That list is more revealing than it looks: your bank, your health apps, your faith, your messaging apps and your VPN together form a fingerprint, one distinctive enough to pick a single phone out of millions. Giving an app organizer internet access is like connecting your keyboard to the internet—there's nothing to gain and everything to lose.

So the rules are fixed from day one:

- **No `INTERNET` permission, and no network code at all.** The app has no way to send anything anywhere, whatever ROM it runs on.
- **Sees only launchable apps.** It asks Android only for apps that have a launcher icon, which is all it needs. It never requests `QUERY_ALL_PACKAGES`. Apps with no launcher icon, such as some system components, don't appear in AppFiler at all.
- **No usage-access permission.** "Most used" sorting counts only the apps you open *through AppFiler*, never your system-wide usage history.
- **No storage permission.** Exports and imports go through Android's own file picker, which grants access to the one file you choose.
- **No proprietary code.** No Google Play Services, Firebase, analytics or crash reporting. The only dependencies shipped in the app are Kotlin, AndroidX and Jetpack Compose, all under the Apache 2.0 licence.
- **No automatic cloud backup.** Tags and rules stay in the app's private storage until *you* export them.
- **No built-in updater.** The app never checks for updates or downloads anything. Updates come through Obtainium or an app store, where you stay in control.

No permissions doesn't mean no information. To do its job, AppFiler reads the list of apps that have a launcher icon, and keeps your tags, your rules and its own launch counts in its private storage. All of it stays on the phone, and none of it leaves unless you export it.

The aim is an app that never asks you to approve a permission at all. These rules aren't up for negotiation in pull requests either—see [CONTRIBUTING.md](CONTRIBUTING.md).

## Working now

These work in development builds. There's no release to download yet.

**Your apps, under your tags.** Long-press an app to tag it, or tag several at once. An app can carry as many tags as you like, so one can sit under both Banking and Travel.

**Your order.** Drag tags, and the apps within a tag, into the order you want.

**Undo.** Tagging, moving and deleting can be undone for a few seconds.

## Planned features

**One widget, one tag or several.** Put a Banking widget, a Tools widget, a Church widget on your home screen, the way Apps2Org did: give a widget one tag and it shows that tag's apps as a plain grid. Or give one widget several tags, and it adds a vertical column of tabs down the side, with Favorites at the top. Tap an icon in the widget and the app opens. Your launcher stays untouched.

**An "Other Apps" inbox.** Each time AppFiler opens, it checks for apps installed since last time. Anything not yet tagged waits in the inbox, so new installs are never lost.

**Automatic tagging from a rule file.** A plain-text file maps app IDs to tags, for example:

```
dev.soupslurpr.appverifier   Security
dev.imranr.obtainium         Security
dev.soupslurpr.beautyxt      Writing
helium314.keyboard           Tools
```

New installs that match a rule are tagged straight away. Android's own app categories (game, audio, social, productivity and so on) fill the gaps where a developer has set one. The rule file is yours to read and edit, with no guessing and nothing fetched from the internet. You never need to edit the rule file. Filing happens in the app, and the file is for power users and for sharing.

**Plain-text export and import.** Tags and rules export to a readable file, so a factory reset or a new phone doesn't cost you your setup, and you can see exactly what's in it.

**Shortcuts to a single tag.** Pin a home-screen shortcut that opens AppFiler straight to one tag, or to the inbox.

## Official builds

Official builds are published in one place for now: this repository's **GitHub Releases** page. They're easiest to install and keep updated with [Obtainium](https://github.com/ImranR98/Obtainium). Accrescent is a planned second channel once the app is stable.

Every official build is signed with the same key. Before installing, check that the signing certificate matches:

```
Package name:  org.appfiler
SHA-256:       61:50:B0:89:BC:ED:7C:AB:6C:54:D7:D8:C8:12:82:1E:2A:B2:94:1F:20:3F:A7:2B:87:31:F2:DC:58:E4:E9:22
```

With the first release, the same fingerprint will also be published on the website and in a Digital Asset Links file on appfiler.org, and submitted to Privacy Guides' Verified Apps database. Someone faking AppFiler would have to control this repository and the domain at the same time.

You can check it with [AppVerifier](https://github.com/soupslurpr/AppVerifier), with Privacy Guides' [Verified Apps](https://github.com/privacyguides/verified-apps), or on a computer with:

```bash
apksigner verify --print-certs AppFiler-<version>.apk
```

The certificate fingerprint above identifies who signed the app, and it never changes. Each release also lists a SHA-256 checksum of the APK file itself, which identifies that one download. Both are useful, but they answer different questions.

**A build signed with any other key isn't ours.** The GPL lets anyone rebuild and redistribute the app, which is as it should be, but a copy signed with a different key comes from whoever built it, not from this project. That includes repositories that build and sign apps with their own keys, such as F-Droid.

## Checking the claims yourself

Don't take a README's word for it. Check the permissions in the app you actually install, not only the source code: libraries can add permissions to an app at build time, so the source manifest doesn't tell the whole story.

On a computer, list the permissions in the APK with `aapt2` from the Android SDK build tools:

```bash
aapt2 dump permissions AppFiler-<version>.apk
```

It should print only the package name, with no `uses-permission` lines.

On the phone, Settings → Apps → AppFiler → Permissions shows the same thing. If Network isn't listed, the app can't reach the internet. And because the full source is here, anyone can build it and compare.

## Technical outline

- Kotlin and Jetpack Compose, targeting current Android
- Minimum Android 8.0 (API 26), the first version where Android can report which apps changed since the last check
- Developed and tested on GrapheneOS
- Shows the apps of the profile it's installed in. Installed in a work profile or for another user, it's a separate copy with its own tags. Only the main profile is tested
- Signed APKs on GitHub Releases, with SHA-256 checksums
- No self-updating code, in line with the rules of security-focused stores such as Accrescent

## Standing on others' shoulders

This project borrows ideas, and possibly code, from:

- **[Apps Organizer](https://code.google.com/p/appsorganizer)** (2009) by Fabio Collini, the original label-based organizer. GPL-3.0-or-later.
- **[Apps2Org](https://github.com/pfalcon/apps2org)** by Paul Sokolovsky, its fork, which introduced the "Other Apps" category. GPL-3.0-or-later.
- **[AppStow](https://github.com/1260er/AppStow)**, for multi-category apps, new-install detection and counting only its own launches. GPL-3.0-or-later.
- **[Pixel Tag Drawer](https://github.com/iwadjp/pixel-tag-drawer)**, for shortcuts that open one tag and an untagged view. MIT.

So far these are ideas, not code. Any code taken from these projects keeps its original copyright notice, and the commit that adds it names the source project and the commit it came from.

## Contributing

Ideas, bug reports and code are all welcome. Please read [CONTRIBUTING.md](CONTRIBUTING.md) before opening a pull request—especially the privacy rules—and the [Code of Conduct](CODE_OF_CONDUCT.md) before taking part anywhere in the project.

There's no Contributor License Agreement. Contributors keep the copyright in their own work and certify it with a simple sign-off on each commit, the same way the Linux kernel does.

Need help using the app? See [SUPPORT.md](SUPPORT.md).

## Support the project

AppFiler is free and will stay free, with nothing held back for donors. If it's useful to you, the most valuable support is a clear bug report, a rule for the starter file, or a word to someone who'd like it.

If you'd also like to donate, Bitcoin is welcome. See
[DONATE.md](DONATE.md) for the address and a QR code.

The address is signed with my GPG key, so you can check it came from
me and hasn't been altered before you send anything. No account or
email address is needed.

For help using AppFiler, ask on the forum: https://discuss.appfiler.org

## Licence

GPL-3.0-or-later, continuing the Apps Organizer and Apps2Org line. Fork it, change it, share it—just keep it free.

## Comments wanted

Still open, and your input helps:

- Anything here that would stop you trusting it?

Design discussion happens on the forum: https://discuss.appfiler.org
