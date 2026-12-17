# Setup

## Backend (FastAPI)

Requirements: Python 3.11+, PostgreSQL 14+, Redis 6+, FFmpeg and FFprobe on `PATH`, and the DejaVu fonts (for subtitles and the AI label).

```bash
cd backend
python -m venv .venv && . .venv/bin/activate
pip install -r requirements-dev.txt
cp ../.env.example .env            # edit DATABASE_URL, MEDIA_SIGNING_SECRET, …
alembic upgrade head               # create the schema
uvicorn app.main:app --reload      # API on :8000, interactive docs at /docs
celery -A app.tasks.celery_app worker -l INFO      # second terminal: generation jobs
celery -A app.tasks.celery_app beat -l INFO        # third terminal: recovery + cleanup schedules
```

For single-process experiments, `CELERY_EAGER=true` runs jobs inline in the API process.

Tests need a throwaway database named `sdm_test`. The suite drops and recreates its schema.

```bash
createdb sdm_test
pytest -q                          # ~2–3 min, includes the full 1080×1920 render journey
ruff check app tests alembic
```

### Dev authentication
With `AUTH_MODE=dev`, the API accepts `Authorization: Bearer dev:<uid>:<email>`, or `dev:<uid>:guest` for a guest. Startup refuses this mode when `APP_ENV=production`. For real sign-in, set `AUTH_MODE=firebase` together with `FIREBASE_PROJECT_ID` and `FIREBASE_CREDENTIALS_JSON`.

## Admin dashboard

```bash
cd admin-dashboard
cp .env.example .env               # VITE_API_BASE_URL + Firebase web config
npm install
npm run dev                        # http://localhost:5173
```

Admins are users whose email is in `ADMIN_EMAILS` on the backend. The role is granted on first sign-in, and every admin route is checked on the server.

## Android app

Requirements: Android Studio (current stable), JDK 17, Android SDK 36.

1. Open the `android/` folder in Android Studio and let Gradle sync.
   - The versions in `gradle/libs.versions.toml` are known releases, but they could not be resolved when this code was written. If sync reports a missing version, accept Android Studio's suggested update.
   - Run **Tools → AGP Upgrade Assistant** to move to the latest Android Gradle Plugin. AGP 9 includes built-in Kotlin support, and the assistant migrates the build files for it.
2. Optional: add Firebase.
   - Create a Firebase project and add an Android app with package `com.shortdramamaker.ai`. Add a second one for `com.shortdramamaker.ai.debug` if you want Firebase in debug builds.
   - Download `google-services.json` into `android/app/`. It is ignored by git.
   - Enable Email/Password, Google and Anonymous sign-in. Add your debug and release SHA-1 fingerprints for Google sign-in.
3. Run on an emulator. Debug builds call `http://10.0.2.2:8000`. Override that with `-PSDM_API_BASE_URL=http://<lan-ip>:8000` on a physical device. Cleartext HTTP is only allowed for `10.0.2.2` and `localhost`.
4. Tests:
   ```bash
   ./gradlew testDebugUnitTest            # JVM unit tests
   ./gradlew connectedDebugAndroidTest    # Compose UI tests (emulator required)
   ./gradlew :app:lintDebug
   ```

Without `google-services.json` the app still builds and runs. Sign-in is then a local developer identity, so a backend with `AUTH_MODE=dev` is required. Release builds never send dev tokens.
