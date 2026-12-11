const C='ava-studio-v1',A=['./','./index.html','./src/app.js','./src/db.js','./src/audio.js','./src/styles.css','./manifest.webmanifest','./public/icon.svg'];
self.addEventListener('install',e=>e.waitUntil(caches.open(C).then(c=>c.addAll(A)).then(()=>self.skipWaiting())));
self.addEventListener('activate',e=>e.waitUntil(caches.keys().then(keys=>Promise.all(keys.filter(k=>k!==C).map(k=>caches.delete(k)))).then(()=>self.clients.claim())));
self.addEventListener('fetch',e=>{
 if(e.request.method!=='GET'||new URL(e.request.url).origin!==self.location.origin)return;
 e.respondWith(caches.match(e.request).then(hit=>{
  if(hit)return hit;
  return fetch(e.request).then(response=>{
   if(response.ok){const copy=response.clone();caches.open(C).then(cache=>cache.put(e.request,copy));}
   return response;
  }).catch(()=>caches.match('./index.html'));
 }));
});