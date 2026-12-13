/* Kenttä service worker: makes the app installable and usable with a poor connection.
 * - The app shell (pages, scripts, styles, fonts) is cached, so the app opens offline.
 * - API reads are network-first with the last answer as fallback, so today's jobs, the work card and
 *   hours stay readable offline. Writes are never cached here: the app's own offline queue resends them.
 * - On logout the app asks to clear the cached API answers (message "clear-api"). */
const VERSION = "kentta-v1";
const SHELL = `${VERSION}-shell`;
const API = `${VERSION}-api`;
const scope = new URL(self.registration.scope);

self.addEventListener("install", (event) => {
  event.waitUntil(caches.open(SHELL).then((cache) => cache.addAll([scope.pathname, `${scope.pathname}index.html`]).catch(() => undefined)));
  self.skipWaiting();
});

self.addEventListener("activate", (event) => {
  event.waitUntil(caches.keys().then((keys) => Promise.all(keys.filter((key) => !key.startsWith(VERSION)).map((key) => caches.delete(key)))));
  self.clients.claim();
});

self.addEventListener("message", (event) => {
  if (event.data === "clear-api") event.waitUntil(caches.delete(API));
});

const isApi = (url) => url.pathname.includes("/api/") || url.pathname.includes("/backend/");

self.addEventListener("fetch", (event) => {
  const request = event.request;
  if (request.method !== "GET") return;
  const url = new URL(request.url);
  if (url.origin !== self.location.origin) return;

  if (isApi(url)) {
    // Login checks and public links are always live.
    if (url.pathname.includes("/auth/") || url.pathname.includes("/portal/")) return;
    event.respondWith(fetch(request).then((response) => {
      if (response.ok) {
        const copy = response.clone();
        caches.open(API).then((cache) => cache.put(request, copy));
      }
      return response;
    }).catch(() => caches.open(API).then((cache) => cache.match(request)).then((cached) => cached || Response.error())));
    return;
  }

  if (request.mode === "navigate") {
    event.respondWith(fetch(request).then((response) => {
      const copy = response.clone();
      caches.open(SHELL).then((cache) => cache.put(request, copy));
      return response;
    }).catch(() => caches.match(request).then((cached) => cached || caches.match(scope.pathname))));
    return;
  }

  // Built assets have content hashes in their names, so a cached copy is always right.
  if (url.pathname.includes("/_next/") || url.pathname.includes("/icons/") || url.pathname.endsWith(".woff2")) {
    event.respondWith(caches.match(request).then((cached) => cached || fetch(request).then((response) => {
      if (response.ok) {
        const copy = response.clone();
        caches.open(SHELL).then((cache) => cache.put(request, copy));
      }
      return response;
    })));
  }
});
