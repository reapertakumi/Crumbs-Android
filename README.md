# Crumbs for Android

A native Android app for [Crumbs](https://github.com/reapertakumi/Crumbs), the self-hosted bookmark manager for the
Raspberry Pi 5. It keeps a full copy of your crumbs on the phone, so it opens instantly and works offline, and it adds
**Share → Crumbs** to every app.

**Version 2 is a new app.** 1.x showed the Crumbs web page inside a WebView; 2.0 is written for the phone in Kotlin
and Jetpack Compose. See the [changelog](CHANGELOG.md) for everything that changed.

## Features

- **Made for the phone.** Switch between **Grid** (2 big thumbnails per row), **List** (small thumbnail, the most
  text per screen) and **Dense** (3 thumbnails per row) with one tap. Cards in a row are always the same height.
- **Offline first.** Browse, search, save, edit, move, tag and delete without your Pi. Changes are marked
  *Waiting to sync* and go to the Pi as soon as it can be reached: on home Wi-Fi, over Tailscale, or in the
  background when your phone gets a network.
- **Newest edit wins.** When a crumb was changed both on the phone and in Crumbs, the later change is kept.
- **Fast.** Opens from the phone's copy; thumbnails and favicons are kept on the phone (on Wi-Fi, or also on mobile
  data if you like), so scrolling stays smooth.
- **Side menu and bottom tabs.** Folder tree (fold/unfold), tags, Trash and Settings in the side menu. Pick which
  bottom tabs you want, or none.
- **Search, sort, filter, select.** Search names, links, descriptions and tags; sort by newest, oldest, name, recently
  changed or site; filter by folder or tag; long-press to select several crumbs and move, tag or trash them
  (with **Undo**).
- **Folders, tags and Trash.** Create, rename, recolor, move and delete folders, offline too. Tags with Crumbs'
  colors. Restore or delete from the Trash.
- **A proper editor.** Thumbnail from the page (flip through its pictures), from a photo or none; name, link, folder
  (or a new one), tags with suggestions, description. It tells you when a link is already saved, and **Save** stays at
  the top while you scroll.
- **Share → Crumbs from any app.** Chrome, YouTube, Reddit, X, Instagram: tap Share, then Crumbs, and the same editor
  opens as a sheet. Or choose **Save instantly**.
- **Select text → Crumbs.** Select a link in any app and pick Crumbs from the text menu.
- **Tap a crumb to open it** in your browser; ⋮ has Edit, Share, Copy link, Move and Trash.
- **Your look.** Crumbs black & white or Material You colors. **Dark mode** is one tap away in the ⋮ menu, or follows
  the phone. Choose what cards show: tags, descriptions, site, favicons.
- **Clean links.** Tracking bits like `utm_source` or `fbclid` are removed (can be turned off).
- **Encrypted Crumbs and HTTPS.** Unlock a locked Crumbs from the app. Works with `https://…:9443` and the Pi's own
  certificate: you're asked once to trust it.
- **Stays signed in for a year** (an API token, like the browser extension).
- **Updates itself** from GitHub Releases.
- **Small.** About 1.6 MB, Android 6.0 and newer, no tracking, no Google services. Talks only to your Crumbs server and,
  to check for updates, GitHub. Pages you share are read by your Pi, or by the phone when the Pi can't be reached.

## Install

1. On your phone, open the [latest release](https://github.com/reapertakumi/Crumbs-Android/releases/latest) and
   download `Crumbs-x.y.z.apk`.
2. Open it. Android asks once to allow installs from your browser or file app: allow it, then tap **Install**.
3. Open Crumbs, type your server address (the one you use in the browser, e.g. `http://192.168.1.20:9099`) and,
   if you use Tailscale, its address too. Tap **Connect** and sign in.

Coming from 1.x? Just update: your addresses, sign-in, settings and anything still waiting to sync carry over.

Updates: the app checks GitHub Releases and shows **Update** at the bottom when a new version is ready (the first
time, Android asks you to allow Crumbs to install apps). Settings → Updates has *Check for updates automatically*,
*Install updates as soon as they're found* and *Check now*. Your settings and sign-in stay.

## Settings

Open the side menu (or the Settings tab) → **Settings**, or long-press the app icon.

| Setting | |
| ------- | - |
| Home address / Away address | Your Crumbs on Wi-Fi and over Tailscale. **Save & test** checks them. |
| Sync | What's still waiting on the phone (with **Remove**), **Sync now**, keep thumbnails on the phone, also on mobile data |
| Appearance | Crumbs or Material You colors; system, light or dark (also in the ⋮ menu on the main screen) |
| Crumbs list | Grid, List or Dense; show tags, descriptions, site, favicons; folders include subfolders |
| Navigation | Bottom bar on/off and which tabs it has; tags in the side menu |
| Share → Crumbs | Open the editor or save instantly; fill in the description; pick a thumbnail; start in the last folder; remove tracking bits |
| Updates | Check automatically, install automatically, **Check now** |
| Sign out | Forgets the sign-in and the copy on the phone (your Pi keeps everything) |

## Build it yourself

GitHub Actions builds the APK on every push (see the run's *Artifacts*) and publishes a release for every `v*` tag.
Locally, with JDK 17, Gradle 8.14 and the Android SDK (platform 36):

```sh
gradle :app:assembleRelease   # the real app
gradle :app:installDebug      # "Crumbs dev", installs next to the real app on a phone plugged in with USB debugging
```

The version code comes from the version name (`2.3.1` → 20301), so every release installs over the one before.

Release signing reads `CRUMBS_KEYSTORE` (a PKCS12 file), `CRUMBS_KEYSTORE_PASSWORD` and optionally `CRUMBS_KEY_ALIAS`
(default `crumbs`). Without them, the release APK is signed with the debug key.

## How it talks to Crumbs

It uses the normal Crumbs API, like the browser extension: `/api/token` to sign in, `/api/state`, `/api/bookmarks`
(the whole list, then the phone's copy), `/api/folders`, `/api/meta`, `/api/fetch` and the thumbnail/icon uploads.
Every request carries `Authorization: Bearer` and `X-Crumbs-Client`. No server changes are needed.

```
app/src/main/java/io/github/reapertakumi/crumbs/
  MainActivity, Home      the app: side menu, bottom tabs, the list in three views, selection, sheets
  Cards                   grid cards, list rows and dense tiles
  Editor                  the bookmark editor and the folder picker (also used by Share → Crumbs)
  Screens                 Folders, Tags and Trash
  SettingsScreen, Login   settings; finding Crumbs, trusting its certificate, unlocking, signing in
  ShareActivity           Share → Crumbs: the editor as a sheet, or instant save
  Model, Store            the phone's copy of your Crumbs and every change you make to it
  Sync, SyncJob           two-way sync (newest edit wins), now or when Android sees a network
  Thumbs                  thumbnails and favicons kept on the phone
  PageMeta                title, description and pictures of a page (through the Pi, or by the phone)
  Look, Theme, Icons      what the app shows and how it looks
  Net, Tls                HTTP, home/away address racing, trusted self-signed certificates
  Updater                 updates from GitHub Releases through Android's package installer
  Images                  640×360 thumbnails and 64×64 icons, like the web app makes them
  Links, Prefs            finding/cleaning links, settings
```
