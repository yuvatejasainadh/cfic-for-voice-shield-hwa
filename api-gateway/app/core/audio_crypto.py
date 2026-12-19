"""Audio encryption-at-rest and private temporary file helpers for CFIC API Gateway."""

from __future__ import annotations

import os
import shutil
import tempfile
from contextlib import contextmanager
from typing import Iterator

from cryptography.fernet import Fernet

from app.core.config import settings

_DEV_ENVIRONMENTS = frozenset({"development", "dev", "test", "testing", "local"})
_ephemeral_dev_key: bytes | None = None


def get_fernet() -> Fernet:
    """Return a Fernet instance using CFIC_AUDIO_ENCRYPTION_KEY.

    - In non-development environments, fails closed (ValueError) if unset.
    - In development/test environments, falls back to a process-local ephemeral key
      generated in memory (never hardcoded).
    """
    global _ephemeral_dev_key
    configured = (settings.audio_encryption_key or "").strip()
    if configured:
        return Fernet(configured.encode("utf-8"))

    env = settings.environment.strip().lower()
    if env not in _DEV_ENVIRONMENTS:
        raise ValueError(
            "CFIC_AUDIO_ENCRYPTION_KEY must be explicitly configured in non-development environments."
        )

    if _ephemeral_dev_key is None:
        _ephemeral_dev_key = Fernet.generate_key()
    return Fernet(_ephemeral_dev_key)


def encrypt_audio_bytes(data: bytes) -> bytes:
    """Encrypt raw audio bytes using Fernet authenticated encryption (AES-128-CBC + HMAC-SHA256)."""
    return get_fernet().encrypt(data)


def decrypt_audio_bytes(token: bytes) -> bytes:
    """Decrypt Fernet-encrypted audio bytes."""
    return get_fernet().decrypt(token)


class EncryptedAudioSpool:
    """Buffers audio chunks in memory up to max_memory_bytes, encrypting if spilled to disk."""

    def __init__(self, max_memory_bytes: int = 1024 * 1024) -> None:
        self.max_memory_bytes = max_memory_bytes
        self._mem = bytearray()
        self._disk_dir: str | None = None
        self._disk_path: str | None = None
        self._closed = False

    def write(self, chunk: bytes) -> None:
        if self._closed:
            raise ValueError("EncryptedAudioSpool is closed")
        if not chunk:
            return
        if self._disk_path is None and len(self._mem) + len(chunk) <= self.max_memory_bytes:
            self._mem.extend(chunk)
            return

        if self._disk_path is None:
            self._spill_to_encrypted_file()
        self._append_encrypted_chunk(chunk)

    def _spill_to_encrypted_file(self) -> None:
        self._disk_dir = tempfile.mkdtemp(prefix="cfic_ws_audio_")
        try:
            os.chmod(self._disk_dir, 0o700)
        except OSError:
            pass
        self._disk_path = os.path.join(self._disk_dir, "spool.enc")
        with open(self._disk_path, "wb") as f:
            pass
        try:
            os.chmod(self._disk_path, 0o600)
        except OSError:
            pass
        if self._mem:
            self._append_encrypted_chunk(bytes(self._mem))
            self._mem.clear()

    def _append_encrypted_chunk(self, chunk: bytes) -> None:
        assert self._disk_path is not None
        token = encrypt_audio_bytes(chunk)
        length_prefix = len(token).to_bytes(4, byteorder="big")
        with open(self._disk_path, "ab") as f:
            f.write(length_prefix)
            f.write(token)

    def read_all(self) -> bytes:
        if self._disk_path is None:
            return bytes(self._mem)
        out = bytearray()
        with open(self._disk_path, "rb") as f:
            while True:
                prefix = f.read(4)
                if not prefix:
                    break
                token_len = int.from_bytes(prefix, byteorder="big")
                token = f.read(token_len)
                out.extend(decrypt_audio_bytes(token))
        return bytes(out)

    def close(self) -> None:
        self._closed = True
        self._mem.clear()
        if self._disk_dir and os.path.exists(self._disk_dir):
            shutil.rmtree(self._disk_dir, ignore_errors=True)
        self._disk_dir = None
        self._disk_path = None


@contextmanager
def private_temp_audio_file(data: bytes, suffix: str = ".media") -> Iterator[str]:
    """Write plaintext audio temporarily to a private 0o700 dir / 0o600 file for ffmpeg/ffprobe.

    Guarantees removal of both file and directory on exit or error.
    """
    tmp_dir = tempfile.mkdtemp(prefix="cfic_dec_")
    try:
        try:
            os.chmod(tmp_dir, 0o700)
        except OSError:
            pass
        tmp_path = os.path.join(tmp_dir, f"input{suffix}")
        with open(tmp_path, "wb") as f:
            f.write(data)
        try:
            os.chmod(tmp_path, 0o600)
        except OSError:
            pass
        yield tmp_path
    finally:
        shutil.rmtree(tmp_dir, ignore_errors=True)
