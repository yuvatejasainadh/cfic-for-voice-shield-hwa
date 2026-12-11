"""Unit tests for centralized AudioDecoder."""

import io
import struct
import numpy as np
import pytest
import soundfile as sf

from app.services.audio_decoder import AudioDecodeError, AudioDecoder


def _make_wav(duration_s: float = 1.0, sr: int = 44100, channels: int = 2) -> bytes:
    n = int(duration_s * sr)
    data = np.zeros((n, channels), dtype=np.float32)
    buf = io.BytesIO()
    sf.write(buf, data, sr, format="WAV", subtype="PCM_16")
    return buf.getvalue()


def test_decode_stereo_44100_wav_to_canonical():
    decoder = AudioDecoder()
    wav = _make_wav(1.0, sr=44100, channels=2)
    res = decoder.decode_to_canonical(wav)
    assert res.canonical_sample_rate == 16000
    assert res.canonical_channels == 1
    assert res.canonical_duration_seconds == pytest.approx(1.0, abs=0.02)
    assert len(res.pcm_s16le) == 16000 * 2


def test_decode_raw_pcm_s16le_passthrough():
    decoder = AudioDecoder()
    pcm = struct.pack("<16000h", *([100] * 16000))
    res = decoder.decode_to_canonical(pcm, declared_format="pcm_s16le", sample_rate=16000, channels=1)
    assert res.pcm_s16le == pcm
    assert res.canonical_duration_seconds == pytest.approx(1.0, abs=1e-4)


def test_decode_raw_pcm_missing_metadata():
    decoder = AudioDecoder()
    with pytest.raises(AudioDecodeError) as exc:
        decoder.decode_to_canonical(b"\x00" * 100, declared_format="pcm_s16le")
    assert exc.value.code == "MISSING_PCM_METADATA"


def test_decode_empty_and_corrupted():
    decoder = AudioDecoder()
    with pytest.raises(AudioDecodeError) as exc:
        decoder.decode_to_canonical(b"")
    assert exc.value.code == "EMPTY_AUDIO"

    with pytest.raises(AudioDecodeError):
        decoder.decode_to_canonical(b"not-valid-audio-bytes")


def test_decode_size_and_duration_limits():
    decoder = AudioDecoder(max_input_bytes=100)
    with pytest.raises(AudioDecodeError) as exc:
        decoder.decode_to_canonical(b"\x00" * 101)
    assert exc.value.code == "PAYLOAD_TOO_LARGE"
