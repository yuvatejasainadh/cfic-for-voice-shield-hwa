# Android Real-Time API Integration

This document specifies the Android implementation details for real-time voice-clone detection, synchronized with the Voice Shield Server API contract.

## WebSocket Connection

- **Production Endpoint**: `wss://cfic-api.yuvatejasainadh.me/ws/analyze` (Unified Endpoint; authenticated via `X-API-Key`)
- **Deprecated Endpoint**: `/api/v2/realtime/ws` (Deprecated; legacy JWT route)
- **Protocol**: WSS (TLS 1.3)
- **Lifecycle**: Connection is opened on session start and closed on session end.

## Client Messages (Android -> Server)

### call_start
Sent immediately after the WebSocket connection is established.
```json
{
  "type": "call_start",
  "callSessionId": "<UUID>",
  "timestamp": <epoch_ms>
}
```

### audio_window
Sent every 10 seconds (cumulative).
```json
{
  "type": "audio_window",
  "callSessionId": "<UUID>",
  "sequenceNumber": <int>,
  "windowStartMs": 0,
  "windowEndMs": <int>,
  "audioFormat": {
    "sampleRate": 16000,
    "channels": 1,
    "encoding": "pcm_s16le"
  },
  "audio": "<Base64 PCM>",
  "clientTimestampMs": <epoch_ms>
}
```

### call_end
Sent when the call state transitions to `IDLE`.
```json
{
  "type": "call_end",
  "callSessionId": "<UUID>",
  "timestamp": <epoch_ms>
}
```

## Server Messages (Server -> Android)

### call_started
Confirmation that the server has initialized the session.

### detection_result
The primary message for receiving risk assessments.
- **decisionState**: `observing`, `suspicious`, `confirmed`, `uncertain`.
- **userLabel**: Human-readable status (e.g., `ANALYZING`, `VOICE CLONING DETECTED`).
- **notificationRequired**: Boolean flag indicating if an alert should be shown.

### session_closed
Sent when the server closes the session.

### error
Error messages from the backend.

## Implementation Details

- **Cumulative Windowing**: Every `audio_window` starts from `windowStartMs = 0`.
- **Session Isolation**: Each incoming message is validated against the `activeCallSessionId`. Stale results are discarded.
- **Audio Format**: 16kHz, mono, 16-bit PCM, signed, little-endian.
- **Legacy Pipeline**: `DEBUG_LEGACY_POST_CALL` is disabled by default to prioritize real-time detection.
- **Latency Tracking**: `RealtimeMonitor` tracks `timeToFirstDetection` and `timeToDecision` relative to call start.
