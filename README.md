# Short Drama Maker

AI-powered Android app for turning story ideas, scripts, photos and audio recordings into short dramas, animated stories and social videos. Package: `com.shortdramamaker.ai`.

> **Status (read this first).** The backend and admin dashboard are built and tested. The Android app is written in full (Kotlin, Compose, multi-module) but **has not been compiled yet**: the environment it was written in had no access to Google's Maven or the Android SDK. The first task is a Gradle sync and build; see [docs/TESTING_REPORT.md](docs/TESTING_REPORT.md). Until provider API keys are added, generation runs on clearly labelled **demo providers** that produce sample media.

## Repository layout

```
android/            Kotlin + Jetpack Compose app (MVVM + Clean Architecture, Hilt, Room, Media3, WorkManager)
  app/              entry point, navigation, splash, push, icon
  build-logic/      Gradle convention plugins
  core/{common,model,network,database,data,domain,designsystem,media}
  feature/{authentication,home,script,characters,storyboard,generation,editor,templates,projects,series,profile,billing}
backend/            Python FastAPI + PostgreSQL + Redis + Celery + FFmpeg
  app/providers/    pluggable AI providers (demo, OpenAI, Google Veo, ElevenLabs)
  app/rendering/    FFmpeg render pipeline
  alembic/          database migrations
  tests/            pytest suite incl. the full user journey with ffprobe validation
admin-dashboard/    React + TypeScript + MUI admin console
infrastructure/     reverse-proxy example
docs/               setup, API configuration, deployment, Play publishing, legal drafts, test report
sample-projects/    sample inputs used by the tests
docker-compose.yml  Postgres, Redis, API, worker, beat, admin
```

## Quick start (local)

```bash
cp .env.example .env          # set POSTGRES_PASSWORD and MEDIA_SIGNING_SECRET at minimum
docker compose up --build     # API :8000 (docs at /docs), admin :5173
```

Then open `android/` in Android Studio, sync Gradle, and run the `app` configuration on an emulator. Debug builds point at `http://10.0.2.2:8000`, which is your machine as seen from the emulator. Without `google-services.json`, the app runs in developer sign-in mode against a backend with `AUTH_MODE=dev`.

Full instructions: [docs/SETUP.md](docs/SETUP.md).

## How generation works

1. The app calls the backend. Every paid AI request goes through the backend, which holds all keys.
2. The backend estimates the credit cost, charges it atomically (with an idempotency key), and queues a Celery job.
3. The worker runs real pipeline stages: script → characters → storyboard images → video clips → voices → lip-sync → FFmpeg render. Progress is reported per stage from those real statuses.
4. Jobs keep running if the app is closed. The user gets a push notification (FCM) or a WorkManager-polled local notification when the job finishes.
5. Each step is content-hashed per scene. Regenerating one scene re-renders only that scene and keeps every other clip and its audio.
6. Failed jobs are refunded automatically. Cancelled jobs refund the unused share of their credits.

Providers are chosen per function (script, image, video, voice, transcription, lip-sync) by environment variable. Admins can switch them in the dashboard without an app release. With `GENERATION_MODE=production` the demo providers are refused.

## Documentation

| Doc | Contents |
|---|---|
| [SETUP.md](docs/SETUP.md) | Local setup for all three parts |
| [API_CONFIGURATION.md](docs/API_CONFIGURATION.md) | Each AI provider: keys, models, what was verified |
| [BACKEND_DEPLOYMENT.md](docs/BACKEND_DEPLOYMENT.md) | Production deployment, scaling, backups |
| [PLAY_PUBLISHING.md](docs/PLAY_PUBLISHING.md) | Signing, Play Console, Data safety, AI-content policy |
| [OUTSTANDING.md](docs/OUTSTANDING.md) | Credentials and decisions still needed |
| [COSTS.md](docs/COSTS.md) | Operating cost estimate from provider pricing |
| [TESTING_REPORT.md](docs/TESTING_REPORT.md) | What was built, tested and verified |
| [legal/](docs/legal) | Privacy policy and terms (drafts for legal review) |
