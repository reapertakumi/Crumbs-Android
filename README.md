<p align="center">
  <img src="docs/icon.svg" width="96" alt="Crumbs logo: a bitten cookie and its crumbs">
</p>

<h1 align="center">Crumbs for Android</h1>

<p align="center">
  <b>Your self-hosted bookmarks on your phone, also without internet.</b><br>
  The native Android app for <a href="https://github.com/reapertakumi/Crumbs">Crumbs</a>, the bookmark manager that runs on your own server.
</p>

<p align="center">
  <a href="https://github.com/reapertakumi/Crumbs-Android/releases/latest"><img src="https://img.shields.io/github/v/release/reapertakumi/Crumbs-Android?label=release" alt="Latest release"></a>
  <img src="https://img.shields.io/badge/Android-6.0%2B-3ddc84?logo=android&logoColor=white" alt="Android 6.0 and newer">
  <img src="https://img.shields.io/badge/size-1.7%20MB-555" alt="1.7 MB">
</p>

<p align="center">
  <a href="https://github.com/reapertakumi/Crumbs-Android/releases/latest"><b>⬇ Download the APK</b></a> ·
  <a href="#install">Install</a> ·
  <a href="https://github.com/reapertakumi/Crumbs">Crumbs server</a> ·
  <a href="https://reapertakumi.github.io/Crumbs/">Web demo</a> ·
  <a href="CHANGELOG.md">Changelog</a>
</p>

<p align="center">
  <img src="docs/layouts.png" alt="The four layouts of the Crumbs app: bottom bar, search at the bottom, compact list and side menu" width="900"><br>
  <sub>Four layouts: bottom bar, search at the bottom, compact list, side menu</sub>
</p>

You need your own [Crumbs server](https://github.com/reapertakumi/Crumbs) (one Docker container on a Raspberry Pi, NAS or
PC). The app has no account of its own, no ads, no tracking and doesn't need Google services.

## What it does

- **Save from any app.** Tap Share → Crumbs in Chrome, YouTube, Reddit or anywhere else. The title, picture and
  description are filled in. Pick a folder and tags, or save instantly.
- **Works offline.** All your crumbs are on the phone. Browse, search, add, edit and delete anywhere. Changes are sent
  when your server can be reached, at home or over Tailscale.
- **Stays in sync.** Changes go both ways. When a crumb was changed in both places, the newest change wins.
- **Looks like your Crumbs.** The app takes over the theme, accent color and pen changes from the web page. Or choose
  one of 35 themes, or Material You from your wallpaper. Light, dark, or like the phone.
- **Four layouts**, and crumbs as a grid, a list or small tiles.
- **Keeps order.** Folders in folders, tags, favorites, Trash and Undo. Hold a crumb to select several, swipe a row for
  Star, Move and Trash.
- **Brings things back.** Home shows the newest crumbs and a few old ones to rediscover every day.
- **Updates itself.** New versions come straight from this page. See [Updates](#updates).

<p align="center">
  <img src="docs/more.png" alt="Adding a link, the folders, the Reader theme by day, and the layout and theme settings" width="900"><br>
  <sub>Quick add, folders, the Reader theme by day, settings</sub>
</p>

## Install

1. On your phone, download `Crumbs-x.y.z.apk` from the
   [latest release](https://github.com/reapertakumi/Crumbs-Android/releases/latest) and open it. Android asks once
   whether your browser may install apps.
2. Type the address you use for Crumbs in the browser, like `http://192.168.1.20:9099` or `https://192.168.1.20:9443`.
3. If you use Tailscale, add that address as the away address. The app takes whichever answers, home first.
4. Sign in. You stay signed in for a year.

With `https://` and Crumbs' own certificate, the app asks once whether you trust it. An encrypted Crumbs that is locked
can be unlocked from the app.

## Updates

The app asks GitHub for a new version when you open it and once a day.

- **Install by itself** (on): the update is installed on Wi-Fi while you aren't using Crumbs. Android asks once whether
  Crumbs may install apps. Before Android 12, it asks you to confirm each update.
- **Or by hand:** tap **Update** in the bar, or Settings → Updates → **Check now**.

Every download is checked against the checksum on GitHub, and Android only accepts it when it carries the same signature
as the app you have. Your settings and crumbs stay. Both can be turned off.

**Still on 2.0?** That version doesn't look by itself. Go to Settings → Updates → **Check now** once.

## Privacy

The app talks to your Crumbs server, and to GitHub for updates (that can be turned off). When your server can't be
reached, it opens the page you're saving to read its title and picture. Nothing else leaves the phone, and your sign-in
is left out of Android's cloud backup.

## Questions

**"Can't reach Crumbs"?** Check that the address opens in the phone's browser, with the port. Then Settings → Your
Crumbs → **Save & test**.

**Fonts look different from the web page?** The app uses your phone's own fonts (plain, serif or monospace) and leaves
the web page's fonts out to stay small.

**"App not installed"?** You have a version signed by someone else, for example one you built. Uninstall it first.

<details>
<summary><b>Build it yourself</b></summary>

With JDK 17, Gradle 8.14 and the Android SDK (platform 36):

```bash
gradle :app:testDebugUnitTest   # the tests, no phone needed
```

```bash
gradle :app:assembleRelease     # the real app
```

```bash
gradle :app:installDebug        # "Crumbs dev", next to the real app on a connected phone
```

It's Kotlin and Jetpack Compose. GitHub Actions tests and builds every push to `main` and publishes a release for each
`v*` tag, with the text of `RELEASE_NOTES.md`. Signing reads `CRUMBS_KEYSTORE` (PKCS12), `CRUMBS_KEYSTORE_PASSWORD` and
optionally `CRUMBS_KEY_ALIAS`; without them the debug key is used.

| In `app/src/main/java/io/github/reapertakumi/crumbs/` | |
| --- | --- |
| `Home`, `Layouts`, `Cards`, `Screens` | The screens, the four layouts, the cards |
| `Editor`, `ShareActivity` | Adding and editing, Share → Crumbs |
| `Store`, `Sync`, `SyncJob`, `Net`, `Tls` | The copy on the phone, the two-way sync, the connection |
| `Theme`, `Palettes`, `Look` | Colors. `Palettes` is made from the web page by `tools/palettes.py` |
| `Updater`, `UpdateReceiver` | Updates from GitHub |

The tests can also sync with a running Crumbs and save pictures of every screen:
`-Pcrumbs.server=http://127.0.0.1:9099,<API token> -Pcrumbs.shots=<folder>`.

</details>
