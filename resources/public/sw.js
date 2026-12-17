/* CGEN Service Worker: offline-first caching for generated apps.
   Versioned: bump the CACHE const to invalidate old caches on upgrade.
   IMPORTANT: any change to a static asset (css/js/vendor) must bump this,
   otherwise clients keep serving the stale cached asset (cache-first). */
const CACHE = 're-v5';

self.addEventListener('install', (event) => {
  event.waitUntil(
    caches.open(CACHE).then((cache) =>
      cache.addAll([
        '/',
        '/vendor/bootstrap.min.css',
        '/vendor/bootstrap.bundle.min.js',
        '/vendor/bootstrap-icons.css',
        '/css/fk-table-select.css',
        '/css/tabgrid.css',
        '/images/logo.png',
        '/favicon.ico',
        '/manifest.json',
      ])
    )
  );
  self.skipWaiting();
});

self.addEventListener('activate', (event) => {
  event.waitUntil(
    caches.keys().then((keys) =>
      Promise.all(keys.filter((k) => k !== CACHE).map((k) => caches.delete(k)))
    )
  );
  self.clients.claim();
});

self.addEventListener('fetch', (event) => {
  const { request } = event;
  const url = new URL(request.url);

  // Never intercept API responses (grid data, FK options, CRUD, reports).
  // Leaving them unhandled means the browser always goes to the network, so
  // dropdowns and dynamic data are never served from a stale cache.
  if (request.method !== 'GET' || url.origin !== self.location.origin) return;
  if (url.pathname.startsWith('/api/')) return;

  // Network-first for HTML navigations (fall back to cache when offline).
  if (request.mode === 'navigate') {
    event.respondWith(
      fetch(request)
        .then((response) => {
          const copy = response.clone();
          caches.open(CACHE).then((cache) => cache.put(request, copy));
          return response;
        })
        .catch(() => caches.match(request).then((cached) => cached || caches.match('/')))
    );
    return;
  }

  // Cache-first ONLY for static assets (js/css/vendor/images/fonts/json).
  const isAsset = /\.(?:css|js|mjs|png|jpe?g|gif|svg|ico|webp|woff2?|ttf|otf|eot|json|txt)$/i.test(url.pathname);
  if (isAsset) {
    event.respondWith(
      caches.match(request).then(
        (cached) =>
          cached ||
          fetch(request).then((response) => {
            const copy = response.clone();
            if (response.ok) caches.open(CACHE).then((cache) => cache.put(request, copy));
            return response;
          })
      )
    );
    return;
  }

  // Everything else (forms, reports, pages): network-first, cache fallback.
  event.respondWith(
    fetch(request)
      .then((response) => {
        const copy = response.clone();
        if (response.ok) caches.open(CACHE).then((cache) => cache.put(request, copy));
        return response;
      })
      .catch(() => caches.match(request))
  );
});