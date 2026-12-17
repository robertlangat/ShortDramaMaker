# Testing report — 17 Dec 2026

## Environment
Linux, 2 vCPU, Python 3.13, PostgreSQL 16, Redis, FFmpeg 6.1, Node 22.
**The Android SDK and Google Maven / Gradle Plugin Portal were blocked by the network policy**, so nothing Android was compiled or run.

## Results

| Component | Build | Tests | Notes |
|---|---|---|---|
| Backend (FastAPI) | ✅ runs (uvicorn) | ✅ **48 / 48 passed** (≈3.7 min) | `ruff` clean. Alembic migration applied from scratch by the test suite. |
| Admin dashboard | ✅ `tsc -b && vite build` | ✅ manual run in headless Chromium against the live API | Sign-in, Overview stats, templates list and configuration page rendered with live data; no console errors |
| Android app | ✅ `assembleDebug` in GitHub Actions | ✅ JVM unit tests + `lintDebug` pass in CI | Compiled on GitHub runners (this workspace can't reach Google Maven). Three build fixes were needed. **Not yet run on a device or emulator; Compose UI tests (`connectedDebugAndroidTest`) not yet run.** |

## Backend coverage (all passing)
- **Full user journey** (`test_journey.py`), the spec's 14 steps:
  - Register; generate the script; generate 2 characters and a 4-scene storyboard; generate clips and dialogue; sync audio.
  - Render a **30-second** video and export it at **1080×1920**. ffprobe check: H.264 High, yuv420p, 30 fps, AAC 48 kHz, 30.0 s ± 0.25 s. SRT is present.
  - Regenerate one scene: only that scene's clip changes and every other clip key is preserved. Export the updated version (v2).
  - Generate episode 2: same series, same character IDs and reference images, story bible holds both episodes and the full cast.
- **Credits**: idempotent spend/refund; insufficient credits returns 402; **8 concurrent spends cannot overdraw**. This test caught a real bug (stale ORM balance under the row lock), which is fixed.
- **Jobs**:
  - A repeated Idempotency-Key returns the same job and charges once.
  - Provider failure refunds automatically. Transient errors are retried with backoff. Invalid model JSON is rejected.
  - A queued job cancels with a refund; a running job stops at the next stage.
  - A stale job is recovered and completed after a simulated worker crash.
  - Quick Generate runs all 8 stages with progress from real stage statuses and sends a completion notification.
- **Media**:
  - Upload type sniffing; signed URLs, with tampered signatures rejected.
  - Consent is required for real-person photos; a locked character reference can't be swapped.
  - **Keep Original Audio**: video length matches the audio, and the waveform fingerprint is unchanged.
  - All 5 aspect ratios and 4 frame rates render. Editor operations render: crop, rotate, speed, filters, colour, wipe transition, burned subtitles.
  - Audio-to-video keeps the original audio length.
- **Platform**:
  - Prompt moderation, with blocked prompts logged.
  - Projects private by default; search, filter, favourite, duplicate, soft-delete and restore.
  - Offline-sync conflict detection; storyboard add, duplicate, reorder and delete.
  - Webhook HMAC and de-duplication; admin RBAC, config and audit log.
  - Templates added by an admin go live without an app release; "trending" uses real usage counts.
  - Google Play verification with replay protection; AdMob SSV ECDSA verification with replay protection.
- **Provider adapters** (mocked HTTP): OpenAI structured-output request shape, 429 treated as transient, missing keys fail cleanly, Veo long-running-operation polling, and production mode refusing demo providers.

## Sample output
A 30 s Quick Generate run in demo mode produced `1080×1920, h264/aac, 30.000 s, 2.2 MB`, with all 8 stages done. Frames show the "DEMO PREVIEW" banner, the "AI-generated" label and burned-in subtitles. Rendering on 2 vCPU took about 40 s.

## Not verified
- Any live call to OpenAI, Google or ElevenLabs (no keys available).
- Firebase Auth, FCM, Google Play Billing and AdMob against real services. The server-side verification logic is unit-tested.
- The Android app on a real device or emulator, its Compose UI tests, and a signed release AAB.

## Next steps to close the gaps
1. Install the debug APK from the latest Android Actions run on a device or emulator, pointed at a running backend, and walk through the main flows. Run `./gradlew connectedDebugAndroidTest` on an emulator.
2. Add provider keys in a staging backend and re-run `test_journey.py` with `GENERATION_MODE=production` and the real providers selected.
