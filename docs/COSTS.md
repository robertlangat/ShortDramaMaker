# Operating cost estimate

Provider prices change often. These figures come from public pricing pages and pricing round-ups read in December 2026. **Re-check each provider's official pricing page before setting credit prices.**

## Per-unit prices used
| Item | Price | Source |
|---|---|---|
| Veo 3.1 (720p–1080p) | $0.40 / s | Gemini API pricing (via invideo.io summary, Aug 2026) |
| Veo 3.1 Fast | $0.10 / s (720p), $0.12 / s (1080p) | same |
| Veo 3.1 Lite | $0.05 / s (720p) | same |
| Gemini Omni Flash (Veo successor) | ≈ $0.10 / s at 720p (provider's own estimate) | ai.google.dev, via developersdigest.tech, Oct 2026 |
| OpenAI gpt-4o-mini-tts | ≈ $0.015 / min of speech | OpenAI model page |
| OpenAI whisper-1 | $0.006 / min | OpenAI model page |
| OpenAI gpt-4o-mini-transcribe | $0.003 / min | OpenAI pricing page |
| OpenAI gpt-image-2 | $30 / 1M image-output tokens (≈ $0.02–0.05 per image depending on size/quality) | OpenAI pricing (via third-party summaries) |

The script model (`gpt-5.6`) price was not verified. A 30-second script is a few thousand tokens, so expect cents, not dollars.

## One 30-second, 4-scene drama (generated at 720p, exported at 1080p)
| Step | Quantity | Low (Lite/Fast) | High (Veo 3.1) |
|---|---|---|---|
| Script | 1 call | ~$0.01 | ~$0.05 |
| Character portraits + storyboard frames | 6 images | $0.12 | $0.30 |
| Video clips | 30 s | $1.50 | $12.00 |
| Voices | ~0.5 min | <$0.01 | <$0.01 |
| Lip sync | 4 scenes | TBD (no provider yet) | TBD |
| FFmpeg render | ~1 CPU-min | ~$0.002 | ~$0.002 |
| **Total** | | **≈ $1.65** | **≈ $12.40** |

Video generation is over 90% of the cost. Two levers matter most:
1. Generate storyboard images first and video only after review. The step-by-step flow already does this.
2. Regenerate only the changed scene. The backend's per-scene content hashing already does this.

## Fixed infrastructure (starting point)
| Service | Monthly |
|---|---|
| API + 2 workers (managed VMs or containers) | $80–200 |
| Managed Postgres | $15–60 |
| Redis | $10–30 |
| Object storage + egress (e.g., 500 GB, R2 has no egress fee) | $8–50 |
| Firebase Auth / FCM | free tier for typical volumes |
| **Total** | **≈ $115–340 / month** before AI usage |

## Credits
The default credit costs are 2 credits per second of video, 1 per storyboard image, and so on, so a 30 s quick generate costs about 85 credits. They are placeholders. Set the price of a credit so that a 30 s video covers the provider cost of the model you pick, plus margin and Google Play's fee (15% on the first $1M of revenue for enrolled developers, otherwise 30%). All costs can be changed in the admin dashboard.
