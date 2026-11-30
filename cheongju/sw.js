/* 하이트진로 청주공장 배차 - 앱 설치용 (내용은 매번 새로 불러옵니다) */
self.addEventListener('install', function () { self.skipWaiting(); });
self.addEventListener('activate', function (e) { e.waitUntil(self.clients.claim()); });
self.addEventListener('fetch', function (e) { e.respondWith(fetch(e.request)); });
