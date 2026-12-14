/* 앱 설치용 기본 동작 (화면 파일만 저장, 검사 자료는 항상 인터넷으로) */
var CACHE = 'inspect2-v15';
var FILES = ['./', './index.html', './manifest.webmanifest', './icon-192.png', './icon-512.png', './icon-maskable-512.png', './apple-touch-icon.png'];
self.addEventListener('install', function (e) { e.waitUntil(caches.open(CACHE).then(function (c) { return c.addAll(FILES); })); self.skipWaiting(); });
self.addEventListener('activate', function (e) { e.waitUntil(caches.keys().then(function (ks) { return Promise.all(ks.filter(function (k) { return k !== CACHE; }).map(function (k) { return caches.delete(k); })); })); self.clients.claim(); });
self.addEventListener('fetch', function (e) {
  var u = new URL(e.request.url);
  if (u.origin !== location.origin) return;   // 구글 쪽 요청은 건드리지 않음
  e.respondWith(fetch(e.request).catch(function () { return caches.match(e.request); }));
});
