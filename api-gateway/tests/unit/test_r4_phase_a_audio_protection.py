"""Phase A.1-A.3 R4 tests for audio encryption, retention cleanup, and extension validation."""

from __future__ import annotations

import os
import time

import pytest
from cryptography.fernet import Fernet
from pydantic import ValidationError

from app.core.audio_crypto import (
    EncryptedAudioSpool,
    decrypt_audio_bytes,
    encrypt_audio_bytes,
    private_temp_audio_file,
)
from app.core.config import Settings, settings
from app.core.errors import UnsupportedAudioFormatException
from app.services.audio_service import AudioService


def test_encrypt_decrypt_roundtrip_and_ciphertext_differs(monkeypatch):
    key = Fernet.generate_key().decode("utf-8")
    monkeypatch.setattr(settings, "audio_encryption_key", key)
    plaintext = b"RIFF-sensitive-voice-audio-payload" * 10

    ciphertext = encrypt_audio_bytes(plaintext)
    assert ciphertext != plaintext
    assert plaintext not in ciphertext
    assert decrypt_audio_bytes(ciphertext) == plaintext


def test_missing_encryption_key_fails_closed_in_production():
    with pytest.raises(ValidationError):
        Settings(
            environment="production",
            api_key="prod-strong-random-key-12345",
            audio_encryption_key="",
        )


def test_production_accepts_valid_encryption_key():
    key = Fernet.generate_key().decode("utf-8")
    s = Settings(
        environment="production",
        api_key="prod-strong-random-key-12345",
        audio_encryption_key=key,
    )
    assert s.audio_encryption_key == key


def test_encrypted_audio_spool_encrypts_when_spilled_to_disk_and_cleans_up(monkeypatch):
    key = Fernet.generate_key().decode("utf-8")
    monkeypatch.setattr(settings, "audio_encryption_key", key)
    spool = EncryptedAudioSpool(max_memory_bytes=16)
    chunk1 = b"SECRET_AUDIO_PART_ONE_"
    chunk2 = b"SECRET_AUDIO_PART_TWO_"

    spool.write(chunk1)
    spool.write(chunk2)
    disk_path = spool._disk_path
    disk_dir = spool._disk_dir
    assert disk_path is not None and os.path.exists(disk_path)

    with open(disk_path, "rb") as f:
        on_disk = f.read()
    assert b"SECRET_AUDIO_PART_ONE_" not in on_disk
    assert b"SECRET_AUDIO_PART_TWO_" not in on_disk
    assert spool.read_all() == chunk1 + chunk2

    spool.close()
    assert not os.path.exists(disk_path)
    assert not os.path.exists(disk_dir)


def test_private_temp_audio_file_cleaned_up_on_failure():
    captured_path = None
    with pytest.raises(RuntimeError, match="decoder boom"):
        with private_temp_audio_file(b"raw-audio", suffix=".media") as path:
            captured_path = path
            assert os.path.exists(path)
            raise RuntimeError("decoder boom")

    assert captured_path is not None
    assert not os.path.exists(captured_path)
    assert not os.path.exists(os.path.dirname(captured_path))


def test_store_audio_temporarily_encrypts_and_normalizes_uppercase_ext(tmp_path, monkeypatch):
    key = Fernet.generate_key().decode("utf-8")
    monkeypatch.setattr(settings, "audio_encryption_key", key)
    svc = AudioService(storage_dir=str(tmp_path / "audio"))
    raw = b"confidential-audio-bytes"

    path = svc.store_audio_temporarily(raw, filename="CALL_RECORDING.WAV")
    assert path.endswith(".wav.enc")
    with open(path, "rb") as f:
        stored = f.read()
    assert stored != raw
    assert raw not in stored
    assert svc.read_temporary_audio(path) == raw


@pytest.mark.parametrize(
    "bad_name",
    [
        "../../evil.wav",
        "../secret.wav",
        "subdir/audio.wav",
        "subdir\\audio.wav",
        "malware.exe",
        "shell.php",
        "script.sh",
    ],
)
def test_store_audio_temporarily_rejects_traversal_and_unsupported_ext(tmp_path, bad_name: str):
    svc = AudioService(storage_dir=str(tmp_path / "audio"))
    with pytest.raises(UnsupportedAudioFormatException):
        svc.store_audio_temporarily(b"data", filename=bad_name)


def test_cleanup_expired_audio_preserves_fresh_and_unrelated_files(tmp_path):
    storage = tmp_path / "audio"
    storage.mkdir()
    expired = storage / "old.wav.enc"
    fresh = storage / "new.wav.enc"
    unrelated = storage / "notes.txt"

    expired.write_bytes(b"old")
    fresh.write_bytes(b"new")
    unrelated.write_bytes(b"keep")

    old_time = time.time() - 7200
    os.utime(expired, (old_time, old_time))
    os.utime(unrelated, (old_time, old_time))

    svc = AudioService(storage_dir=str(storage))
    removed = svc.cleanup_expired_audio(max_age_seconds=3600)
    assert removed == 1
    assert not expired.exists()
    assert fresh.exists()
    assert unrelated.exists()


def test_cleanup_expired_audio_handles_missing_directory(tmp_path):
    svc = AudioService(storage_dir=str(tmp_path / "does-not-exist"))
    assert svc.cleanup_expired_audio(max_age_seconds=60) == 0
