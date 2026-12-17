"""Server-side purchase verification (Google Play Developer API) and AdMob rewarded-ad
server-side verification (SSV). Credits are only granted after verification, and each
purchase token / ad transaction can grant at most once."""
from __future__ import annotations

import base64
import json
import logging
import time
from typing import Any
from urllib.parse import parse_qs

import httpx
from fastapi import HTTPException, status
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.config import get_settings
from app.models import CreditTransaction, Purchase, User
from app.schemas import PurchaseVerifyRequest
from app.services import appconfig, credits

log = logging.getLogger(__name__)

DEFAULT_PACKAGES = [
    {"product_id": "credits_100", "credits": 100, "kind": "consumable"},
    {"product_id": "credits_500", "credits": 500, "kind": "consumable"},
    {"product_id": "credits_1200", "credits": 1200, "kind": "consumable"},
    {"product_id": "pro_monthly", "credits": 1000, "kind": "subscription"},
    {"product_id": "pro_yearly", "credits": 14000, "kind": "subscription"},
]
ANDROID_PUBLISHER = "https://androidpublisher.googleapis.com/androidpublisher/v3/applications"
ADMOB_KEYS_URL = "https://www.gstatic.com/admob/reward/verifier-keys.json"
_admob_keys: tuple[float, dict[str, str]] | None = None


def packages(db: Session) -> list[dict[str, Any]]:
    return appconfig.get_value(db, "credit_packages", DEFAULT_PACKAGES) or DEFAULT_PACKAGES


def _session():
    from google.auth.transport.requests import AuthorizedSession
    from google.oauth2 import service_account

    s = get_settings()
    if not s.google_play_service_account_json:
        raise HTTPException(status.HTTP_503_SERVICE_UNAVAILABLE, "Play verification not configured")
    creds = service_account.Credentials.from_service_account_file(
        s.google_play_service_account_json,
        scopes=["https://www.googleapis.com/auth/androidpublisher"])
    return AuthorizedSession(creds)


def _play_lookup(req: PurchaseVerifyRequest) -> dict[str, Any]:
    pkg = get_settings().google_play_package_name
    sess = _session()
    if req.kind == "consumable":
        url = f"{ANDROID_PUBLISHER}/{pkg}/purchases/products/{req.product_id}/tokens/" \
              f"{req.purchase_token}"
    else:
        url = f"{ANDROID_PUBLISHER}/{pkg}/purchases/subscriptionsv2/tokens/{req.purchase_token}"
    r = sess.get(url, timeout=20)
    if r.status_code != 200:
        raise HTTPException(status.HTTP_402_PAYMENT_REQUIRED, "purchase could not be verified")
    return r.json()


def verify_and_grant(db: Session, user: User, req: PurchaseVerifyRequest,
                     lookup=_play_lookup) -> CreditTransaction:
    pkg = next((p for p in packages(db) if p["product_id"] == req.product_id), None)
    if pkg is None or pkg["kind"] != req.kind:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "unknown product")
    prior = db.scalar(select(Purchase).where(Purchase.purchase_token == req.purchase_token))
    if prior is not None:
        if prior.user_id != user.id:
            raise HTTPException(status.HTTP_409_CONFLICT, "purchase belongs to another account")
        tx = db.scalar(select(CreditTransaction).where(
            CreditTransaction.idempotency_key == f"purchase:{req.purchase_token}"))
        assert tx is not None
        return tx
    data = lookup(req)
    if req.kind == "consumable":
        ok = data.get("purchaseState") == 0
        owner = data.get("obfuscatedExternalAccountId")
    else:
        ok = data.get("subscriptionState") in ("SUBSCRIPTION_STATE_ACTIVE",
                                               "SUBSCRIPTION_STATE_IN_GRACE_PERIOD")
        owner = (data.get("externalAccountIdentifiers") or {}).get("obfuscatedExternalAccountId")
    if not ok:
        raise HTTPException(status.HTTP_402_PAYMENT_REQUIRED, "purchase is not in a paid state")
    if owner and owner != user.id:
        raise HTTPException(status.HTTP_409_CONFLICT, "purchase belongs to another account")
    db.add(Purchase(user_id=user.id, product_id=req.product_id,
                    purchase_token=req.purchase_token, kind=req.kind, status="verified",
                    credits=pkg["credits"], raw=data))
    return credits.grant(db, user, pkg["credits"], "purchase", f"purchase:{req.purchase_token}",
                         reference=req.product_id)


def _keys() -> dict[str, str]:
    global _admob_keys
    if _admob_keys and time.time() - _admob_keys[0] < 86400:
        return _admob_keys[1]
    r = httpx.get(ADMOB_KEYS_URL, timeout=15)
    r.raise_for_status()
    keys = {str(k["keyId"]): k["pem"] for k in r.json()["keys"]}
    _admob_keys = (time.time(), keys)
    return keys


def verify_ssv_signature(query: str, keys: dict[str, str]) -> dict[str, str]:
    from cryptography.exceptions import InvalidSignature
    from cryptography.hazmat.primitives import hashes, serialization
    from cryptography.hazmat.primitives.asymmetric import ec

    idx = query.find("&signature=")
    if idx < 0:
        raise HTTPException(status.HTTP_400_BAD_REQUEST, "missing signature")
    message = query[:idx].encode()
    params = {k: v[0] for k, v in parse_qs(query, keep_blank_values=True).items()}
    key_pem = keys.get(params.get("key_id", ""))
    if not key_pem:
        raise HTTPException(status.HTTP_400_BAD_REQUEST, "unknown key id")
    sig_b64 = params["signature"]
    sig = base64.urlsafe_b64decode(sig_b64 + "=" * (-len(sig_b64) % 4))
    pub = serialization.load_pem_public_key(key_pem.encode())
    assert isinstance(pub, ec.EllipticCurvePublicKey)
    try:
        pub.verify(sig, message, ec.ECDSA(hashes.SHA256()))
    except InvalidSignature as exc:
        raise HTTPException(status.HTTP_403_FORBIDDEN, "invalid signature") from exc
    return params


def admob_ssv(db: Session, query: str, keys: dict[str, str] | None = None
              ) -> CreditTransaction | None:
    params = verify_ssv_signature(query, keys or _keys())
    user = db.get(User, params.get("user_id", ""))
    if user is None:
        log.warning("SSV for unknown user")
        return None
    amount = int(appconfig.get_value(db, "ad_reward_credits", 3))
    return credits.grant(db, user, amount, "ad_reward",
                         f"admob:{params['transaction_id']}", reference=json.dumps(
                             {"ad_unit": params.get("ad_unit")}))
