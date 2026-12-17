"""Credit ledger. Every balance change is a row in credit_transactions with a unique
idempotency key, applied under a row lock on the user so concurrent requests can't
double-spend and retried requests can't double-grant or double-charge."""
from __future__ import annotations

from datetime import UTC, datetime, timedelta

from fastapi import HTTPException, status
from sqlalchemy import select
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session

from app.models import AppConfig, CreditTransaction, User

# Default costs (credits). Admins override via app_config key "credit_costs".
DEFAULT_COSTS: dict[str, int] = {
    "script": 2,
    "script_rewrite": 1,
    "character_image": 2,
    "storyboard_image": 1,
    "video_scene_per_second": 2,
    "voice_line": 1,
    "transcription_per_minute": 2,
    "lipsync_scene": 3,
    "render": 2,
}


class InsufficientCredits(HTTPException):
    def __init__(self, needed: int, balance: int):
        super().__init__(status.HTTP_402_PAYMENT_REQUIRED,
                         {"error": "insufficient_credits", "needed": needed, "balance": balance})


def costs(db: Session) -> dict[str, int]:
    row = db.get(AppConfig, "credit_costs")
    merged = dict(DEFAULT_COSTS)
    if row and isinstance(row.value, dict):
        merged.update({k: int(v) for k, v in row.value.items()})
    return merged


def _existing(db: Session, key: str) -> CreditTransaction | None:
    return db.scalar(select(CreditTransaction).where(CreditTransaction.idempotency_key == key))


def _apply(db: Session, user: User, amount: int, kind: str, key: str,
           reference: str | None, allow_negative: bool = False) -> CreditTransaction:
    prior = _existing(db, key)
    if prior is not None:
        return prior
    # populate_existing: re-read the balance under the lock instead of trusting the
    # identity-map copy, otherwise concurrent spends can overdraw.
    locked = db.scalar(select(User).where(User.id == user.id).with_for_update()
                       .execution_options(populate_existing=True))
    assert locked is not None
    new_balance = locked.credit_balance + amount
    if new_balance < 0 and not allow_negative:
        raise InsufficientCredits(-amount, locked.credit_balance)
    locked.credit_balance = new_balance
    tx = CreditTransaction(user_id=user.id, amount=amount, kind=kind, reference=reference,
                           idempotency_key=key, balance_after=new_balance)
    db.add(tx)
    try:
        db.flush()
    except IntegrityError:
        db.rollback()
        prior = _existing(db, key)
        if prior is None:
            raise
        return prior
    user.credit_balance = new_balance
    return tx


def grant(db: Session, user: User, amount: int, kind: str, key: str,
          reference: str | None = None) -> CreditTransaction:
    if amount < 0:
        raise ValueError("grant amount must be positive")
    return _apply(db, user, amount, kind, key, reference)


def spend(db: Session, user: User, amount: int, key: str,
          reference: str | None = None) -> CreditTransaction:
    if amount <= 0:
        raise ValueError("spend amount must be positive")
    return _apply(db, user, -amount, "generation", key, reference)


def refund(db: Session, user: User, amount: int, key: str,
           reference: str | None = None) -> CreditTransaction:
    return _apply(db, user, amount, "refund", key, reference)


def claim_daily_reward(db: Session, user: User, amount: int) -> CreditTransaction:
    now = datetime.now(UTC)
    if user.last_daily_reward_at and now - user.last_daily_reward_at < timedelta(hours=20):
        raise HTTPException(status.HTTP_409_CONFLICT, "daily reward already claimed")
    tx = grant(db, user, amount, "daily_reward", f"daily:{user.id}:{now.date().isoformat()}")
    user.last_daily_reward_at = now
    return tx
