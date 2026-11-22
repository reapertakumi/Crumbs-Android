/*
 * Crumbs for Android: runs first in every Crumbs page (the app serves it at /__crumbs_app.js).
 *  - status bar colour follows the page (light, dark, color themes)
 *  - card size works on phones (Small / Medium / Large = 3 / 2 / 1 columns)
 *  - "Android app" section in Settings: version, updates, app settings
 *  - after you sign in, a one-year token so the app stays signed in
 *  - folders, tags and saved links for the share sheet
 *  - exports (blob links) saved to Downloads
 */
(function () {
  if (window.__crumbsApp) return;
  window.__crumbsApp = 1;
  var A = window.CrumbsAndroid;
  if (!A) return;
  var root = document.documentElement;

  // ---- status bar colour ----
  function bg() {
    try {
      var c = getComputedStyle(root).backgroundColor;
      if ((!c || c === 'rgba(0, 0, 0, 0)') && document.body) c = getComputedStyle(document.body).backgroundColor;
      A.theme(c || '');
    } catch (e) {}
  }

  // ---- card size on phones ----
  // Crumbs caps every card at 155px on narrow screens, so Small/Medium/Large all
  // looked the same. Here the card scale picks the number of columns instead.
  var css = document.createElement('style');
  css.textContent =
    '@media (max-width: 640px) {' +
    ' html:not([data-layout="list"]):not([data-layout="compact"]) .grid { grid-template-columns: repeat(var(--crumbs-cols, 2), minmax(0, 1fr)) !important; }' +
    ' html[data-layout="compact"] .grid { grid-template-columns: repeat(var(--crumbs-ccols, 2), minmax(0, 1fr)) !important; }' +
    ' html[data-crumbs-cols="1"] .card-desc { display: -webkit-box !important; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; }' +
    ' html[data-crumbs-cols="3"] .card-body, html[data-crumbs-cols="4"] .card-body { padding: 8px 10px; }' +
    ' html[data-crumbs-cols="3"] .card-meta, html[data-crumbs-cols="4"] .card-meta { display: none; }' +
    '}' +
    '.crumbs-app-row { display: flex; gap: 8px; flex-wrap: wrap; margin-top: 8px; }';
  (document.head || root).appendChild(css);

  var lastCols = '';
  function cols() {
    var px = parseFloat(getComputedStyle(root).getPropertyValue('--card-min')) || 250;
    var n = px <= 165 ? 4 : px <= 215 ? 3 : px <= 290 ? 2 : 1;
    if (window.innerWidth < 340 && n > 2) n = 2;
    var key = n + '';
    if (key === lastCols) return;
    lastCols = key;
    root.style.setProperty('--crumbs-cols', n);
    root.style.setProperty('--crumbs-ccols', Math.max(1, Math.min(n, 2)));
    root.setAttribute('data-crumbs-cols', key);
  }

  var t;
  function changed() {
    clearTimeout(t);
    t = setTimeout(function () { bg(); cols(); }, 50);
  }

  // ---- "Android app" in Crumbs' Settings ----
  function appSection() {
    var dlg = document.getElementById('settings');
    if (!dlg || dlg.querySelector('.crumbs-app')) return;
    var body = dlg.querySelector('.modal-body') || dlg;
    var box = document.createElement('div');
    box.className = 'setting crumbs-app';
    box.innerHTML =
      '<div class="setting-label">Android app</div>' +
      '<p class="muted small" id="crumbs-app-info"></p>' +
      '<div class="crumbs-app-row">' +
      '<button type="button" class="btn small" id="crumbs-app-update">Check for updates</button>' +
      '<button type="button" class="btn small" id="crumbs-app-settings">App settings</button>' +
      '</div>';
    body.appendChild(box);
    box.querySelector('#crumbs-app-settings').addEventListener('click', function () { A.openSettings(); });
    box.querySelector('#crumbs-app-update').addEventListener('click', function () {
      var b = this;
      if (b.dataset.ready) { A.installUpdate(); b.textContent = 'Downloading…'; b.disabled = true; return; }
      b.textContent = 'Checking…';
      b.disabled = true;
      A.checkUpdate();
    });
    info();
    new MutationObserver(function () { if (dlg.open) info(); }).observe(dlg, { attributes: true, attributeFilter: ['open'] });
  }

  function info() {
    try {
      var i = JSON.parse(A.appInfo());
      show(i);
    } catch (e) {}
  }

  function show(i) {
    var p = document.getElementById('crumbs-app-info');
    var b = document.getElementById('crumbs-app-update');
    if (!p || !b) return;
    p.textContent = 'Crumbs for Android ' + i.version +
      (i.update ? ' · version ' + i.update + ' is ready' : i.checked ? ' · up to date' : '') +
      (i.error ? ' · ' + i.error : '');
    b.disabled = false;
    if (i.update) { b.textContent = 'Update to ' + i.update; b.dataset.ready = '1'; }
    else { b.textContent = 'Check for updates'; delete b.dataset.ready; }
  }
  window.__crumbsAppInfo = show; // the app calls this when a check finishes

  document.addEventListener('DOMContentLoaded', function () {
    bg();
    cols();
    appSection();
    var o = { attributes: true, attributeFilter: ['data-theme', 'class', 'style', 'data-palette', 'data-layout'] };
    new MutationObserver(changed).observe(root, o);
    if (document.body) new MutationObserver(changed).observe(document.body, o);
  });
  window.addEventListener('resize', changed);
  try { matchMedia('(prefers-color-scheme: dark)').addEventListener('change', changed); } catch (e) {}

  // ---- sign-in, folders, tags ----
  var of = window.fetch;
  window.fetch = function (u, o) {
    var p = of.apply(this, arguments);
    try {
      var path = (typeof u === 'string' ? u : (u && u.url) || '').replace(location.origin, '').split('?')[0];
      var m = ((o && o.method) || 'GET').toUpperCase();
      if (m === 'POST' && (path === '/api/login' || path === '/api/setup' || path === '/api/register') && o && typeof o.body === 'string') {
        var body = o.body;
        p.then(function (r) {
          if (!r.ok) return;
          of('/api/token', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: body })
            .then(function (x) { return x.ok ? x.json() : null; })
            .then(function (j) { if (j && j.token) A.token(j.token); })
            .catch(function () {});
        }).catch(function () {});
      } else if (m === 'POST' && path === '/api/logout') {
        p.then(function () { A.token(''); }).catch(function () {});
      } else if (m === 'GET' && path === '/api/bookmarks') {
        p.then(function (r) {
          if (!r.ok) return;
          r.clone().json().then(function (d) {
            setTimeout(function () {
              try {
                A.data(JSON.stringify({
                  folders: d.folders || [],
                  rows: (d.bookmarks || []).map(function (x) { return [x.url, x.folderId, x.tags || []]; })
                }));
              } catch (e) {}
            }, 1200);
          });
        }).catch(function () {});
      }
    } catch (e) {}
    return p;
  };

  // ---- exports ----
  var click = HTMLAnchorElement.prototype.click;
  HTMLAnchorElement.prototype.click = function () {
    if (this.download && this.href.indexOf('blob:') === 0) {
      var name = this.download;
      fetch(this.href).then(function (r) { return r.blob(); }).then(function (b) {
        var f = new FileReader();
        f.onload = function () {
          var s = String(f.result);
          A.save(s.substring(s.indexOf(',') + 1), name, b.type || 'application/octet-stream');
        };
        f.readAsDataURL(b);
      });
      return;
    }
    return click.apply(this, arguments);
  };
})();
