# Crumbs for Android

A small Android app for [Crumbs](https://github.com/reapertakumi/Crumbs), the self-hosted bookmark manager for the
Raspberry Pi 5. It shows your Crumbs exactly like the browser does, and adds **Share → Crumbs** to every app.

- **Your Crumbs, full screen.** The same web UI, in an app. Links open in your browser.
- **Share → Crumbs from any app.** Chrome, YouTube, Reddit, X, Instagram: tap Share, then Crumbs.
- **Quick editor or instant save.** Pick one in Settings. The editor has the thumbnail (flip through the pictures on the
  page, or use a photo), name, URL, folder (and **+** for a new folder), tags and description, all filled in.
  Instant save just saves it, with a ✓.
- **Works offline.** Every bookmark is saved on the phone first, then synced to your Pi as soon as it can be reached.
  Nothing is lost when you're away from home.
- **Home Wi-Fi and Tailscale.** Give it both addresses. It uses whichever answers, home first. One sign-in covers both.
- **Already saved?** The editor tells you which folder a link is already in.
- **Clean links.** Tracking bits like `utm_source` or `fbclid` are removed (can be turned off).
- **Select text → Crumbs.** Select a link in any app and pick Crumbs from the text menu.
- **Fast.** Opens instantly from the phone's copy of the page, checks home and Tailscale at the same time, and keeps
  thumbnails on the phone.
- **Tags.** Autocomplete from your tags, and your most used ones as chips in the share sheet.
- **Encrypted Crumbs and HTTPS.** Tells you when Crumbs is locked (shares wait until you type the key). Works with
  `https://…:9443` and the Pi's own certificate: you're asked once to trust it.
- **Stays signed in for a year** (an API token, like the browser extension).
- **Updates itself** from GitHub Releases: a bar says when a new version is ready, one tap installs it.
- **Tiny.** About 70 KB, no libraries, no tracking, no Google services. Talks only to your Crumbs server and, to check
  for updates, GitHub.

## Install

1. On your phone, open the [latest release](https://github.com/reapertakumi/Crumbs-Android/releases/latest) and
   download `Crumbs-x.y.z.apk`.
2. Open it. Android asks once to allow installs from your browser or file app: allow it, then tap **Install**.
3. Open Crumbs, type your server address (the one you use in the browser, e.g. `http://192.168.1.20:9099`) and,
   if you use Tailscale, its address too. Tap **Open Crumbs** and sign in.

Updates: the app checks GitHub Releases and shows **Update** at the bottom when a new version is ready (the first
time, Android asks you to allow Crumbs to install apps). Settings → Updates has *Check for updates automatically*,
*Install updates as soon as they're found* and *Check now*. Your settings and sign-in stay.

## Settings

Long-press the app icon → **Settings**, or tap the gear in the share sheet.

| Setting | |
| ------- | - |
| Home address / Away address | Your Crumbs on Wi-Fi and over Tailscale. **Test connection** checks both. |
| When I share a link | **Open the quick editor** or **Save instantly** |
| Instant saves go to | The last folder you used, Uncategorized, or a fixed folder |
| Fill in the description | Take the page's description (on by default) |
| Pick a thumbnail | Take the page's preview picture (on by default) |
| Editor starts in the last folder I used | |
| Remove tracking bits from links | |
| Sync | What is still waiting on the phone, with **Sync now** and **Remove** |
| Updates | Check automatically, install automatically, **Check now** |
| Sign out on this phone | Forgets the sign-in and cached pages |

## Build it yourself

GitHub Actions builds the APK on every push (see the run's *Artifacts*) and publishes a release for every `v*` tag.
Locally, with JDK 17 and the Android SDK:

```sh
gradle :app:assembleRelease
```

Release signing reads `CRUMBS_KEYSTORE` (a PKCS12 file), `CRUMBS_KEYSTORE_PASSWORD` and optionally `CRUMBS_KEY_ALIAS`
(default `crumbs`). Without them, the release APK is signed with the debug key.

## How it talks to Crumbs

It uses the normal Crumbs API (`/api/state`, `/api/bookmarks`, `/api/meta`, `/api/fetch`, `/api/folders` and the
thumbnail/icon uploads) with the session you get when you sign in inside the app. No server changes are needed.

```
app/src/main/java/io/github/reapertakumi/crumbs/
  MainActivity      Crumbs in a web view: picks the address, opens links outside, saves exports
  ShareActivity     Share → Crumbs: the quick editor and instant save
  SettingsActivity  addresses, share options, the sync queue
  Pending           bookmarks saved on the phone, waiting to sync
  Sync, SyncJob     sends them to Crumbs (now, or when Android sees a network)
  Net, Tls          HTTP, parallel address picking, shared sign-in, trusted self-signed certificates
  WebCache          instant start: cached pages and pictures, the start-up script for the web app
  Updater           updates from GitHub Releases through Android's package installer
  Images            640×360 thumbnails and 64×64 icons, like the web app makes them
  Links, Folders    finding/cleaning links, the offline copy of your folders
```
