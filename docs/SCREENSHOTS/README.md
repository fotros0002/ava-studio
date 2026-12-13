# Screenshots — before/after the UX-01 redesign

**Honest status:** no physical device and no locally-runnable emulator exist in
this environment, so no before/after screenshots were captured by the agent.

What exists instead:
1. **CI evidence** — the `AVA Android QA` workflow uploads
   `ava-emulator-evidence-*` artifacts (launch screenshot + logcat + test XML)
   for every run of this branch:
   https://github.com/fotros0002/ava-studio/actions
2. **Before** (old control semantics): orb / primary button = start→pause→resume;
   stop only on a small side button (`RecorderPanel.kt` @ parent branch
   `qa/full-qa-20261212`).
3. **After** (this branch): primary 76 dp button + orb = start ↔ stop&save;
   dedicated pause/resume secondary; spinner + status text while
   PREPARING/STOPPING. The behavior contract is pinned by
   `RecorderControlsTest` (real Compose clicks), which is stronger evidence
   than a static image.
