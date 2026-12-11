# AVA Studio — Architecture

- Persian-first RTL responsive web application; dependency-light native JavaScript modules.
- `src/app.js`: navigation, recording, archive, playback, editor and settings orchestration.
- `src/audio.js`: codec detection, time/size helpers, Web Audio decoding and PCM WAV trimming.
- `src/db.js`: IndexedDB persistence for recording blobs and settings.
- `src/styles.css`: shared design tokens, dark/light themes, responsive shell and components.
- `manifest.webmanifest` and `sw.js`: install metadata and same-origin application-shell caching.

## Data model
Recording: id, name, createdAt, duration, size, mime, blob, bookmarks, favorite, source, notes. Data is stored locally in IndexedDB.

## Browser limits
Microphone access requires HTTPS or localhost and explicit permission. Codec and file decoding support varies. Background recording and recording while a mobile device is locked are not guaranteed. Browser/site data clearing can erase local recordings; download important files.

## Current boundaries
Initial editor supports real trim-to-WAV; merge, split UI, undo/redo and advanced timeline selection remain future work. JSON export is metadata only, not an audio backup. Service worker caches the app shell, not recordings.