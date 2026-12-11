# CloudForge Intelligence Core (CFIC) × VoiceShield

<p align="center">
  <strong>Team Prompt Pirates</strong><br/>
  SAI Labs · HackWithAditya 2026
</p>

> **Building Intelligence. Securing Voices.**

CFIC (CloudForge Intelligence Core) is a distributed AI inference and orchestration platform powering **VoiceShield**, a voice-security system designed to detect AI-generated speech, manipulated audio, voice impersonation, and conversational fraud.

CFIC combines acoustic deepfake detection, language identification, automatic speech recognition, and conversational risk assessment through independently deployable microservices.

The platform supports both traditional REST-based audio analysis and real-time WebSocket audio streaming, with public API access secured through Cloudflare Tunnel.

---

## 1. Project Overview

VoiceShield addresses two complementary dimensions of voice security.

### Acoustic intelligence

Determines whether audio contains genuine human speech or potentially synthetic/manipulated speech.

- PellaV2 K12 INT8 acoustic detection.
- Five-second inference windows.
- Segment-level predictions.
- Confidence-based classification.
- Global prediction aggregation.
- Partial audio-window processing.

### Conversational intelligence

Evaluates the spoken content to identify suspicious or potentially fraudulent interactions.

- Automatic language identification.
- Language-specific speech recognition.
- English, Telugu, and Hindi ASR services.
- Gemma-powered RIAS conversational assessment.
- Fraud, impersonation, threats, urgency, and social-engineering analysis.

### Core objectives

- Detect AI-generated and manipulated speech.
- Identify supported spoken languages.
- Transcribe multilingual audio.
- Detect suspicious conversational intent.
- Combine independent acoustic and conversational evidence.
- Return structured, explainable inference results.
- Support real-time streaming and conventional audio uploads.
- Maintain independent model deployment and service scaling.

---

## 2. System Architecture

CFIC uses a decoupled microservices architecture deployed through Docker Compose.

### High-level architecture

```mermaid
flowchart TD
    A["VoiceShield Client"] --> B["Cloudflare Edge"]
    B --> C["Cloudflare Tunnel"]
    C --> D["API Gateway :8000"]

    D --> E["REST API"]
    D --> F["WebSocket Streaming"]

    E --> G["Audio Decoder"]
    F --> H["PCM Audio Buffer"]

    G --> I["Cloud Inference Orchestrator"]
    H --> I

    I --> J["PellaV2 K12 INT8"]
    I --> K["Language Identification"]

    K --> L{"Language Router"}

    L -->|English| M["Whisper Base EN"]
    L -->|Telugu| N["IndicConformer Telugu"]
    L -->|Hindi| O["IndicConformer Hindi"]

    M --> P["Transcript"]
    N --> P
    O --> P

    P --> Q["Gemma RIAS"]

    J --> R["Acoustic Evidence"]
    Q --> S["Conversational Evidence"]

    R --> T["CFIC Decision Engine"]
    S --> T

    T --> U["Normalized Analysis Response"]
    U --> A
```

### Architectural layers

| Layer | Component | Responsibility |
|---|---|---|
| Client | VoiceShield | Audio upload and streaming |
| Edge | Cloudflare | Public HTTPS/WSS ingress |
| Gateway | FastAPI API Gateway | Validation, REST, WebSocket and request management |
| Audio processing | Audio Decoder | Audio format normalization |
| Orchestration | Cloud Inference Orchestrator | Model coordination and routing |
| Acoustic intelligence | PellaV2 K12 INT8 | Synthetic speech detection |
| Language intelligence | Open-Vakgyata | Language identification |
| Speech intelligence | Whisper / IndicConformer | Transcription |
| Conversational intelligence | Gemma RIAS | Conversational fraud assessment |
| Decision intelligence | CFIC Decision Engine | Evidence aggregation and risk classification |

### Docker Compose services

The deployment includes the following services:

| Service | Container | Internal Port |
|---|---|---:|
| API Gateway | `cfic-api-gateway` | 8000 |
| Inference Orchestrator | `cfic-inference-orchestrator` | 8200 |
| Language Identification | `cfic-model-lid` | 8301 |
| English ASR | `cfic-model-asr-en` | 8311 |
| Telugu ASR | `cfic-model-asr-te` | 8312 |
| Hindi ASR | `cfic-model-asr-hi` | 8313 |
| PellaV2 | `cfic-model-pellav2` | 8321 |
| VMC-South (legacy) | `cfic-model-vmc-south` | 8321 |
| AASIST fallback (legacy) | `cfic-model-aasist-fallback` | 8322 |
| Gemma RIAS | `cfic-model-rias-gemma` | 8331 |
| Cloudflare Tunnel | `cfic-cloudflared` | Outbound tunnel |

Only selected services publish host ports. The API Gateway is the public application entry point. Model services communicate over private Docker networking.

**Note:** VMC-South and AASIST fallback services remain in the Compose configuration for legacy compatibility. PellaV2 is the selected acoustic detector.

---

## 3. Three-Endpoint REST Architecture

The API Gateway exposes three primary REST endpoints.

### Endpoint 1: Acoustic Detection

`POST /api/v1/detect`

Purpose:
- Submit audio for acoustic authenticity analysis.
- Invoke the PellaV2 inference pipeline.
- Generate spoof-detection predictions.
- Return acoustic classification and confidence information.

### Endpoint 2: Conversational Risk Assessment

`POST /api/v1/risk-assessment`

Purpose:
- Process audio through language identification and transcription.
- Evaluate the resulting conversation using RIAS.
- Identify potentially fraudulent or manipulative conversational patterns.
- Return a structured conversational risk assessment.

### Endpoint 3: Unified Analysis

`POST /api/v1/analyze`

Purpose:
- Execute the combined VoiceShield analysis workflow.
- Coordinate acoustic and conversational intelligence.
- Aggregate available evidence.
- Return a unified analysis response with global results and segment information.

### REST API summary

| Method | Endpoint | Function |
|---|---|---|
| POST | `/api/v1/detect` | Acoustic spoof detection |
| POST | `/api/v1/risk-assessment` | Conversational risk assessment |
| POST | `/api/v1/analyze` | Unified audio analysis |
| GET | `/health` | API Gateway health |

All audio upload endpoints accept multipart file uploads according to their respective request schemas.

Example:

```powershell
curl.exe -X POST "http://localhost:8000/api/v1/analyze" `
  -H "X-API-Key: YOUR_API_KEY" `
  -F "file=@sample.wav"
```

Consult the live OpenAPI documentation for exact request and response schemas.

---

## 4. Real-Time WebSocket Audio Streaming

CFIC provides real-time audio analysis through:

**Public WebSocket endpoint**

```text
wss://cfic-api.yuvatejasainadh.me/ws/v1/analyze
```

**Local WebSocket endpoint**

```text
ws://localhost:8000/ws/v1/analyze
```

The WebSocket implementation uses binary audio frames and JSON control messages.

### Streaming architecture

```mermaid
flowchart TD
    A["Audio Source"] --> B["WebSocket Client"]
    B --> C["API Gateway WebSocket"]

    C --> D["Streaming Session Manager"]
    D --> E["Audio Window Buffer"]

    E --> F["Bounded Processing Queue"]
    F --> G["Inference Worker"]

    G --> H["Cloud Inference Orchestrator"]
    H --> I["PellaV2 / ASR / RIAS"]

    I --> J["Window Prediction"]
    J --> K["Progress Events"]

    K --> B
    J --> L["Global Aggregation"]
    L --> M["Completed Response"]
    M --> B
```

### Audio format

The WebSocket endpoint accepts raw PCM audio only.

| Property | Required value |
|---|---|
| Encoding | PCM signed 16-bit little-endian |
| Sample rate | 16,000 Hz |
| Channels | Mono |
| Sample width | 16 bits |
| Audio transport | Binary WebSocket frames |
| Default inference window | 5 seconds |

Compressed audio such as MP3, AAC, M4A, and Opus must not be sent directly through this WebSocket endpoint. Use the REST upload endpoints for compressed formats.

### Five-second windowing

The audio buffer reconstructs complete inference windows regardless of incoming network chunk boundaries.

At 16 kHz mono PCM s16le:

```text
16,000 samples/second
× 2 bytes/sample
× 5 seconds

= 160,000 bytes per complete window
```

Examples:

| Audio Duration | PCM Payload | Processing |
|---|---:|---|
| 5 seconds | 160,000 bytes | 1 complete window |
| 7 seconds | 224,000 bytes | 1 complete + 1 partial |
| 12 seconds | 384,000 bytes | 2 complete + 1 partial |

Partial windows are flushed during session finalization.

### WebSocket protocol

**Step 1: Connect**

```text
wss://cfic-api.yuvatejasainadh.me/ws/v1/analyze
```

**Step 2: Initialize the session**

Send this JSON text frame:

```json
{
  "type": "start",
  "session_id": "session_001",
  "audio_format": "pcm_s16le",
  "sample_rate": 16000,
  "channels": 1,
  "window_duration": 5
}
```

**Step 3: Receive readiness**

The server responds with a `ready` event containing the session details and `window_bytes`.

**Step 4: Send binary audio**

Send raw PCM bytes in arbitrary-sized binary frames.

The server reconstructs the exact five-second windows internally.

**Step 5: Finalize**

Send the following JSON text frame:

```json
{
  "type": "end"
}
```

The server flushes any remaining partial audio, completes queued inference work, and returns the aggregated result.

### Server events

| Event | Description |
|---|---|
| `ready` | Session initialized |
| `window_received` | Audio window queued |
| `prediction` | Incremental inference result |
| `progress` | Processing progress |
| `completed` | Final aggregated result |
| `error` | Structured error information |

### Example Python client

Install:

```powershell
pip install websockets
```

Client:

```python
import asyncio
import json
import websockets

async def stream_audio(pcm_bytes):
    uri = "wss://cfic-api.yuvatejasainadh.me/ws/v1/analyze"

    async with websockets.connect(uri) as ws:

        await ws.send(json.dumps({
            "type": "start",
            "session_id": "python_client_001",
            "audio_format": "pcm_s16le",
            "sample_rate": 16000,
            "channels": 1,
            "window_duration": 5
        }))

        ready = json.loads(await ws.recv())
        print("Ready:", ready)

        for offset in range(0, len(pcm_bytes), 32000):
            await ws.send(pcm_bytes[offset:offset + 32000])

        await ws.send(json.dumps({
            "type": "end"
        }))

        async for message in ws:
            event = json.loads(message)
            print(event)

            if event.get("type") == "completed":
                return event


async def main():
    with open("audio.pcm", "rb") as f:
        pcm = f.read()

    result = await stream_audio(pcm)
    print("Final result:", result)


asyncio.run(main())
```

The example expects an already decoded raw PCM file, not a WAV container with its header.

### Streaming safeguards

The implementation includes:

- Independent session management.
- Unique session identifiers.
- Exact five-second audio-window buffering.
- Partial final-window support.
- Bounded processing queues.
- Backpressure handling.
- Idle timeout handling.
- Session cleanup after disconnect.
- Duplicate finalization protection.
- Incremental prediction events.
- Global result aggregation.

Configuration includes maximum audio duration, buffer limits, queue capacity, and idle timeout.

See `docs/WEBSOCKET_STREAMING.md` for the detailed protocol.

---

## 5. Audio Decoder and Format Support

REST audio uploads support multiple common audio formats.

The AudioDecoder converts supported audio into a canonical representation before inference.

### Canonical audio representation

```text
Sample Rate: 16000 Hz
Channels:    1 (Mono)
Encoding:    PCM S16LE
Container:   WAV
```

### Supported formats

| Format | REST Upload | Decoder Verification |
|---|---|---|
| WAV | Yes | Verified |
| MP3 | Yes | Verified |
| M4A | Yes | Verified |
| AAC | Yes | Verified |
| FLAC | Yes | Verified |
| OGG Vorbis | Yes | Verified |
| OGG Opus | Yes | Verified |
| WebM Opus | Yes | Verified |
| AIFF | Yes | Verified |
| CAF | Yes | Verified |
| WMA | Yes | Verified |
| AMR | Not verified | Not tested |

### Decoder implementation

Main components:

```text
api-gateway/
├── app/
│   └── services/
│       ├── audio_decoder.py
│       └── audio_service.py
└── Dockerfile
```

The decoder uses:

- FFmpeg and FFprobe.
- SoundFile fallback where supported.
- Subprocess execution with argument arrays.
- Execution timeouts.
- Input size and duration limits.
- Temporary file cleanup.
- Canonical audio conversion.

### Security limits

| Setting | Value |
|---|---:|
| Maximum REST audio size | 25 MiB |
| Maximum REST audio duration | 120 seconds |
| Maximum WebSocket audio duration | 300 seconds |
| Decoder timeout | 15 seconds |

See `docs/AUDIO_FORMAT_SUPPORT.md` for the compatibility matrix.

---

## 6. Acoustic Intelligence — PellaV2 K12 INT8

PellaV2 is the selected acoustic deepfake detection model in CFIC.

The deployed model uses a quantized K12 checkpoint to reduce CPU memory consumption and make inference practical in a constrained Docker environment.

### Model information

| Parameter | Value |
|---|---|
| Model | PellaV2 |
| Architecture | Wav2Vec-BERT 2.0 based |
| Variant | K12 |
| Quantization | Dynamic INT8 |
| Runtime | PyTorch CPU |
| Checkpoint | `pellav2_k12_int8_final.pt` |
| Checkpoint size | Approximately 293 MB |
| Sample rate | 16 kHz |
| Default threshold | 0.50 |

### Model source

Hugging Face:

<https://huggingface.co/varunpadavala/cfic-pellav2-k12-int8>

Pinned revision:

```text
7e07beb19629efd2edd959112d2cebf57cbcfb91
```

Checkpoint SHA-256:

```text
41c14cd6252fd3e94475b3277eb13b6f8fc463d5edf5b741b521f14bcfda0f98
```

### Configuration

```text
cloud-inference/models/pellav2/
├── app/
│   ├── config.py
│   ├── model.py
│   └── main.py
├── config/
│   ├── w2v_bert_config.json
│   └── k12_calibration.json
├── weights/
│   └── pellav2_k12_int8_final.pt
└── Dockerfile
```

### Runtime environment

Important configuration variables:

```env
PELLAV2_USE_MOCK=false
PELLAV2_CHECKPOINT_FORMAT=int8
PELLAV2_MODEL_PATH=/app/weights/pellav2_k12_int8_final.pt
PELLAV2_CONFIG_PATH=/app/config/w2v_bert_config.json
PELLAV2_CALIBRATION_PATH=/app/config/k12_calibration.json
PELLAV2_THRESHOLD=0.50
```

### Readiness verification

Local model readiness:

```powershell
curl.exe -i http://localhost:8321/ready
```

Expected healthy response:

```json
{
  "status": "ready",
  "ready": true,
  "model_loaded": true
}
```

A successful readiness response confirms model loading. Real speech inference and classification accuracy must be validated separately.

---

## 7. Conversational Intelligence — LID, ASR and RIAS

The conversational pipeline is coordinated by the Cloud Inference Orchestrator.

### 7.1 Language Identification

Selected model:

```text
Open-Vakgyata
onecxi/open-vakgyata
```

Responsibilities:

- Identify spoken language.
- Return language codes and confidence.
- Support language-specific inference routing.
- Handle uncertain or unsupported language identification.

### 7.2 Automatic Speech Recognition

The language router selects an appropriate ASR service.

| Language | Code | Model | Service |
|---|---|---|---|
| English | `en` | Whisper Base English | `model-asr-en` |
| Telugu | `te` | IndicConformer Telugu | `model-asr-te` |
| Hindi | `hi` | IndicConformer Hindi | `model-asr-hi` |

Unsupported languages are not silently routed to an unrelated model.

**Deployment note:** Telugu and Hindi ASR services currently default to mock mode in the supplied Compose configuration. Set up and validate their real model checkpoints before claiming production inference support.

### 7.3 RIAS — Risk Intelligence Assessment System

RIAS evaluates the recognized transcript for suspicious conversational behavior.

Selected model:

```text
Gemma 4 E2B IT
Quantization: GGUF Q4_K_M
Runtime: llama.cpp-based service
```

Model configuration:

| Parameter | Value |
|---|---:|
| Context size | 2048 |
| Maximum output tokens | 16 |
| CPU threads | 4 |
| Concurrent requests | 2 |
| Request timeout | 30 seconds |

RIAS analyzes patterns including:

- Financial manipulation.
- Payment-related fraud.
- Identity impersonation.
- Threats and intimidation.
- Artificial urgency.
- Social-engineering tactics.
- Suspicious instructions.
- Deceptive conversational intent.

The RIAS service operates independently of the acoustic detector.

---

## 8. CFIC Decision Engine

The CFIC Decision Engine combines available evidence from acoustic and conversational intelligence.

It maintains the distinction between audio authenticity and conversational intent.

### Evidence sources

| Evidence | Source |
|---|---|
| Synthetic speech confidence | PellaV2 |
| Acoustic classification | PellaV2 |
| Spoken language | LID |
| Transcript | ASR |
| Conversational risk | Gemma RIAS |

### Classification outcomes

| Outcome | Meaning |
|---|---|
| `GENUINE` | Available acoustic evidence supports genuine speech |
| `FAKE` | Acoustic evidence identifies potentially synthetic or manipulated speech |
| `SUSPICIOUS` | Conversational evidence identifies high-risk behavior |
| `INCONCLUSIVE` | Available evidence is insufficient or unreliable |

The precise result values exposed by each endpoint depend on its response schema.

### Safety principles

1. High-risk conversational evidence must not be dismissed because audio appears acoustically genuine.
2. Failed inference must never be interpreted as proof of genuine speech.
3. Missing or invalid model results must be represented explicitly.
4. Unsupported languages must be handled safely.
5. Conflicting evidence must be preserved rather than silently discarded.
6. Model errors and timeouts must be distinguishable from successful low-risk predictions.

---

## 9. Public Deployment Architecture

The public API is exposed through Cloudflare Tunnel.

### Production endpoints

| Interface | URL |
|---|---|
| Public API base | `https://cfic-api.yuvatejasainadh.me` |
| Public WebSocket | `wss://cfic-api.yuvatejasainadh.me/ws/v1/analyze` |
| Health check | `https://cfic-api.yuvatejasainadh.me/health` |
| Local API | `http://localhost:8000` |
| Local Swagger UI | `http://localhost:8000/docs` |
| Local PellaV2 readiness | `http://localhost:8321/ready` |

### Traffic flow

```mermaid
flowchart LR
    A["External Client"] --> B["Cloudflare Edge"]
    B --> C["Cloudflare Tunnel"]
    C --> D["API Gateway :8000"]
    D --> E["Private Docker Network"]
    E --> F["Inference Orchestrator"]
    F --> G["Independent Model Services"]
```

Cloudflare Tunnel provides public HTTPS and WSS ingress without requiring direct public exposure of individual inference services.

Only the API Gateway should act as the external application entry point.

---

## 10. Repository Structure

```text
CFIC-VoiceShield-HackVersion/
│
├── api-gateway/
│   ├── app/
│   │   ├── api/
│   │   │   └── routes/
│   │   │       ├── ws_analyze.py
│   │   │       └── ...
│   │   ├── core/
│   │   ├── middleware/
│   │   ├── orchestration/
│   │   ├── schemas/
│   │   └── services/
│   │       ├── audio_decoder.py
│   │       ├── audio_service.py
│   │       ├── audio_window_buffer.py
│   │       └── streaming_session.py
│   ├── tests/
│   │   ├── unit/
│   │   ├── integration/
│   │   └── contracts/
│   └── Dockerfile
│
├── cloud-inference/
│   ├── orchestrator/
│   │   ├── app/
│   │   │   ├── api/
│   │   │   ├── routing/
│   │   │   ├── schemas/
│   │   │   └── services/
│   │   └── tests/
│   │
│   ├── models/
│   │   ├── lid/
│   │   ├── asr/
│   │   │   └── indicconformer/
│   │   │       ├── english/
│   │   │       ├── telugu/
│   │   │       └── hindi/
│   │   ├── pellav2/
│   │   │   ├── app/
│   │   │   ├── config/
│   │   │   ├── weights/
│   │   │   └── Dockerfile
│   │   ├── rias/
│   │   ├── vmc-south/
│   │   └── aasist-fallback/
│   │
│   └── shared/
│
├── docs/
│   ├── WEBSOCKET_STREAMING.md
│   └── AUDIO_FORMAT_SUPPORT.md
│
├── infrastructure/
│   ├── monitoring/
│   ├── postgres/
│   └── redis/
│
├── scripts/
│
├── docker-compose.yml
├── .env.example
├── requirements-dev.txt
└── README.md
```

This is a functional overview, not an exhaustive listing of every repository file.

---

## 11. Installation and Deployment

### Prerequisites

- Windows 10/11, Linux, or macOS.
- Docker Desktop or Docker Engine.
- Docker Compose V2.
- Git.
- Python 3.10 or later for local development.
- Sufficient RAM and CPU resources.
- Model checkpoints and required environment configuration.

### Step 1: Clone the repository

```powershell
git clone https://github.com/yuvatejasainadh/cfic-for-voice-shield-hwa.git

cd cfic-for-voice-shield-hwa
```

### Step 2: Configure environment variables

Create the root environment file using the supplied template:

```powershell
Copy-Item .env.example .env
```

Configure the required values, including:

```env
CFIC_API_KEY=your-local-api-key
CLOUDFLARE_TUNNEL_TOKEN=your-tunnel-token
```

Configure model-specific environment variables as needed.

Never commit real credentials.

The API Gateway also has service-specific configuration. Check the relevant `.env.example` files and Compose variable references.

### Step 3: Prepare model checkpoints

Ensure that required model weights are available in their configured directories.

Important model directories:

```text
cloud-inference/models/lid/weights/
cloud-inference/models/asr/indicconformer/english/weights/
cloud-inference/models/asr/indicconformer/telugu/weights/
cloud-inference/models/asr/indicconformer/hindi/weights/
cloud-inference/models/pellav2/weights/
cloud-inference/models/rias/weights/
```

PellaV2 requires:

```text
pellav2_k12_int8_final.pt
```

Gemma RIAS requires its configured GGUF checkpoint.

Follow model-specific instructions for downloading and validating artifacts.

### Step 4: Validate Docker Compose

```powershell
docker compose config
```

Resolve missing variables and invalid configurations before proceeding.

### Step 5: Build services

```powershell
docker compose build
```

### Step 6: Start the application

```powershell
docker compose up -d
```

### Step 7: Verify containers

```powershell
docker compose ps
```

### Step 8: Verify API Gateway

```powershell
curl.exe -i http://localhost:8000/health
```

### Step 9: Verify PellaV2

```powershell
curl.exe -i http://localhost:8321/ready
```

### Step 10: Access Swagger UI

```text
http://localhost:8000/docs
```

### Useful Docker commands

```powershell
# All service logs
docker compose logs -f

# API Gateway
docker compose logs -f api-gateway

# Inference orchestrator
docker compose logs -f cloud-inference-orchestrator

# PellaV2
docker compose logs -f model-pellav2

# Stop services
docker compose down

# Rebuild a specific service
docker compose build api-gateway

# Restart a specific service
docker compose restart api-gateway
```

Avoid `docker compose down -v` when preserving model caches and named volumes.

---

## 12. Testing and Validation

The repository includes unit and integration tests for audio decoding, buffering, WebSocket sessions, and REST API behavior.

### Install development dependencies

```powershell
pip install -r requirements-dev.txt
```

### Run the completed regression suite

```powershell
.venv\Scripts\python.exe -m pytest `
  api-gateway/tests/unit/test_audio_decoder.py `
  api-gateway/tests/unit/test_audio_window_buffer.py `
  api-gateway/tests/integration/test_ws_analyze.py `
  api-gateway/tests/integration/test_api_v1_endpoints.py -q
```

### Verified regression baseline

The following results were verified after the feature integration and compatibility fix:

| Test Suite | Tests |
|---|---:|
| Audio Decoder | 5 |
| Audio Window Buffer | 13 |
| WebSocket Integration | 4 |
| REST API v1 Regression | 9 |
| **Total** | **31/31 passed** |

These are previously verified results, not a guarantee that every future checkout or deployment will pass without running the tests.

### WebSocket validation

The public WebSocket endpoint was tested using:

| Test | Description | Result |
|---|---|---|
| A | Basic 5-second streaming | PASS |
| B | 7-second irregular chunk streaming | PASS |
| C | 12-second multi-window streaming | PASS |
| D | Concurrent independent sessions | PASS |
| E | Invalid protocol and disconnect handling | PASS |

Additional checks included:

- Public HTTPS health.
- Public WSS handshake.
- Cloudflare Tunnel forwarding.
- PellaV2 readiness.
- Audio window reconstruction.
- Partial-window finalization.
- Session isolation.

**Evaluation qualification:** Synthetic audio fixtures were used in the reported transport and buffering tests. Those tests establish streaming and pipeline behavior, not deepfake classification accuracy. Real speech and spoofed speech must be evaluated separately.

### Recommended real-audio evaluation

Use consented, appropriately labeled recordings:

- Genuine human speech.
- AI-generated speech.
- Voice-cloned speech.
- Partially manipulated speech.
- English recordings.
- Telugu recordings.
- Hindi recordings.

Measure:

- Accuracy.
- Precision.
- Recall.
- F1-score.
- Equal Error Rate (EER).
- False Acceptance Rate.
- False Rejection Rate.
- Segment-level confidence.
- Inference latency.
- Peak memory consumption.

---

## 13. Security and Reliability

### API security

The API Gateway provides configuration for:

- API-key authentication.
- Request validation.
- Audio upload size restrictions.
- Rate limiting.
- Request identifiers.
- Structured error handling.

### Infrastructure security

- Keep model-serving endpoints private.
- Expose only the API Gateway through Cloudflare Tunnel.
- Store secrets outside version control.
- Avoid logging sensitive audio or authentication data.
- Validate file formats before processing.
- Apply appropriate request and inference timeouts.
- Preserve independent session state during WebSocket processing.

### Reliability

The architecture supports:

- Independent service health checks.
- Bounded WebSocket queues.
- Audio buffer limits.
- Session cleanup.
- Downstream error reporting.
- Model readiness checks.
- Independent model containers.

A healthy Docker container does not automatically imply successful inference. Model readiness and actual inference should be validated independently.

---

## 14. Team — Prompt Pirates

**Organization:** SAI Labs  
**Event:** HackWithAditya 2026

| Contributor | Role | Primary Responsibilities |
|---|---|---|
| Yuvateja Sainadh | Applied AI Engineer, Systems Architect & Cloud Infrastructure Architect | CFIC architecture, API Gateway, inference orchestration, decision engine, Docker infrastructure, service integration and system validation |
| Pallavi | Cloud Engineer | Telugu ASR containerization, service deployment and integration |
| Varshu | Cloud Engineer | Hindi ASR containerization, service deployment and integration |
| Varun | MLOps Architect & ML Infrastructure Engineer | PellaV2 optimization, quantization, model packaging, benchmarks and deployment |
| David | ML Engineer | ML pipeline development, model integration, evaluation and inference validation |

Team responsibilities describe assigned ownership areas. Refer to Git history and pull requests for verified individual code contributions.

---

## 15. Development Workflow

All contributors should use feature branches and reviewed integration changes.

```powershell
# Update main
git switch main
git pull origin main

# Create a feature branch
git switch -c feat/your-feature-name

# Implement and test changes

# Stage reviewed files
git add <files>

# Commit
git commit -m "feat: describe your changes"

# Push
git push -u origin feat/your-feature-name
```

### Development principles

1. Preserve existing API contracts.
2. Keep model services independently deployable.
3. Avoid unnecessary cross-service dependencies.
4. Add unit tests for new functionality.
5. Validate integration behavior.
6. Update documentation alongside architectural changes.
7. Review Docker configuration before merging.
8. Never commit secrets, credentials, private audio, or unapproved model binaries.

---

## 16. Current Architecture and Limitations

| Component | Status |
|---|---|
| FastAPI API Gateway | Implemented |
| Three REST analysis endpoints | Implemented |
| Public Cloudflare Tunnel | Deployed and verified |
| Public WebSocket streaming | Implemented and E2E tested |
| Five-second audio window buffering | Implemented and tested |
| Partial audio-window processing | Implemented and tested |
| AudioDecoder | Implemented and format-tested |
| PellaV2 K12 INT8 runtime | Integrated and readiness-tested |
| Language identification | Integrated |
| English ASR | Integrated |
| Telugu ASR | Service available; mock mode defaults to true |
| Hindi ASR | Service available; mock mode defaults to true |
| Gemma RIAS | Integrated |
| CFIC decision and aggregation | Implemented |
| Real-world multilingual accuracy validation | Requires dedicated evaluation |

### Important limitations

- WebSocket streaming accepts raw PCM s16le only.
- Compressed audio must be submitted through REST.
- Telugu and Hindi ASR require real-model deployment and validation rather than mock mode.
- Synthetic transport tests do not establish spoof-detection accuracy.
- Model resource consumption depends on the host environment.
- The Compose configuration still contains legacy VMC-South and AASIST services.
- Production deployment requires continued security, monitoring, and real-audio validation.

---

## 17. Roadmap

- [x] Establish decoupled microservices architecture.
- [x] Integrate PellaV2 K12 INT8 inference runtime.
- [x] Implement REST audio analysis.
- [x] Implement multi-format audio decoding.
- [x] Implement WebSocket real-time audio streaming.
- [x] Implement five-second window buffering.
- [x] Implement partial-window processing.
- [x] Implement concurrent streaming sessions.
- [x] Deploy public API using Cloudflare Tunnel.
- [x] Complete WebSocket integration tests.
- [x] Complete REST and audio decoder regression tests.
- [ ] Validate real-world spoof-detection accuracy.
- [ ] Complete real Telugu and Hindi ASR deployment validation.
- [ ] Benchmark multilingual end-to-end inference.
- [ ] Improve production observability and monitoring.
- [ ] Complete production hardening and deployment automation.

---

## 18. Project Identity

**CloudForge Intelligence Core (CFIC) × VoiceShield**

**Team:** Prompt Pirates  
**Organization:** SAI Labs  
**Event:** HackWithAditya 2026

CFIC provides the distributed intelligence, orchestration, and decision infrastructure behind VoiceShield.

By combining acoustic authenticity analysis with multilingual conversational risk assessment, VoiceShield aims to make voice interactions safer, more transparent, and more resistant to AI-powered impersonation and fraud.

**Prompt Pirates — Building Intelligence. Securing Voices.**
