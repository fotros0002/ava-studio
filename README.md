# AVA Studio

**Advanced Voice & Audio Studio** — a Persian-first, RTL, responsive audio workspace.

## Run locally
Serve this folder from a secure origin (HTTPS or `localhost`) because microphone access requires a secure context. No build step or runtime dependency installation is required.

```bash
npm run check
```

Then serve the directory with any static web server and open `index.html`.

## Implemented foundation
- Responsive Persian RTL application shell and shared dark/light design tokens.
- Independent dashboard, recorder, archive, editor, player, settings, help and about routes.
- Real microphone capture with MediaRecorder, pause/resume, live spectrum visualization, bookmark timestamps and stop/cancel flow.
- IndexedDB storage for audio blobs and settings; recordings persist across page reloads.
- Import supported audio files, search/filter, favorite, download and delete.
- Playback seek, speed control, volume-compatible native audio element, and saved bookmarks.
- Real sample-level trim to a new PCM WAV file while preserving the original.
- PWA manifest and app-shell service worker.

## Development
Active work branch: `feat/ava-studio-core-20261212`. The `main` branch is kept as the release/default branch.

## Known boundaries
Audio merge, split UI, advanced timeline selection, undo/redo, editing bookmark metadata, and full audio-blob backup are not yet implemented. JSON export currently exports archive metadata only. Browser support, codec availability, and background recording behavior vary; recording while the device is locked is not guaranteed.

See [Architecture](docs/ARCHITECTURE.md) and [Test plan](docs/TEST-PLAN.md). Static syntax checks are not a substitute for real microphone/browser acceptance testing.