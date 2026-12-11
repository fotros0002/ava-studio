# Test plan

Static checks: run `npm run check`; validate manifest JSON; verify every referenced asset exists.

Manual browser acceptance (HTTPS/localhost + microphone required):
1. Grant permission; start, pause, resume, bookmark, stop and cancel recording.
2. Verify recording appears in archive and survives reload.
3. Import supported audio; search, favorite, download and delete.
4. Play, seek, change speed/volume and jump to a bookmark.
5. Trim a real interval to WAV; verify output plays and source remains unchanged.
6. Change theme and reload; verify setting persists.
7. Check responsive navigation, keyboard focus and PWA install.

Manual tests are not represented as passed by static repository checks.