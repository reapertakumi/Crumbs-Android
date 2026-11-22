**Faster, and ready for the current Crumbs.**

**Speed**
- Opens instantly: the page comes from the phone, while the Pi is checked in the background.
- Home and Tailscale addresses are tried at the same time instead of one after the other, and the app switches when
  your phone changes networks.
- Thumbnails, favicons and profile pictures are kept on the phone (up to 200 MB), so scrolling doesn't download them again.
- The app no longer downloads your whole bookmark list when you open it or share a link: the web app hands it over.

**New in Crumbs, now in the app**
- Tags in the share sheet: autocomplete from your tags, and your most used ones as chips to tap.
- Encrypted database: when Crumbs is locked after a restart, the app says so. Shares wait on the phone and sync
  once you've typed the key.
- HTTPS (`https://…:9443`) with the Pi's own certificate: you're asked once to trust it, and from then on exactly that certificate is accepted.
  The redirect from http to https is followed too.
- One sign-in now lasts a year (an API token, like the browser extension), instead of 30 days.

**Updates**
- The app checks GitHub for new versions and shows **Update** at the bottom. One tap downloads and installs it.
  Settings → Updates: check automatically, install automatically, Check now.
- From this version on, Android may install later updates without asking again (Android 12 and newer).

**Also**
- Settings → *Sign out on this phone*.

**Install:** download the `.apk` below on your phone and open it. It installs over 1.0.0; your settings stay.
