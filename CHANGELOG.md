# Changelog

All releases of Crumbs for Android. Download them from
[GitHub Releases](https://github.com/reapertakumi/Crumbs-Android/releases).

## 2.0.1 (2026-12-05)

### Fixed
- **Away address over Tailscale on mobile data.** The app gave the away address only 3 seconds to answer. On mobile
  data the phone often reaches the Pi through a Tailscale relay, and the first connection after the phone was idle can
  take longer, so the app said *offline* while the browser could open Crumbs. The away address now gets up to
  10 seconds. The home address still gives up after 3 seconds, so being away from home is noticed just as quickly.

## 2.0.0 (2026-12-05)

**A real phone app.** Version 1 showed the Crumbs web page inside the app. Version 2 is a native app (Kotlin and
Jetpack Compose) made for the phone screen, and it keeps a full copy of your crumbs on the phone.

### New
- **Three views**, switched with one tap: **Grid** (2 big thumbnails per row), **List** (small thumbnail, the most
  text per screen) and **Dense** (3 thumbnails per row). Cards side by side are always the same height.
- **Offline first.** Browse, search, save, edit, move, tag and delete without your Pi. Changes are marked
  *Waiting to sync* and are sent as soon as the Pi can be reached, at home or over Tailscale, also in the background
  when the phone gets a network.
- **Newest edit wins.** If a crumb changed both on the phone and in Crumbs, the later change is kept and Settings →
  Sync tells you which.
- **Thumbnails and favicons kept on the phone**, so scrolling is smooth and the list looks complete offline
  (on Wi-Fi, or also on mobile data if you turn it on).
- **Side menu and bottom tabs.** The side menu has the folder tree (fold and unfold subfolders), tags, Trash and
  Settings. Choose which bottom tabs you want (Folders, Tags, Trash, Settings), or turn the bottom bar off.
- **Search, sort and filter.** Search names, links, descriptions and tags. Sort by newest, oldest, name, recently
  changed or site. Filter by folder (with or without subfolders) or tag.
- **Select several crumbs** with a long press to move, tag or trash them together. **Undo** after trashing.
- **Folders** can be created, renamed, recolored, moved and deleted, offline too.
- **Trash screen** with Restore, Delete for good and Empty trash.
- **Editor:** thumbnail from the page (flip through its pictures), from a photo, or none; name, link, folder (or a new
  one), tags with suggestions and description. It tells you when a link is already saved. **Save / Update** stays at
  the top while you scroll.
- **Dark mode** one tap away in the ⋮ menu, besides Settings → Appearance (system, light, dark). Crumbs black & white
  or Material You colors.
- **Choose what cards show:** tags, descriptions, site, favicons.
- **App shortcuts** (long-press the icon): Add, Sync, Settings.
- **Android 6.0 and newer** (version 1 needed Android 8).

### Changed
- **Share → Crumbs** uses the same editor as the app, as a sheet, and switches to editing when the link is already
  saved. *Save instantly* still works.
- **Tapping a crumb opens it in your browser.** The ⋮ button has Open, Edit, Share, Copy link, Move to folder, Select
  and Move to trash.
- Smaller download: about 1.6 MB.

### Carried over from 1.x
Your addresses, sign-in, settings, trusted certificate and anything still waiting to sync. Just update.

## 1.1.1 (2026-11-22)
- Card sizes work on the phone: Small, Medium and Large give 3, 2 and 1 cards per row.
- Android app section in Crumbs' Settings: app version, update status, **Check for updates** and **App settings**.

## 1.1.0 (2026-11-22)
- Opens instantly from the phone; home and Tailscale addresses are tried at the same time.
- Thumbnails, favicons and profile pictures kept on the phone.
- Tags in the share sheet, locked (encrypted) Crumbs, HTTPS with the Pi's own certificate.
- One sign-in lasts a year (API token).
- Updates from GitHub Releases, with automatic check and install.
- Settings → *Sign out on this phone*.

## 1.0.0 (2026-11-22)
- First release: the Crumbs web app in an app, **Share → Crumbs** with a quick editor or instant save, offline queue
  synced to the Pi, home Wi-Fi and Tailscale addresses.
