"""Centralized multi-format audio decoding and canonicalization service."""

from dataclasses import dataclass
import io
import json
import logging
import os
import shutil
import subprocess
import tempfile
from typing import Optional

from app.core.config import settings
from app.services.audio_window_buffer import encode_pcm_s16le_to_wav

logger = logging.getLogger("audio_decoder")

CANONICAL_SAMPLE_RATE = 16000
CANONICAL_CHANNELS = 1
CANONICAL_FORMAT = "pcm_s16le"

ENCODED_CONTAINER_FORMATS = {
    "wav", "wave", "mp3", "m4a", "aac", "flac", "ogg", "opus", "oga",
    "aiff", "aif", "aifc", "wma", "amr", "3gp", "caf", "au", "ac3",
    "eac3", "dts", "mp2", "webm", "mka", "matroska", "mov,mp4,m4a,3gp,3g2,mj2",
}

RAW_PCM_FORMATS = {
    "pcm_s16le": "s16le",
    "pcm_s24le": "s24le",
    "pcm_s32le": "s32le",
    "pcm_u8": "u8",
    "pcm_f32le": "f32le",
    "pcm_f64le": "f64le",
    "pcm_mulaw": "mulaw",
    "pcm_alaw": "alaw",
}


class AudioDecodeError(ValueError):
    """Structured error raised when audio probing, validation, or decoding fails."""

    def __init__(self, code: str, message: str, status_code: int = 400):
        super().__init__(message)
        self.code = code
        self.message = message
        self.status_code = status_code


@dataclass(frozen=True)
class DecodedAudio:
    """Canonicalized audio payload and metadata."""

    pcm_s16le: bytes
    wav_bytes: bytes
    canonical_sample_rate: int
    canonical_channels: int
    original_format: str
    original_codec: str
    original_sample_rate: int
    original_channels: int
    original_duration_seconds: float
    canonical_duration_seconds: float


def ffmpeg_available() -> bool:
    return bool(shutil.which("ffmpeg") and shutil.which("ffprobe"))


class AudioDecoder:
    """Decodes diverse container/codec/raw-PCM audio into canonical 16kHz mono pcm_s16le."""

    def __init__(
        self,
        max_input_bytes: Optional[int] = None,
        max_duration_seconds: Optional[float] = None,
        timeout_seconds: float = 15.0,
    ) -> None:
        self._max_input_bytes = max_input_bytes
        self._max_duration_seconds = max_duration_seconds
        self.timeout_seconds = timeout_seconds

    @property
    def max_input_bytes(self) -> int:
        return self._max_input_bytes if self._max_input_bytes is not None else settings.max_audio_bytes

    @property
    def max_duration_seconds(self) -> float:
        return (
            self._max_duration_seconds
            if self._max_duration_seconds is not None
            else settings.max_audio_duration_seconds
        )

    def decode_to_canonical(
        self,
        data: bytes,
        declared_format: Optional[str] = None,
        sample_rate: Optional[int] = None,
        channels: Optional[int] = None,
    ) -> DecodedAudio:
        """Validate, probe, and decode audio bytes to canonical 16kHz mono pcm_s16le."""
        if not data:
            raise AudioDecodeError("EMPTY_AUDIO", "Audio payload is empty (0 bytes).", 400)
        if len(data) > self.max_input_bytes:
            raise AudioDecodeError(
                "PAYLOAD_TOO_LARGE",
                f"Audio payload ({len(data)} bytes) exceeds limit ({self.max_input_bytes} bytes).",
                413,
            )

        fmt_hint = (declared_format or "").strip().lower()
        if fmt_hint in RAW_PCM_FORMATS:
            if not sample_rate or not channels:
                raise AudioDecodeError(
                    "MISSING_PCM_METADATA",
                    "Raw PCM format requires explicit sample_rate and channels.",
                    400,
                )
            return self._decode_raw_pcm(data, fmt_hint, int(sample_rate), int(channels))

        if ffmpeg_available():
            return self._decode_with_ffmpeg(data)
        return self._decode_with_soundfile(data)

    def _decode_raw_pcm(self, data: bytes, fmt: str, sample_rate: int, channels: int) -> DecodedAudio:
        if sample_rate <= 0 or channels not in (1, 2, 4, 6, 8):
            raise AudioDecodeError("INVALID_PCM_METADATA", "Invalid sample_rate or channels for raw PCM.", 400)

        if fmt == "pcm_s16le" and sample_rate == CANONICAL_SAMPLE_RATE and channels == CANONICAL_CHANNELS:
            dur = round(len(data) / (CANONICAL_SAMPLE_RATE * 2), 6)
            if dur > self.max_duration_seconds:
                raise AudioDecodeError("DURATION_EXCEEDED", f"Audio duration {dur}s exceeds {self.max_duration_seconds}s.", 400)
            return DecodedAudio(
                pcm_s16le=data,
                wav_bytes=encode_pcm_s16le_to_wav(data, CANONICAL_SAMPLE_RATE, CANONICAL_CHANNELS),
                canonical_sample_rate=CANONICAL_SAMPLE_RATE,
                canonical_channels=CANONICAL_CHANNELS,
                original_format=fmt,
                original_codec=fmt,
                original_sample_rate=sample_rate,
                original_channels=channels,
                original_duration_seconds=dur,
                canonical_duration_seconds=dur,
            )

        if not ffmpeg_available():
            raise AudioDecodeError(
                "DECODER_UNAVAILABLE",
                f"FFmpeg is required to convert raw {fmt} ({sample_rate}Hz, {channels}ch) to canonical format.",
                415,
            )

        ffmpeg_fmt = RAW_PCM_FORMATS[fmt]
        tmp_in = None
        try:
            with tempfile.NamedTemporaryFile(delete=False, suffix=".raw") as f:
                f.write(data)
                tmp_in = f.name
            cmd = [
                "ffmpeg", "-y", "-hide_banner", "-loglevel", "error",
                "-f", ffmpeg_fmt, "-ar", str(sample_rate), "-ac", str(channels),
                "-i", tmp_in,
                "-ac", str(CANONICAL_CHANNELS), "-ar", str(CANONICAL_SAMPLE_RATE),
                "-f", "s16le", "-acodec", "pcm_s16le", "pipe:1",
            ]
            proc = subprocess.run(cmd, capture_output=True, timeout=self.timeout_seconds, check=False)
            if proc.returncode != 0 or not proc.stdout:
                raise AudioDecodeError("CORRUPTED_AUDIO", "Failed to decode raw PCM audio.", 400)
            pcm = proc.stdout
            dur = round(len(pcm) / (CANONICAL_SAMPLE_RATE * 2), 6)
            if dur > self.max_duration_seconds:
                raise AudioDecodeError("DURATION_EXCEEDED", f"Audio duration {dur}s exceeds {self.max_duration_seconds}s.", 400)
            return DecodedAudio(
                pcm_s16le=pcm,
                wav_bytes=encode_pcm_s16le_to_wav(pcm, CANONICAL_SAMPLE_RATE, CANONICAL_CHANNELS),
                canonical_sample_rate=CANONICAL_SAMPLE_RATE,
                canonical_channels=CANONICAL_CHANNELS,
                original_format=fmt,
                original_codec=fmt,
                original_sample_rate=sample_rate,
                original_channels=channels,
                original_duration_seconds=dur,
                canonical_duration_seconds=dur,
            )
        except subprocess.TimeoutExpired:
            raise AudioDecodeError("DECODER_TIMEOUT", "Audio decoder timed out.", 408)
        finally:
            if tmp_in and os.path.exists(tmp_in):
                os.remove(tmp_in)

    def _decode_with_ffmpeg(self, data: bytes) -> DecodedAudio:
        tmp_in = None
        try:
            with tempfile.NamedTemporaryFile(delete=False, suffix=".media") as f:
                f.write(data)
                tmp_in = f.name

            probe_cmd = [
                "ffprobe", "-v", "error", "-print_format", "json",
                "-show_format", "-show_streams", "-select_streams", "a:0", tmp_in,
            ]
            probe = subprocess.run(probe_cmd, capture_output=True, timeout=self.timeout_seconds, check=False)
            if probe.returncode != 0:
                raise AudioDecodeError("CORRUPTED_AUDIO", "Invalid or corrupted audio container.", 400)

            info = json.loads(probe.stdout.decode("utf-8", errors="replace"))
            streams = info.get("streams") or []
            if not streams:
                raise AudioDecodeError("NO_AUDIO_STREAM", "No audio stream found in media file.", 400)

            stream = streams[0]
            fmt_name = (info.get("format") or {}).get("format_name", "unknown")
            codec_name = stream.get("codec_name", "unknown")
            orig_sr = int(stream.get("sample_rate") or CANONICAL_SAMPLE_RATE)
            orig_ch = int(stream.get("channels") or CANONICAL_CHANNELS)
            orig_dur = float((info.get("format") or {}).get("duration") or stream.get("duration") or 0.0)

            if orig_dur > self.max_duration_seconds:
                raise AudioDecodeError(
                    "DURATION_EXCEEDED",
                    f"Audio duration {orig_dur:.2f}s exceeds limit {self.max_duration_seconds}s.",
                    400,
                )

            decode_cmd = [
                "ffmpeg", "-y", "-hide_banner", "-loglevel", "error",
                "-i", tmp_in,
                "-vn", "-ac", str(CANONICAL_CHANNELS), "-ar", str(CANONICAL_SAMPLE_RATE),
                "-f", "s16le", "-acodec", "pcm_s16le", "pipe:1",
            ]
            dec = subprocess.run(decode_cmd, capture_output=True, timeout=self.timeout_seconds, check=False)
            if dec.returncode != 0 or not dec.stdout:
                raise AudioDecodeError("CORRUPTED_AUDIO", "Failed to decode audio stream.", 400)

            pcm = dec.stdout
            canonical_dur = round(len(pcm) / (CANONICAL_SAMPLE_RATE * 2), 6)
            if canonical_dur > self.max_duration_seconds:
                raise AudioDecodeError(
                    "DURATION_EXCEEDED",
                    f"Decoded audio duration {canonical_dur:.2f}s exceeds limit {self.max_duration_seconds}s.",
                    400,
                )

            return DecodedAudio(
                pcm_s16le=pcm,
                wav_bytes=encode_pcm_s16le_to_wav(pcm, CANONICAL_SAMPLE_RATE, CANONICAL_CHANNELS),
                canonical_sample_rate=CANONICAL_SAMPLE_RATE,
                canonical_channels=CANONICAL_CHANNELS,
                original_format=fmt_name,
                original_codec=codec_name,
                original_sample_rate=orig_sr,
                original_channels=orig_ch,
                original_duration_seconds=round(orig_dur or canonical_dur, 6),
                canonical_duration_seconds=canonical_dur,
            )
        except subprocess.TimeoutExpired:
            raise AudioDecodeError("DECODER_TIMEOUT", "Audio decoder timed out.", 408)
        finally:
            if tmp_in and os.path.exists(tmp_in):
                os.remove(tmp_in)

    def _decode_with_soundfile(self, data: bytes) -> DecodedAudio:
        try:
            import numpy as np
            import soundfile as sf

            with io.BytesIO(data) as bio:
                audio, sr = sf.read(bio, dtype="float32", always_2d=True)
            if audio.size == 0:
                raise AudioDecodeError("CORRUPTED_AUDIO", "Decoded audio has 0 samples.", 400)

            orig_ch = audio.shape[1]
            orig_dur = round(audio.shape[0] / sr, 6)
            if orig_dur > self.max_duration_seconds:
                raise AudioDecodeError("DURATION_EXCEEDED", f"Audio duration {orig_dur}s exceeds {self.max_duration_seconds}s.", 400)

            mono = audio.mean(axis=1)
            if sr != CANONICAL_SAMPLE_RATE:
                # Linear interpolation fallback when FFmpeg is unavailable
                x_old = np.linspace(0.0, 1.0, len(mono), endpoint=False)
                new_len = int(round(len(mono) * CANONICAL_SAMPLE_RATE / sr))
                x_new = np.linspace(0.0, 1.0, new_len, endpoint=False)
                mono = np.interp(x_new, x_old, mono)

            pcm_int16 = np.clip(mono * 32767.0, -32768, 32767).astype("<i2").tobytes()
            canonical_dur = round(len(pcm_int16) / (CANONICAL_SAMPLE_RATE * 2), 6)

            return DecodedAudio(
                pcm_s16le=pcm_int16,
                wav_bytes=encode_pcm_s16le_to_wav(pcm_int16, CANONICAL_SAMPLE_RATE, CANONICAL_CHANNELS),
                canonical_sample_rate=CANONICAL_SAMPLE_RATE,
                canonical_channels=CANONICAL_CHANNELS,
                original_format="soundfile",
                original_codec="pcm",
                original_sample_rate=sr,
                original_channels=orig_ch,
                original_duration_seconds=orig_dur,
                canonical_duration_seconds=canonical_dur,
            )
        except AudioDecodeError:
            raise
        except Exception as exc:
            raise AudioDecodeError("UNSUPPORTED_OR_CORRUPTED", f"Unable to decode audio: {exc}", 415)


audio_decoder = AudioDecoder()
