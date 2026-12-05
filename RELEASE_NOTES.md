**Crumbs for Android 2.0.1: Tailscale on mobile data.**

- **Fixed: "can't reach Crumbs" over Tailscale on mobile data.** The app gave your away address only 3 seconds to
  answer. On mobile data your phone often reaches the Pi through a Tailscale relay, and the first connection after the
  phone was idle can take longer, so the app said *offline* while the browser could open Crumbs. The away address
  now gets up to 10 seconds. Home is still checked first and given up on after 3 seconds.

Make sure Settings → **Away address** has your Pi's Tailscale address with the port, for example
`http://100.x.y.z:9099`, then tap **Save & test**.

New in 2.0 (a native phone app, offline first, three views, dark mode and more): see the
[changelog](https://github.com/reapertakumi/Crumbs-Android/blob/main/CHANGELOG.md).

**Install:** download the `.apk` below and open it, or tap **Update** in the app.
