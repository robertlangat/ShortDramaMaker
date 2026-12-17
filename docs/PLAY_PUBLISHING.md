# Google Play publishing guide

## 1. Signing
```bash
keytool -genkeypair -v -keystore release.jks -alias sdm -keyalg RSA -keysize 4096 -validity 10000
```
Create `android/keystore.properties` (git-ignored) with `storeFile`, `storePassword`, `keyAlias` and `keyPassword`, then:
```bash
./gradlew :app:bundleRelease -PSDM_API_BASE_URL=https://api.yourdomain.com -PSDM_ADMOB_APP_ID=ca-app-pub-XXXX~YYYY
```
Enrol in **Play App Signing**. CI can also produce the AAB: set `vars.ANDROID_RELEASE_ENABLED=true` plus the keystore and `google-services.json` secrets (see `.github/workflows/android.yml`).

## 2. Target API
The project targets **API 36 (Android 16)**. Google Play has required this for new apps and updates since **31 Aug 2026**.

## 3. Play Console declarations
- **Data safety:**
  - Collected: email, name, user IDs, photos and audio you upload, app interactions, crash logs, purchase history, device ID (push token), and advertising ID if ads are on.
  - Data is encrypted in transit and users can request deletion (in-app account deletion). It is shared with AI service providers for processing, which you must declare.
- **AI-generated content policy:**
  - In-app reporting is on every project's export screen.
  - Prompt moderation blocks sexual content involving minors and impersonation.
  - Videos carry an "AI-generated" label by default.
  - Uploads of real people require consent.
  - Keep the moderation queue in the admin dashboard staffed.
- **Account deletion:** in the app under Profile → Delete account. Play also requires a **web link** for deletion requests; publish one.
- **Content rating questionnaire:** user-generated AI content, so answer the UGC questions accordingly.
- **Ads:** declare "contains ads" only once AdMob is enabled. Use the production AdMob app ID and rewarded unit, replacing the Google test IDs in `BillingFeature.kt` / `build.gradle.kts`. Set up server-side verification to `https://<api>/api/v1/ads/reward-callback`.
- **Payments:** create the in-app products `credits_100`, `credits_500` and `credits_1200` and the subscriptions `pro_monthly` and `pro_yearly`, or edit the IDs in Configuration → credit_packages. Give the Play service account "View financial data" access and set `GOOGLE_PLAY_SERVICE_ACCOUNT_JSON`. Then turn on `billing_enabled` in the admin dashboard.
- **Permissions:** none sensitive. There is no camera, microphone, location or contacts permission; the system pickers and the camera app are used instead.

## 4. Store listing
Use `docs/assets/play_store_icon_512.png` as the icon. Disclose AI generation in the description. Screenshots must show real app output: on a production build, not the demo providers.

## 5. Before the first release
Work through `docs/OUTSTANDING.md`, run an internal-testing track, and confirm that purchase verification, rewarded-ad SSV and FCM all work against production credentials.
