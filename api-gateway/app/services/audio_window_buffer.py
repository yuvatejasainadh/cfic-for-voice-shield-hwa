"""Reusable audio buffering and 5-second window segmentation engine."""

from dataclasses import dataclass
import io
import wave
from typing import List


SUPPORTED_AUDIO_FORMATS = {"pcm_s16le"}
SUPPORTED_SAMPLE_RATES = {8000, 16000, 22050, 24000, 32000, 44100, 48000}
SUPPORTED_CHANNELS = {1, 2}


class AudioBufferError(ValueError):
    """Base error for audio window buffer validation and limits."""

    def __init__(self, code: str, message: str):
        super().__init__(message)
        self.code = code
        self.message = message


@dataclass(frozen=True)
class AudioWindow:
    """Represents a segmented audio window ready for inference."""

    window_index: int
    start_seconds: float
    end_seconds: float
    valid_duration_seconds: float
    padded_duration_seconds: float
    is_partial: bool
    pcm_bytes: bytes
    wav_bytes: bytes


def encode_pcm_s16le_to_wav(pcm_bytes: bytes, sample_rate: int, channels: int) -> bytes:
    """Wrap raw PCM signed 16-bit little-endian bytes in a standard WAV container."""
    buf = io.BytesIO()
    with wave.open(buf, "wb") as wf:
        wf.setnchannels(channels)
        wf.setsampwidth(2)  # 16-bit = 2 bytes
        wf.setframerate(sample_rate)
        wf.writeframes(pcm_bytes)
    return buf.getvalue()


class AudioWindowBuffer:
    """Per-session audio buffer that segments arbitrary binary frames into exact N-second windows."""

    def __init__(
        self,
        sample_rate: int = 16000,
        channels: int = 1,
        audio_format: str = "pcm_s16le",
        window_duration_seconds: float = 5.0,
        max_buffer_bytes: int = 10 * 1024 * 1024,
        max_audio_duration_seconds: float = 300.0,
        pad_partial_window: bool = False,
    ):
        if audio_format not in SUPPORTED_AUDIO_FORMATS:
            raise AudioBufferError(
                "UNSUPPORTED_AUDIO_FORMAT",
                f"Unsupported audio_format '{audio_format}'. Supported: {sorted(SUPPORTED_AUDIO_FORMATS)}",
            )
        if sample_rate not in SUPPORTED_SAMPLE_RATES:
            raise AudioBufferError(
                "INVALID_SAMPLE_RATE",
                f"Unsupported sample_rate {sample_rate}. Supported: {sorted(SUPPORTED_SAMPLE_RATES)}",
            )
        if channels not in SUPPORTED_CHANNELS:
            raise AudioBufferError(
                "INVALID_CHANNELS",
                f"Unsupported channels {channels}. Supported: {sorted(SUPPORTED_CHANNELS)}",
            )
        if window_duration_seconds <= 0:
            raise AudioBufferError("INVALID_WINDOW_DURATION", "window_duration_seconds must be > 0")

        self.sample_rate = sample_rate
        self.channels = channels
        self.audio_format = audio_format
        self.window_duration_seconds = float(window_duration_seconds)
        self.bytes_per_sample_frame = self.channels * 2  # pcm_s16le: 2 bytes per sample per channel
        self.bytes_per_second = self.sample_rate * self.bytes_per_sample_frame
        self.window_bytes = int(round(self.bytes_per_second * self.window_duration_seconds))
        self.max_buffer_bytes = max_buffer_bytes
        self.max_audio_duration_seconds = max_audio_duration_seconds
        self.max_total_bytes = int(round(self.bytes_per_second * self.max_audio_duration_seconds))
        self.pad_partial_window = pad_partial_window

        self._buffer = bytearray()
        self._total_received_bytes = 0
        self._total_emitted_bytes = 0
        self._window_index = 0

    @property
    def buffered_bytes(self) -> int:
        return len(self._buffer)

    @property
    def total_received_bytes(self) -> int:
        return self._total_received_bytes

    @property
    def total_received_duration_seconds(self) -> float:
        return round(self._total_received_bytes / self.bytes_per_second, 6)

    @property
    def window_index(self) -> int:
        return self._window_index

    def append(self, chunk: bytes) -> List[AudioWindow]:
        """Append an arbitrary-sized binary PCM chunk and extract all complete windows."""
        if not chunk:
            return []

        if self._total_received_bytes + len(chunk) > self.max_total_bytes:
            raise AudioBufferError(
                "MAX_DURATION_EXCEEDED",
                f"Stream exceeds maximum allowed duration of {self.max_audio_duration_seconds}s.",
            )

        if len(self._buffer) + len(chunk) > self.max_buffer_bytes:
            raise AudioBufferError(
                "BUFFER_LIMIT_EXCEEDED",
                f"Audio buffer limit ({self.max_buffer_bytes} bytes) exceeded.",
            )

        self._buffer.extend(chunk)
        self._total_received_bytes += len(chunk)

        windows: List[AudioWindow] = []
        while len(self._buffer) >= self.window_bytes:
            raw_window = bytes(self._buffer[: self.window_bytes])
            del self._buffer[: self.window_bytes]

            start_s = round(self._total_emitted_bytes / self.bytes_per_second, 6)
            self._total_emitted_bytes += self.window_bytes
            end_s = round(self._total_emitted_bytes / self.bytes_per_second, 6)
            valid_dur = round(end_s - start_s, 6)

            wav_bytes = encode_pcm_s16le_to_wav(raw_window, self.sample_rate, self.channels)
            windows.append(
                AudioWindow(
                    window_index=self._window_index,
                    start_seconds=start_s,
                    end_seconds=end_s,
                    valid_duration_seconds=valid_dur,
                    padded_duration_seconds=valid_dur,
                    is_partial=False,
                    pcm_bytes=raw_window,
                    wav_bytes=wav_bytes,
                )
            )
            self._window_index += 1

        return windows

    def flush(self) -> AudioWindow | None:
        """Flush any remaining incomplete audio (< window_duration) as a partial window."""
        if not self._buffer:
            return None

        # Align to sample frame boundary if needed
        rem_len = len(self._buffer)
        aligned_len = rem_len - (rem_len % self.bytes_per_sample_frame)
        if aligned_len <= 0:
            self._buffer.clear()
            return None

        raw_pcm = bytes(self._buffer[:aligned_len])
        self._buffer.clear()

        start_s = round(self._total_emitted_bytes / self.bytes_per_second, 6)
        self._total_emitted_bytes += aligned_len
        end_s = round(self._total_emitted_bytes / self.bytes_per_second, 6)
        valid_dur = round(end_s - start_s, 6)

        if self.pad_partial_window and aligned_len < self.window_bytes:
            padded_pcm = raw_pcm + b"\x00" * (self.window_bytes - aligned_len)
            padded_dur = self.window_duration_seconds
        else:
            padded_pcm = raw_pcm
            padded_dur = valid_dur

        wav_bytes = encode_pcm_s16le_to_wav(padded_pcm, self.sample_rate, self.channels)
        window = AudioWindow(
            window_index=self._window_index,
            start_seconds=start_s,
            end_seconds=end_s,
            valid_duration_seconds=valid_dur,
            padded_duration_seconds=padded_dur,
            is_partial=True,
            pcm_bytes=padded_pcm,
            wav_bytes=wav_bytes,
        )
        self._window_index += 1
        return window

    def clear(self) -> None:
        """Release buffered audio memory."""
        self._buffer.clear()
