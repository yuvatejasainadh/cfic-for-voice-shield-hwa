# CloudForge Intelligence Core (CFIC) × VoiceShield

<p align="center">
  <strong>Prompt Pirates</strong><br />
  HackWithAditya 2026 · Team ID: <strong>HWA26-DGAW</strong>
</p>

> **Building Intelligence. Securing Voices.**

CFIC is the backend inference and orchestration platform for VoiceShield, a voice-security prototype that combines acoustic deepfake scoring with speech-based conversational risk assessment. This repository contains a FastAPI API gateway, streaming audio handlers, an inference orchestrator, model-service code, PostgreSQL persistence, notification dispatch, benchmark artefacts, and tests.

This README describes repository code and recorded evidence. Source code, historical benchmark output, and a running/validated deployment are different kinds of evidence; claims below identify those limits. The current checkout does not include model checkpoints or a mobile application, and the Compose file does not launch every model service whose code exists in the repository.

## At a glance

- **Gateway:** FastAPI on port `8000`; versioned APIs under `/v1` and `/api/v1`.
- **Streaming:** WebSocket endpoints `/ws/analyze` and `/ws/v1/analyze`; default PCM analysis windows are five seconds.
- **Inference:** Orchestrator code on port `8200`; model service code includes LID (`8301`), ASR (`8311`–`8313`), PellaV2 (`8321`), and RIAS (`8331`).
- **Current Compose services:** API Gateway, PostgreSQL, inference orchestrator, LID, PellaV2, and optional Cloudflare Tunnel. ASR and RIAS are not Compose services in the checked-in `docker-compose.yml`.
- **Persistence and notifications:** PostgreSQL models/migrations, user-scoped reports, family contact/device APIs, and a notification dispatcher with logging and FCM providers.
- **Evaluation:** Historical PellaV2 reports, Telugu ASR benchmark CSVs, and text-only RIAS candidate results are included. These results are not all reproducible from this checkout.

## Architecture

```mermaid
flowchart LR
    Client[VoiceShield client integration] -->|HTTP / WebSocket| Edge[Optional Cloudflare Tunnel]
    Edge --> Gateway[FastAPI API Gateway :8000]
    Gateway --> DB[(PostgreSQL)]
    Gateway --> Orchestrator[Inference Orchestrator :8200]
    Orchestrator --> LID[Language ID :8301]
    Orchestrator --> Pella[PellaV2 :8321]
    Orchestrator -. source integration .-> ASR[English / Telugu / Hindi ASR :8311–8313]
    Orchestrator -. source integration .-> RIAS[Conversational risk service :8331]
    Gateway --> Notify[Notification dispatcher]
    Notify --> FCM[Optional Firebase Cloud Messaging]
```

The diagram includes code-level model integrations. The dashed ASR and RIAS services are not started by the current Compose file. A configured client or service source tree does not prove that a deployed endpoint is available.

### Repository map

| Path | Purpose |
|---|---|
| `api-gateway/` | FastAPI routes, auth, streaming, orchestration clients, persistence, notifications, migrations, tests |
| `cloud-inference/orchestrator/` | Model coordination, language routing and downstream service clients |
| `cloud-inference/models/` | PellaV2, LID, English/Telugu/Hindi ASR and RIAS service implementations |
| `cloud-inference/shared/` | Shared audio preprocessing and service contracts |
| `benchmark/` | PellaV2 evaluation reports, prediction files and dataset manifests |
| `cfic-asr-benchmark/` | Telugu ASR benchmark scripts, outputs and reports |
| `cloud-inference/llm-evaluation/` | RIAS candidate datasets, prompts, evaluation scripts and result summaries |
| `docs/` | Architecture, API, security, streaming, deployment and audit documentation |
| `infrastructure/` | PostgreSQL initialization, Redis configuration and monitoring configuration |
| `scripts/` | Local startup, test and evaluation helpers |
| `postman/` | API validation collection and local environment template |

## Audio and analysis flows

### WebSocket streaming

The unified WebSocket handler supports three modes:

| Mode | Intended analysis |
|---|---|
| `deepfake_detection` | Acoustic analysis through the PellaV2 integration |
| `risk_assessment` | Language identification, ASR and conversational risk assessment |
| `combined` | Acoustic and conversational analysis together |

For PCM, the canonical stream is signed 16-bit little-endian, mono, 16 kHz. A five-second window contains 160,000 bytes. Server buffering reconstructs windows independently of network frame boundaries. The implementation contains per-session state, bounded queues, payload/time limits, disconnect cleanup, partial-window handling and incremental result events. Risk-only and non-PCM container modes are finalized when the client ends the session.

The repository contains server-side streaming code; it does not contain the Android/mobile client source. Client capture, app screens and user-facing behavior cannot be verified from this checkout.

### Acoustic deepfake scoring

The PellaV2 service code loads an acoustic classifier and exposes health/readiness and prediction behavior. Repository configuration and README history refer to a K12 INT8 variant; other model documentation and forensic reports describe an FP32 PellaV2 implementation. Treat checkpoint identity as unresolved for this checkout: no model weight files are tracked. The active Compose configuration requests an INT8 checkpoint at `cloud-inference/models/pellav2/weights/pellav2_k12_int8_final.pt`, which must be supplied separately.

Recorded benchmark results are mixed and disagree across artefacts:

| Evidence file | Samples | Recorded result | Caveat |
|---|---:|---|---|
| `benchmark/pellav2_evaluation_report.json` | 120 (60 fake, 60 genuine) | INT8 accuracy 47.50%, ROC-AUC 0.5099, FPR 58.33%, FNR 46.67%, mean latency 1,835 ms | Historical report; source audio/checkpoint are not included in Git |
| `benchmark/pellav2_original_evaluation_report.json` | 120 balanced | FP32 accuracy 71.67%, ROC-AUC 0.8483, FPR 13.33%, FNR 43.33%, mean latency 1,986 ms | Historical report; `r1_eer_results.json` records ROC-AUC 0.856 for FP32 |
| `benchmark/pellav2_expanded_240_evaluation_report.json` | 240 | Accuracy 66.67%, ROC-AUC 0.7557, FPR 18.33%, FNR 48.33%, mean latency 1,713 ms | Dataset split/provenance is not fully established by this report |
| `benchmark/pellav2_live_spotcheck_24_results.json` | 24 | Accuracy 70.83%, precision 85.71%, recall 50%, FPR 8.33%, FNR 50% | Small spot check, not broad validation |
| `pellav2-quantized-final/benchmark/benchmark_results.json` | None | `not_benchmarked` | No measurements supplied |

The additional `cloud-inference/models/pellav2/evaluation_results/r1_eer_results.json` reports EER 23.33% for FP32 and 51.67% for INT8 at calculated thresholds. Its INT8 ROC-AUC (0.5181) also differs from the 0.5099 report. These discrepancies are retained rather than silently reconciled. No current checkpoint accuracy claim is made.

### Language identification and speech recognition

The orchestrator routes supported language codes `en`, `te`, and `hi` to English, Telugu, and Hindi ASR service URLs. Unsupported languages return no ASR endpoint rather than silently substituting an unrelated model. Service code uses Open-Vakgyata for language identification and includes English ASR plus Telugu/Hindi IndicConformer integrations.

An offline Telugu benchmark summary in `cfic-asr-benchmark/outputs/results/benchmark_summary.csv` records a 100-sample IndicConformer whole-audio run with corpus WER 25.27%, CER 5.59%, mean latency 0.893 seconds, p95 1.435 seconds, and peak RAM 1,640 MB. This is a benchmark artefact, not an end-to-end live call result. It does not validate English or Hindi accuracy or language-wise performance in production. Model checkpoints are not included.

### Conversational risk assessment (RIAS)

RIAS service code classifies transcripts as `LOW`, `MEDIUM`, or `HIGH`. Its prompt covers credential/OTP requests, urgency, impersonation, coercion, threats and financial manipulation, treats transcripts as untrusted input, and rejects invalid model output as inconclusive. Gateway code also contains external API integrations. Actual model/provider availability depends on configuration and is not established by source code alone.

The RIAS candidate comparison in `cloud-inference/llm-evaluation/results/comparison_summary.json` describes 81 held-out **text** samples across 10 languages. The Gemma-4-E2B-it entry reports 95.06% accuracy, macro F1 0.8873, HIGH recall 1.0, HIGH precision 0.9524, mean latency 3,249.52 ms and p95 4,601.04 ms. These results do not represent 40 scripted audio calls or end-to-end alert latency.

## API surface

The gateway mounts root routes, `/v1/*`, `/api/v1/*`, and WebSockets. Route groups include:

- Health: `GET /health`
- Interactive API documentation: `/docs` (when the gateway is running)
- WebSocket streaming: `/ws/analyze` and legacy `/ws/v1/analyze`
- Authentication/profile and short-lived WebSocket ticket endpoints
- Deepfake detection, risk assessment and combined analysis
- Family contacts, registered devices, notifications and user-scoped reports
- Device compatibility and admin user/audit-log endpoints

See `api-gateway/app/api/v1/routes/`, `api-gateway/app/api/routes/`, and `docs/` for route schemas and behavior. Exact auth requirements vary by route. Runtime behavior was not independently verified as part of this repository audit.

## Security, persistence and privacy

- API-key verification, Firebase bearer-token authentication, admin role checks and WebSocket ticket/authentication code are present.
- Request IDs, structured errors, audio payload validation, bounded concurrency and a sliding-window rate limiter are implemented in gateway code.
- The rate limiter is process-local; it is not distributed across multiple gateway replicas.
- PostgreSQL models and Alembic migrations cover user/profile, report, audit, WebSocket ticket, family contact/device and notification data.
- Report persistence is user-scoped and idempotent by user/session. The persistence helper does not save raw audio, auth tokens or WebSocket tickets.
- Streaming sessions use temporary spooled audio during processing. Deployment retention, consent and client behavior should be reviewed for the actual operating environment.
- FCM support and retry/recovery code exist. Queueing or dispatch does not prove successful delivery to a device.
- Keep `.env`, Firebase credentials, API keys, encryption keys and provider tokens out of version control. Use the placeholders in `.env.example` only as a template.

## Current deployment configuration

The checked-in `docker-compose.yml` defines these services:

| Service | Container | Port / role |
|---|---|---|
| API Gateway | `cfic-api-gateway` | `8000` |
| PostgreSQL | `cfic-postgres` | Internal database; persistent named volume |
| Inference orchestrator | `cfic-inference-orchestrator` | `8200` internally |
| Language identification | `cfic-model-lid` | `8301` internally |
| PellaV2 | `cfic-model-pellav2` | `8321` |
| Cloudflare Tunnel | `cfic-cloudflared` | Optional outbound public ingress |

ASR and RIAS source code exists, but these services are not in the current Compose file. Model-serving endpoints should remain private. The gateway Compose service requires an API key, Firebase project ID and a read-only mounted Firebase credentials file; optional tunnel, Groq, FCM and database values are configured through environment variables. Replace placeholder database credentials before using a real deployment.

## Setup

### Requirements

- Docker Engine or Docker Desktop with Compose V2
- Git
- Model weights and provider credentials appropriate for the services you intend to run

### Configure and start

```powershell
cd cfic-for-voice-shield-hwa
Copy-Item .env.example .env
```

Edit `.env` and set at least:

```env
CFIC_API_KEY=<non-placeholder-local-key>
CFIC_FIREBASE_PROJECT_ID=<firebase-project-id>
CFIC_FIREBASE_CREDENTIALS_PATH=<path-to-service-account-json>
POSTGRES_PASSWORD=<strong-local-database-password>
```

For public tunnel access, configure `CLOUDFLARE_TUNNEL_TOKEN`. Do not paste credentials into source files or commit `.env`. The Compose model mount expects the PellaV2 checkpoint under `cloud-inference/models/pellav2/weights/`; provide the required artifact out of band. Other model services may require separate Compose configuration and weights.

```powershell
docker compose config
docker compose up --build -d
docker compose ps
docker compose logs -f api-gateway
```

Local gateway check:

```powershell
curl.exe -i http://localhost:8000/health
```

Stop the Compose services:

```powershell
docker compose down
```

This setup documents the checked-in Compose topology; a successful launch and full-stack inference are not asserted here.

## Tests and evaluation

Test suites and scripts exist in `api-gateway/tests/`, `cloud-inference/orchestrator/tests/`, model service `tests/` folders, and `cfic-asr-benchmark/tests/`. The documented project test wrappers are `scripts/run_tests.bat` and `scripts/run_tests.sh`; check their dependencies and working directory before use.

The available project audit records a pytest attempt that ended during collection with 20 errors and zero tests run: 19 SQLAlchemy Cython DLL import errors and one broken RIAS assessor import. In the report-generation environment, the project Python was unable to start and the system Python did not have pytest installed. Treat test presence as implementation evidence, not a passing current test result. Historical `scripts/e2e_results.json` outputs use legacy model identifiers and are not current deployment verification.

Useful evidence locations:

- PellaV2 reports: `benchmark/` and `cloud-inference/models/pellav2/evaluation_results/`
- Telugu ASR outputs: `cfic-asr-benchmark/outputs/results/`
- RIAS candidate evaluation: `cloud-inference/llm-evaluation/results/`
- Repository audit: `docs/R1_R2_PHASE2_VALIDATION_AUDIT.md`
- API and architecture docs: `docs/api-contracts/`, `docs/architecture/`, `docs/security/`

## Known limitations

- No model checkpoint files are tracked; model loading and benchmark reproduction need external artifacts.
- PellaV2 report values and model identity differ across files; the recorded EER results do not establish the 10% target referenced by the repository audit.
- No official Phase 2 requirements PDF or `phase2-final` Git tag was present in the audited checkout.
- No mobile frontend source was found, so app screens, accessibility, localization UX and onboarding are not documented as verified features.
- Telugu ASR benchmark results are offline and do not verify end-to-end multilingual production behavior.
- RIAS results are based on text input, not scripted call audio; no confirmed end-to-end notification delivery timing is recorded.
- Current test execution and deployment health were not verified in the audit environment.

## Project identity

**Project:** CloudForge Intelligence Core (CFIC) × VoiceShield  
**Team:** Prompt Pirates  
**Team ID:** HWA26-DGAW  
**Event:** HackWithAditya 2026


## Android Application

- **Overview:** VoiceShield Android client for real-time call audio streaming, deepfake/risk monitoring, local call history persistence, and family alert notifications.
- **Technology stack:** Kotlin, Jetpack Compose, Gradle Kotlin DSL (`build.gradle.kts`), Room, OkHttp/WebSocket, Firebase Cloud Messaging.
- **Directory location:** `android-app/`
- **Prerequisites:** Android Studio (or Android SDK + JDK 17+) and Gradle.
- **Build instructions:**
  ```powershell
  cd android-app
  .\gradlew.bat assembleDebug
  ```
- **Installation instructions:** Install the generated debug APK onto an Android device or emulator via Android Studio or `adb install`.
- **Configuration requirements:** Copy `android-app/.env.example` to `android-app/.env` (or configure `CFIC_WEBSOCKET_URL`, `CFIC_API_KEY`, and `BASE_URL` as required by the build) and provide `google-services.json` for Firebase Cloud Messaging.

## Web Application

- **Overview:** VoiceShield Web dashboard and interactive demo for inspecting call risk reports, testing audio analysis endpoints, and viewing project documentation.
- **Technology stack:** React 19, TypeScript, Vite 6, Tailwind CSS v4, React Router v7, i18next.
- **Directory location:** `web-app/`
- **Prerequisites:** Node.js (v20+ recommended) and npm (or Bun).
- **Installation instructions:**
  ```bash
  cd web-app
  npm install
  ```
- **Development server command:** `npm run dev` (serves on port `3000`).
- **Production build command:** `npm run build` (outputs to `web-app/dist/`).
- **Environment configuration:** Copy `web-app/.env.example` to `web-app/.env` and set `VITE_API_BASE_URL` to your FastAPI backend URL.

## Project Architecture

The Android (`android-app/`) and Web (`web-app/`) applications act as clients to the FastAPI API Gateway (`api-gateway/`):
1. **Android Application:** Streams 16 kHz mono PCM audio over WebSocket (`/ws/analyze`) and queries REST endpoints (`/v1`, `/api/v1`) for call reports, device compatibility, and family notifications.
2. **Web Application:** Communicates with the FastAPI gateway over HTTPS (`VITE_API_BASE_URL`) for health checks, API key validation, and audio analysis.
3. **API Gateway & Orchestration:** Routes incoming audio to the Inference Orchestrator (`cloud-inference/orchestrator/`), which coordinates VoiceShield detection services (Language ID, ASR, PellaV2 acoustic deepfake scoring) and conversational fraud analysis (RIAS).

For integration details, see [docs/APP_INTEGRATION.md](docs/APP_INTEGRATION.md).
