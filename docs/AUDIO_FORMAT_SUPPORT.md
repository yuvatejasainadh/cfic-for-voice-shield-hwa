# Audio Format Support — CFIC × VoiceShield

## Canonical Audio Representation
All decoded audio is normalized to:
- **Sample Rate**: `16000` Hz
- **Channels**: `1` (mono)
- **Sample Encoding**: `pcm_s16le` (signed 16-bit little-endian)

## Verified Compatibility Matrix

| Format | REST upload | Decoding verified | WebSocket |
|---|---|---|---|
| WAV | Verified | Verified (`ffmpeg` 7.1.6 + `soundfile`) | Unsupported (raw PCM only) |
| MP3 | Verified | Verified (`ffmpeg` 7.1.6) | Unsupported (raw PCM only) |
| M4A | Verified | Verified (`ffmpeg` 7.1.6) | Unsupported (raw PCM only) |
| AAC | Verified | Verified (`ffmpeg` 7.1.6) | Unsupported (raw PCM only) |
| FLAC | Verified | Verified (`ffmpeg` 7.1.6 + `soundfile`) | Unsupported (raw PCM only) |
| OGG Vorbis | Verified | Verified (`ffmpeg` 7.1.6) | Unsupported (raw PCM only) |
| OGG Opus | Verified | Verified (`ffmpeg` 7.1.6) | Unsupported (raw PCM only) |
| WebM Opus | Verified | Verified (`ffmpeg` 7.1.6) | Unsupported (raw PCM only) |
| AIFF | Verified | Verified (`ffmpeg` 7.1.6) | Unsupported (raw PCM only) |
| CAF | Verified | Verified (`ffmpeg` 7.1.6) | Unsupported (raw PCM only) |
| AMR | Not tested | Not tested (no `libopencore_amrnb` encoder in test env) | Unsupported (raw PCM only) |
| WMA | Verified | Verified (`ffmpeg` 7.1.6) | Unsupported (raw PCM only) |

> **WebSocket Note**: `/ws/v1/analyze` currently supports **raw PCM (`pcm_s16le`) streaming only**. Compressed formats (MP3, AAC, Opus, etc.) are not chunked as raw PCM over WebSocket.

## Security & Limits
- Max input payload: `25 MiB` (`CFIC_MAX_AUDIO_BYTES`)
- Max duration: `120s` REST (`CFIC_MAX_AUDIO_DURATION_SECONDS`), `300s` WebSocket (`CFIC_WS_MAX_AUDIO_DURATION_SECONDS`)
- Decoder timeout: `15.0s`
- Subprocess execution uses argument arrays (`shell=False`) with automatic temp-file cleanup.
