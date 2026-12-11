"""Unit tests for AudioWindowBuffer."""

import struct
import pytest
from app.services.audio_window_buffer import AudioBufferError, AudioWindowBuffer


def _make_pcm(duration_s: float, sample_rate: int = 16000, channels: int = 1) -> bytes:
    """Generate deterministic PCM s16le bytes where each sample encodes its index."""
    total_frames = int(round(duration_s * sample_rate))
    samples = []
    for i in range(total_frames * channels):
        samples.append((i % 32000) - 16000)
    return struct.pack(f"<{len(samples)}h", *samples)


@pytest.mark.parametrize(
    "duration_s,expected_complete,expected_partial,expected_last_dur",
    [
        (2.0, 0, True, 2.0),
        (5.0, 1, False, 5.0),
        (7.0, 1, True, 2.0),
        (10.0, 2, False, 5.0),
        (17.0, 3, True, 2.0),
        (30.0, 6, False, 5.0),
    ],
)
def test_standard_durations(duration_s, expected_complete, expected_partial, expected_last_dur):
    buf = AudioWindowBuffer(sample_rate=16000, channels=1, audio_format="pcm_s16le", window_duration_seconds=5.0)
    pcm = _make_pcm(duration_s)
    windows = buf.append(pcm)
    assert len(windows) == expected_complete

    tail = buf.flush()
    if expected_partial:
        assert tail is not None
        assert tail.is_partial is True
        assert tail.valid_duration_seconds == pytest.approx(expected_last_dur, abs=1e-4)
        windows.append(tail)
    else:
        assert tail is None

    # Verify timestamps and sample continuity
    reconstructed = b"".join(w.pcm_bytes for w in windows)
    assert reconstructed == pcm
    for idx, w in enumerate(windows):
        assert w.window_index == idx
        assert w.start_seconds == pytest.approx(idx * 5.0, abs=1e-4)


def test_arbitrary_and_irregular_frame_sizes():
    buf = AudioWindowBuffer(sample_rate=16000, channels=1)
    pcm = _make_pcm(12.3)
    # Split into irregular odd-sized chunks (e.g. 333, 1021, 7777 bytes)
    sizes = [333, 1021, 7777, 15, 64000, 12345]
    offset = 0
    i = 0
    windows = []
    while offset < len(pcm):
        step = sizes[i % len(sizes)]
        windows.extend(buf.append(pcm[offset : offset + step]))
        offset += step
        i += 1
    tail = buf.flush()
    if tail:
        windows.append(tail)

    assert len(windows) == 3  # 5s + 5s + 2.3s
    assert b"".join(w.pcm_bytes for w in windows) == pcm
    assert windows[0].start_seconds == 0.0 and windows[0].end_seconds == 5.0
    assert windows[1].start_seconds == 5.0 and windows[1].end_seconds == 10.0
    assert windows[2].start_seconds == 10.0 and windows[2].end_seconds == pytest.approx(12.3, abs=1e-4)


def test_single_frame_multiple_windows():
    buf = AudioWindowBuffer(sample_rate=16000, channels=1)
    pcm = _make_pcm(15.0)
    windows = buf.append(pcm)
    assert len(windows) == 3
    assert buf.flush() is None
    assert b"".join(w.pcm_bytes for w in windows) == pcm


def test_empty_input():
    buf = AudioWindowBuffer(sample_rate=16000, channels=1)
    assert buf.append(b"") == []
    assert buf.flush() is None
    assert buf.total_received_duration_seconds == 0.0


def test_invalid_format_and_sample_rate():
    with pytest.raises(AudioBufferError) as exc:
        AudioWindowBuffer(audio_format="mp3")
    assert exc.value.code == "UNSUPPORTED_AUDIO_FORMAT"

    with pytest.raises(AudioBufferError) as exc2:
        AudioWindowBuffer(sample_rate=12345)
    assert exc2.value.code == "INVALID_SAMPLE_RATE"

    with pytest.raises(AudioBufferError) as exc3:
        AudioWindowBuffer(channels=6)
    assert exc3.value.code == "INVALID_CHANNELS"


def test_buffer_and_duration_limits():
    buf = AudioWindowBuffer(sample_rate=16000, channels=1, max_buffer_bytes=1000)
    with pytest.raises(AudioBufferError) as exc:
        buf.append(b"\x00" * 1001)
    assert exc.value.code == "BUFFER_LIMIT_EXCEEDED"

    buf2 = AudioWindowBuffer(sample_rate=16000, channels=1, max_audio_duration_seconds=5.0)
    buf2.append(_make_pcm(5.0))
    with pytest.raises(AudioBufferError) as exc2:
        buf2.append(b"\x00\x00")
    assert exc2.value.code == "MAX_DURATION_EXCEEDED"


def test_partial_window_padding():
    buf = AudioWindowBuffer(sample_rate=16000, channels=1, pad_partial_window=True)
    pcm = _make_pcm(2.0)
    assert buf.append(pcm) == []
    tail = buf.flush()
    assert tail is not None
    assert tail.is_partial is True
    assert tail.valid_duration_seconds == pytest.approx(2.0, abs=1e-4)
    assert tail.padded_duration_seconds == pytest.approx(5.0, abs=1e-4)
    assert len(tail.pcm_bytes) == buf.window_bytes
    assert tail.pcm_bytes[: len(pcm)] == pcm
    assert tail.pcm_bytes[len(pcm) :] == b"\x00" * (buf.window_bytes - len(pcm))


def test_dynamic_window_bytes_stereo_48k():
    buf = AudioWindowBuffer(sample_rate=48000, channels=2, window_duration_seconds=5.0)
    assert buf.window_bytes == 48000 * 2 * 2 * 5
