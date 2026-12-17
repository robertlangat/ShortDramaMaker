"""Redis fixed-window rate limiter used as a FastAPI dependency."""
from __future__ import annotations

import time

import redis
from fastapi import Depends, HTTPException, Request, status

from app.auth import current_user
from app.config import get_settings
from app.models import User

_client: redis.Redis | None = None


def get_redis() -> redis.Redis:
    global _client
    if _client is None:
        _client = redis.Redis.from_url(get_settings().redis_url)
    return _client


def hit(bucket: str, limit: int, window_s: int = 60) -> None:
    window = int(time.time() // window_s)
    key = f"rl:{bucket}:{window}"
    try:
        r = get_redis()
        pipe = r.pipeline()
        pipe.incr(key)
        pipe.expire(key, window_s + 5)
        count = pipe.execute()[0]
    except redis.RedisError:
        return  # fail open: availability over strictness if Redis is briefly down
    if count > limit:
        raise HTTPException(status.HTTP_429_TOO_MANY_REQUESTS, "rate limit exceeded",
                            headers={"Retry-After": str(window_s)})


def api_rate_limit(request: Request, user: User = Depends(current_user)) -> User:
    hit(f"api:{user.id}", get_settings().rate_limit_per_minute)
    return user


def generation_rate_limit(user: User = Depends(api_rate_limit)) -> User:
    hit(f"gen:{user.id}", get_settings().generation_rate_limit_per_minute)
    return user
