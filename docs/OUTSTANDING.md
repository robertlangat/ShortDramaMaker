# Outstanding credentials, configuration and decisions

## Must have before production
| Item | Where it goes | Why |
|---|---|---|
| Firebase project (Auth: Email, Google, Anonymous; FCM) | `android/app/google-services.json`; backend `FIREBASE_PROJECT_ID`, `FIREBASE_CREDENTIALS_JSON`, `FCM_ENABLED=true`; admin `.env` web config | Real sign-in, push notifications |
| SHA-1/SHA-256 of debug + release keys in Firebase | Firebase console | Google Sign-In |
| OpenAI API key | `OPENAI_API_KEY` | Script, images, TTS, transcription, moderation |
| **Replacement TTS model ID** | `OPENAI_TTS_MODEL` | Current OpenAI TTS models shut down **6 Jan 2027** |
| Gemini API key + a currently supported video model ID | `GEMINI_API_KEY`, `GEMINI_VIDEO_MODEL` | Veo 3.1 preview IDs were retired 22 Oct 2026 |
| Lip-sync vendor (choose, contract, verify API) | new provider in `backend/app/providers/` | No lip-sync vendor is integrated yet |
| ElevenLabs key (optional) | `ELEVENLABS_API_KEY` | Higher-quality, accent-rich voices |
| S3-compatible bucket + keys | `STORAGE_BACKEND=s3`, `S3_*` | Media storage in production |
| Strong `MEDIA_SIGNING_SECRET`, DB password | `.env` | Security |
| Production API domain with TLS | `API_BASE_URL`, Android `-PSDM_API_BASE_URL` | App ↔ backend |
| Release keystore | `android/keystore.properties` (+ CI secrets) | Signed AAB |
| Play Console app, products, service account | `GOOGLE_PLAY_SERVICE_ACCOUNT_JSON`, admin `credit_packages`, `billing_enabled` | Purchases |
| AdMob app ID + rewarded unit + SSV URL | `-PSDM_ADMOB_APP_ID`, `BillingFeature.kt` constant, `ads_enabled` | Rewarded ads (test IDs used now) |
| Licensed music library | upload as templates/music assets | The default background music is a demo tone |

## Decisions for the owner
- The price of a credit and the cost table (see `docs/COSTS.md`).
- Legal review of `docs/legal/*` and of the jurisdictions you serve (Kenya DPA 2019, GDPR, COPPA…).
- Moderation staffing and response times for reports.
- Media retention period (`MEDIA_RETENTION_DAYS`).
- Which video model is the default, balancing quality against cost.

## Known limitations (honest list)
- **The Android app has not been compiled.** Google Maven and the Android SDK were blocked where it was written. Expect a round of compile fixes on the first build.
- Real AI providers are implemented from documentation and tested against mocked HTTP, but **none were called live** because no keys were available.
- Speaker diarization: `whisper-1` does not separate speakers, so speakers are assigned by hand.
- The "Audio" export shares the rendered soundtrack (`.m4a`). Per-stem export (dialogue / music separately) is not implemented.
- Sound effects: the toggle is passed to the renderer, but there is no sound-effect library yet.
- The editor's crop offers presets (centre square, 80% zoom), not free-form crop handles.
- "Trending templates" ranks by recorded template usage. It only becomes meaningful after real usage.
- Script-generation progress is reported at stage level, not token-streamed.
- Revenue figures in the dashboard are counts of verified purchases. Currency revenue comes from the Play Console.
