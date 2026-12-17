# Backend deployment

## Components
- **api**: FastAPI behind HTTPS. Stateless; scale horizontally.
- **worker**: Celery workers that run the generation pipeline and FFmpeg. They need CPU, disk in `WORK_DIR`, and FFmpeg with fonts. Scale by queue depth.
- **beat**: one instance only. It re-queues stalled jobs every 5 minutes and purges deleted media every hour.
- **PostgreSQL**, **Redis** (broker + rate limits), **S3-compatible storage** (AWS S3, Cloudflare R2, DigitalOcean Spaces, MinIO).

## Single host (Docker Compose)
```bash
cp .env.example .env    # set APP_ENV=production, AUTH_MODE=firebase, GENERATION_MODE=production,
                        # MEDIA_SIGNING_SECRET, STORAGE_BACKEND=s3 + S3_*, provider keys, ADMIN_EMAILS
docker compose up -d --build
docker compose logs -f api worker
```
The API container runs `alembic upgrade head` on start. Put `infrastructure/nginx/api.conf`, or a managed load balancer, in front for TLS, and set `API_BASE_URL` to the public HTTPS URL. Build the admin dashboard with `ADMIN_API_BASE_URL` pointing at that URL, and restrict who can reach it, for example with an IP allow-list or SSO in front.

## Production checklist
- `APP_ENV=production`: startup refuses dev auth and the default signing secret.
- `GENERATION_MODE=production`: demo providers are refused, so a missing key fails a job (with a refund) instead of returning sample media.
- Firebase service-account JSON mounted read-only, with its path in `FIREBASE_CREDENTIALS_JSON`. Set `FCM_ENABLED=true`.
- S3 bucket kept private; the API only hands out presigned URLs.
- Managed Postgres with daily backups and point-in-time recovery. Redis with AOF.
- Workers: start with 2 × (4 vCPU, 8 GB). A 30 s 1080×1920 render takes about 40–60 s of CPU on 2 vCPU in testing.
- Monitoring: alert on `failed_jobs_24h` (admin Overview), API 5xx, queue length (`celery inspect`) and disk use in `WORK_DIR`.
- Set `MEDIA_RETENTION_DAYS` to match the privacy policy.
- Rotate provider keys regularly. Keys never leave the server.

## Scaling notes
Video providers take minutes per clip. Workers block while polling, so run more worker processes for I/O-bound waiting than CPU count alone suggests, or move polling to webhook-driven continuation where the provider supports it. Rendering is CPU-bound; a separate `render` queue is a simple next step.
