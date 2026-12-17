"""Media storage: local filesystem (dev) or S3-compatible bucket, with signed URLs."""
from __future__ import annotations

import hashlib
import hmac
import shutil
import time
from pathlib import Path
from urllib.parse import quote

from app.config import get_settings


class Storage:
    def put_file(self, key: str, path: str | Path, content_type: str) -> None: ...
    def get_to_file(self, key: str, dest: str | Path) -> Path: ...
    def delete(self, key: str) -> None: ...
    def exists(self, key: str) -> bool: ...
    def signed_url(self, key: str, ttl: int | None = None) -> str: ...


def _safe_key(key: str) -> str:
    if ".." in key.split("/") or key.startswith("/"):
        raise ValueError("invalid storage key")
    return key


def sign(key: str, expires: int) -> str:
    secret = get_settings().media_signing_secret.encode()
    return hmac.new(secret, f"{key}:{expires}".encode(), hashlib.sha256).hexdigest()


def verify_signature(key: str, expires: int, sig: str) -> bool:
    if expires < int(time.time()):
        return False
    return hmac.compare_digest(sign(key, expires), sig)


class LocalStorage(Storage):
    def __init__(self, root: str):
        self.root = Path(root).resolve()
        self.root.mkdir(parents=True, exist_ok=True)

    def path(self, key: str) -> Path:
        p = (self.root / _safe_key(key)).resolve()
        if self.root not in p.parents:
            raise ValueError("invalid storage key")
        return p

    def put_file(self, key: str, path: str | Path, content_type: str) -> None:
        dest = self.path(key)
        dest.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(path, dest)

    def get_to_file(self, key: str, dest: str | Path) -> Path:
        dest = Path(dest)
        dest.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(self.path(key), dest)
        return dest

    def delete(self, key: str) -> None:
        p = self.path(key)
        if p.exists():
            p.unlink()

    def exists(self, key: str) -> bool:
        return self.path(key).exists()

    def signed_url(self, key: str, ttl: int | None = None) -> str:
        s = get_settings()
        expires = int(time.time()) + (ttl or s.signed_url_ttl_seconds)
        return (f"{s.api_base_url}/api/v1/media/{quote(key)}"
                f"?expires={expires}&sig={sign(key, expires)}")


class S3Storage(Storage):
    def __init__(self):
        import boto3

        s = get_settings()
        self.bucket = s.s3_bucket
        self.client = boto3.client(
            "s3", region_name=s.s3_region or None, endpoint_url=s.s3_endpoint_url or None,
            aws_access_key_id=s.s3_access_key_id or None,
            aws_secret_access_key=s.s3_secret_access_key or None,
        )

    def put_file(self, key: str, path: str | Path, content_type: str) -> None:
        self.client.upload_file(str(path), self.bucket, _safe_key(key),
                                ExtraArgs={"ContentType": content_type})

    def get_to_file(self, key: str, dest: str | Path) -> Path:
        dest = Path(dest)
        dest.parent.mkdir(parents=True, exist_ok=True)
        self.client.download_file(self.bucket, _safe_key(key), str(dest))
        return dest

    def delete(self, key: str) -> None:
        self.client.delete_object(Bucket=self.bucket, Key=_safe_key(key))

    def exists(self, key: str) -> bool:
        try:
            self.client.head_object(Bucket=self.bucket, Key=_safe_key(key))
            return True
        except Exception:  # noqa: BLE001
            return False

    def signed_url(self, key: str, ttl: int | None = None) -> str:
        return self.client.generate_presigned_url(
            "get_object", Params={"Bucket": self.bucket, "Key": _safe_key(key)},
            ExpiresIn=ttl or get_settings().signed_url_ttl_seconds,
        )


_storage: Storage | None = None


def get_storage() -> Storage:
    global _storage
    if _storage is None:
        s = get_settings()
        _storage = S3Storage() if s.storage_backend == "s3" else LocalStorage(s.local_storage_dir)
    return _storage


def reset_storage() -> None:
    global _storage
    _storage = None


def url_or_none(key: str | None) -> str | None:
    return get_storage().signed_url(key) if key else None
