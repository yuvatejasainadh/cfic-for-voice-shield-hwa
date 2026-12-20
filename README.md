# CloudForge Intelligence Core (CFIC) × VoiceShield

### AI-Powered Voice Deepfake Detection and Conversational Fraud Analysis

**HackWithAditya 2026**

| Project Information | Details |
|---|---|
| Team ID | HWA26-DGAW |
| Team Name | Prompt Pirates |
| Project | CloudForge Intelligence Core × VoiceShield |
| Category | AI / Machine Learning / Cybersecurity |
| Architecture | Python, FastAPI, Microservices |
| Repository Branch | `main` |
| Audited Repository HEAD | `a92eb840f3ccd8cd16e93438deee786471fb3797` |
| Audit Reference Date | 20 December 2026 |

---

## 1. Project Overview

**CloudForge Intelligence Core (CFIC) × VoiceShield** is an AI-powered voice security platform designed to identify potential synthetic speech, voice impersonation, and conversational fraud.

Voice-based scams increasingly exploit trust, urgency, authority impersonation, and realistic synthetic voices. Detecting these threats requires more than speech recognition or a single deepfake classifier.

VoiceShield approaches this problem through two complementary analysis streams:

1. **Acoustic Analysis:** Examines audio characteristics to identify signals associated with synthetic or manipulated speech.
2. **Conversational Analysis:** Examines speech transcripts for suspicious requests, social-engineering patterns, and financial or credential-related manipulation.

The platform combines these analysis streams through a backend inference pipeline and exposes results through HTTP APIs and WebSocket-based audio streaming.

The repository includes:

- FastAPI backend and inference orchestration.
- PellaV2 acoustic deepfake detection service.
- Language identification and speech recognition service implementations.
- RIAS conversational fraud analysis.
- PostgreSQL persistence and Alembic migrations.
- Authentication, authorization, and audit functionality.
- Family contact and device management.
- User-scoped analysis reports.
- Notification dispatching and Firebase integration.
- Android application under `android-app/`.
- React/TypeScript Web application under `web-app/`.

> **Project status:** VoiceShield is a substantial backend prototype with integrated Android and Web application source code. Model accuracy, complete multilingual operation, client-side acceptance, production deployment, and several Phase 2 acceptance criteria still require further verification.

---

## 2. Problem Statement

Voice impersonation and conversational fraud can occur through phone calls, online meetings, voice messages, and other audio communication channels.

Traditional security systems often focus on known numbers, links, or textual indicators. They may not adequately address:

- AI-generated or manipulated voices.
- Voice impersonation and identity deception.
- Requests for OTPs, passwords, or financial credentials.
- Artificial urgency and intimidation.
- Fraudulent authority or trusted-person impersonation.
- Instructions to install remote-access applications.
- Multilingual social-engineering conversations.

VoiceShield aims to provide an additional layer of protection by analyzing both the audio signal and the meaning of the conversation.

### Project objectives

- Detect suspicious synthetic or manipulated speech.
- Identify the language of incoming audio.
- Convert supported speech into text.
- Analyze transcripts for conversational fraud indicators.
- Combine acoustic and semantic evidence.
- Support streaming audio analysis.
- Maintain user-scoped analysis reports.
- Support family contacts and registered devices.
- Provide a notification-dispatching mechanism.
- Apply authentication, authorization, validation, and audit controls.
- Provide Android and Web interfaces for interacting with the platform.

---

## 3. System Architecture

VoiceShield follows a modular microservice architecture with separate client applications, an API gateway, and inference services.

### High-level architecture

```mermaid
flowchart TD
    A["Android Application"] --> B["API Gateway"]
    C["Web Application"] --> B

    B["FastAPI API Gateway<br/>Port 8000"]
    B --> D["Inference Orchestrator<br/>Port 8200"]

    D --> E["PellaV2<br/>Port 8321"]
    D --> F["Language Identification<br/>Port 8301"]
    D --> G["ASR Services<br/>English / Hindi / Telugu"]
    D --> H["RIAS<br/>Conversational Risk Analysis"]

    B --> I[("PostgreSQL")]
    I --> J["User-Scoped Reports"]

    B --> K["Notification Dispatcher"]
    K --> L["Firebase Cloud Messaging"]

    B --> M["Cloudflare Tunnel"]
```

The diagram represents the intended code-level architecture. The current Docker Compose configuration does not deploy every model service shown. In particular, ASR and RIAS source code exists, but their containers are not defined in the audited Compose configuration.

### Main components

| Component | Responsibility |
|---|---|
| Android Application | Mobile client interface and backend communication |
| Web Application | Browser-based dashboard and analysis interface |
| API Gateway | HTTP APIs, WebSocket sessions, authentication, validation, and request handling |
| Inference Orchestrator | Coordinates acoustic and conversational inference |
| PellaV2 | Acoustic deepfake scoring |
| LID | Language identification |
| ASR | Speech-to-text transcription |
| RIAS | Transcript-based conversational risk analysis |
| PostgreSQL | Persistent application data |
| Notification Dispatcher | Notification queuing, dispatch, and recovery |
| Firebase Integration | Token verification and push-notification integration |
| Cloudflare Tunnel | External ingress to the gateway |

### Technology stack

| Layer | Technologies |
|---|---|
| Backend | Python, FastAPI |
| API Communication | HTTP, WebSocket |
| Deepfake Analysis | PyTorch-based PellaV2 service |
| Language Identification | Open-Vakgyata LID |
| Speech Recognition | Whisper and IndicConformer service code |
| Conversational Analysis | LLM-based RIAS |
| LLM Integration | Groq-compatible API integration |
| Database | PostgreSQL |
| Database Migrations | Alembic |
| Authentication | Firebase token verification, API-key authentication |
| Notifications | Firebase Cloud Messaging integration |
| Android | Kotlin, Jetpack Compose, Gradle Kotlin DSL |
| Web | React, TypeScript, Vite, Tailwind CSS |
| Deployment | Docker, Docker Compose |
| External Ingress | Cloudflare Tunnel |
| Testing | Pytest, integration tests, contract tests, benchmark scripts |

---

## 4. Audio Capture and Real-Time Streaming

VoiceShield includes server-side WebSocket handlers for streaming audio analysis.

### WebSocket endpoints

```text
/ws/analyze
/ws/v1/analyze
```

The unified WebSocket implementation supports:

- Audio metadata and chunk reception.
- PCM audio input.
- Audio accumulation and temporary spooling.
- Canonical audio-window buffering.
- Session-level processing.
- Progress and prediction events.
- Final analysis events.
- Mode-dependent processing behavior.

### Audio format

The documented canonical audio format is:

| Parameter | Value |
|---|---|
| Sample Rate | 16,000 Hz |
| Channels | Mono |
| Encoding | Signed 16-bit PCM |
| Default Analysis Window | 5 seconds |
| Bytes per 5-second Window | 160,000 bytes |

The current default five-second window must not be confused with a two-second processing-window acceptance target. The latter has not been demonstrated by the audited implementation.

### Streaming flow

```mermaid
sequenceDiagram
    participant Client
    participant Gateway
    participant Buffer
    participant Orchestrator
    participant Models

    Client->>Gateway: Connect WebSocket
    Client->>Gateway: Send audio metadata
    Client->>Gateway: Send PCM chunks
    Gateway->>Buffer: Accumulate and buffer audio
    Buffer->>Orchestrator: Submit completed window
    Orchestrator->>Models: Run inference
    Models-->>Orchestrator: Return predictions
    Orchestrator-->>Gateway: Analysis result
    Gateway-->>Client: Progress / prediction events
    Gateway-->>Client: Final analysis event
```

The repository contains backend streaming implementation and Android application source. Complete end-to-end microphone capture and real-device streaming acceptance still require validation.

---

## 5. PellaV2 – Acoustic Deepfake Detection

PellaV2 is the acoustic analysis component of VoiceShield.

It is designed to distinguish genuine speech from potentially synthetic or manipulated speech using learned audio representations.

### Implementation

The PellaV2 service includes:

- Model configuration.
- Audio preprocessing.
- Checkpoint-loading logic.
- Health and readiness endpoints.
- Prediction endpoints.
- Binary sigmoid-score output.
- INT8 calibration and quantized packaging support.

The documented architecture references a Wav2Vec2-BERT backbone.

### Model artifacts and reproducibility

The audited repository does not contain tracked model weights or checkpoints.

There is also an inconsistency across repository documentation concerning the exact PellaV2 variant:

- Some deployment documentation references K12 INT8.
- Other model documentation and forensic evidence refer to the original FP32 variant.

Consequently, the exact model checkpoint and deployment variant must be explicitly pinned before reporting a reproducible result.

The quantized benchmark artifact currently records:

```text
status: not_benchmarked
```

A checkpoint identifier or checksum alone does not establish model accuracy.

### Historical evaluation evidence

The following results are retained as historical benchmark evidence, not as verified current production performance.

| Evaluation Artifact | Samples | Recorded Results |
|---|---:|---|
| INT8 evaluation report | 120 | Accuracy: 47.50%, ROC-AUC: 0.5099 |
| Original FP32 evaluation report | 120 | Accuracy: 71.67%, ROC-AUC: 0.8483 |
| Expanded evaluation report | 240 | Accuracy: 66.67%, ROC-AUC: 0.7557 |
| Live spot check | 24 | Accuracy: 70.83%, Precision: 85.71%, Recall: 50% |
| Quantized packaging benchmark | 0 measured | `not_benchmarked` |

The separate EER evidence records:

| Model Artifact | Reported EER |
|---|---:|
| FP32 | 23.33% |
| INT8 | 51.67% |

The source artifacts also contain discrepancies in reported ROC-AUC values. For example, the FP32 evaluation report records 0.8483, while a separate derived artifact records 0.856. The INT8 values similarly differ between artifacts.

These results must be interpreted with their original evaluation protocols and model identities. The exact checkpoint and complete dataset are not available in the audited checkout, so the results cannot be fully reproduced from the repository alone.

**Important:** The available evidence does not establish that the project meets an EER target of 10% or less.

---

## 6. Language Identification and Speech Recognition

VoiceShield contains language identification and language-specific speech recognition service code.

### Language Identification

The LID component uses Open-Vakgyata language identification service code.

Its purpose is to identify the language of incoming audio and support downstream language routing.

### Supported ASR service code

| Language | Service Implementation |
|---|---|
| English | Whisper-based ASR service |
| Telugu | IndicConformer-based ASR service |
| Hindi | IndicConformer-based ASR service |

The orchestrator contains language-routing logic and clients for LID, ASR, PellaV2, and RIAS.

However, the current Compose configuration deploys only a subset of these services. Successful live readiness of all ASR services is therefore not established by the deployment evidence.

### Historical Telugu ASR benchmark

The available offline benchmark artifacts record:

| Metric | 100-item Evaluation |
|---|---:|
| Corpus WER | 25.27% |
| CER | 5.59% |
| Mean Latency | 0.893 seconds |
| P95 Latency | 1.435 seconds |
| Real-Time Factor | 0.103 |
| Peak RAM | 1,640 MB |

A separate 20-item whole-audio evaluation records:

| Metric | Result |
|---|---:|
| WER | 21.80% |
| CER | 5.91% |

These are offline Telugu benchmark results. They do not establish Hindi or English recognition accuracy, complete multilingual support, or end-to-end live streaming latency.

---

## 7. RIAS – Conversational Fraud Analysis

RIAS is the transcript-based risk analysis component.

It examines recognized speech and identifies language patterns associated with social engineering and conversational fraud.

### Risk indicators

The RIAS prompt and implementation cover patterns such as:

- Requests for OTPs or authentication credentials.
- Requests for passwords or sensitive information.
- Urgent financial pressure.
- Impersonation of trusted individuals or authorities.
- Intimidation and coercion.
- Suspicious financial instructions.
- Requests to install remote-access applications.

### Risk classification

RIAS uses three primary risk labels:

| Risk Level | Meaning |
|---|---|
| LOW | No strong fraud indicators identified |
| MEDIUM | Suspicious conversational indicators require attention |
| HIGH | Strong indicators of potential fraud or manipulation |

The implementation treats transcript content as untrusted input and includes handling for malformed model responses. Invalid or unusable outputs can be represented as `INCONCLUSIVE`.

### Historical RIAS evaluation

The available candidate-comparison report records an 81-text held-out evaluation.

| Metric | Recorded Result |
|---|---:|
| Evaluation Samples | 81 |
| Languages Represented | 10 |
| Accuracy | 95.06% |
| Macro F1 | 0.8873 |
| HIGH Recall | 1.0000 |
| HIGH Precision | 0.9524 |
| Mean Latency | 3,249.52 ms |
| P95 Latency | 4,601.04 ms |

This is text-only evaluation evidence. It is not equivalent to an evaluation of 40 complete scripted audio calls.

The evaluated candidate identity and current runtime model availability must also be verified before using these results as current deployment metrics.

### LLM integration configuration

The repository includes Groq-compatible LLM integration configuration.

Example configuration:

```env
CFIC_GROQ_API_KEY=YOUR_GROQ_API_KEY
CFIC_LLM_MODEL=openai/gpt-oss-20b
CFIC_LLM_BASE_URL=https://api.groq.com/openai/v1
CFIC_LLM_TIMEOUT_SECONDS=10.0
```

Use actual credentials through environment configuration. Never commit API keys or production secrets.

---

## 8. Combined Intelligence Pipeline

The core concept of VoiceShield is to combine acoustic evidence and conversational evidence instead of relying on a single detection mechanism.

```mermaid
flowchart TD
    A["Incoming Audio"] --> B["Audio Validation and Normalization"]
    B --> C["Audio Window Buffer"]
    C --> D["Inference Orchestrator"]

    D --> E["PellaV2 Acoustic Analysis"]
    D --> F["Language Identification"]

    F --> G["Language-Specific ASR"]
    G --> H["Transcript"]

    H --> I["RIAS Conversational Risk Analysis"]

    E --> J["Combined Analysis"]
    I --> J

    J --> K["Risk and Evidence Response"]
    K --> L["API / WebSocket Client"]
    K --> M["User-Scoped Report"]
```

### Analysis outputs

Depending on the analysis path and service availability, the system can produce:

- Acoustic prediction scores.
- Identified language.
- Speech transcript.
- Conversational risk classification.
- Risk indicators.
- Processing and session metadata.
- Combined analysis information.

The exact output depends on the services successfully configured and available at runtime.

A combined response should not be interpreted as proof that every model completed inference successfully. Service failures, unsupported languages, or inconclusive model outputs must be handled explicitly.

---

## 9. Alerts, Family Contacts, Devices, and Reports

The backend includes functionality for user-scoped reports, family contacts, registered devices, and notification dispatch.

### Family and device management

The API and persistence layers contain functionality for:

- Family contact management.
- Device registration.
- User-scoped ownership checks.
- Notification-related records.
- Report retrieval.
- User/session-associated analysis records.

### Notification infrastructure

The notification subsystem includes:

- Firebase Cloud Messaging integration.
- A logging notification provider.
- Notification dispatcher logic.
- Delivery-state records.
- Retry and recovery mechanisms.
- Database-backed dispatch state.

Recent backend development also includes dispatcher hardening and PostgreSQL integration-test work.

The existence of notification queueing and dispatch code does not independently prove successful delivery to a real device. Live delivery receipts and end-user notification behavior require separate validation.

### Report persistence

Analysis reports are persisted with user and session associations.

The report persistence helpers avoid storing raw audio, authentication tokens, and WebSocket tickets in report payloads.

However, streaming sessions can temporarily spool audio using in-memory or disk-backed temporary storage. Deployment-level retention, temporary-file cleanup, consent, and privacy behavior must be reviewed separately.

---

## 10. Backend APIs and WebSocket Interfaces

The FastAPI gateway exposes HTTP and WebSocket interfaces.

### Main interfaces

| Interface | Route / Port | Purpose |
|---|---|---|
| Health | `GET /health` | Gateway health |
| API Documentation | `GET /docs` | FastAPI documentation |
| Unified WebSocket | `/ws/analyze` | Audio streaming analysis |
| Legacy WebSocket | `/ws/v1/analyze` | Compatibility streaming endpoint |
| Versioned APIs | `/v1/*` | Versioned application APIs |
| Compatibility APIs | `/api/v1/*` | Compatibility application APIs |
| Orchestrator | `:8200` | Inference coordination |
| LID | `:8301` | Language identification |
| PellaV2 | `:8321` | Acoustic analysis |

The repository also contains source-level references to ASR service ports `8311–8313` and RIAS port `8331`. These ports should not be assumed to be active in the current Compose deployment.

### API functional areas

The gateway contains route groups for:

- Authentication and profile management.
- Deepfake detection.
- Conversational risk assessment.
- Combined analysis.
- Family contacts.
- Device registration.
- Notifications.
- Analysis reports.
- Compatibility routes.
- Administrative user operations.
- Audit-log access.

Exact request and response schemas should be obtained from the running FastAPI OpenAPI documentation.

---

## 11. Authentication, Security, and Database

Security and persistence are integrated into the backend architecture.

### Authentication and authorization

The codebase includes:

- API-key verification.
- Constant-time API-key comparison.
- Firebase bearer-token verification.
- Administrative authorization dependencies.
- WebSocket authentication and ticket handling.
- User-scoped route and report checks.
- Request identifiers.
- Input validation.
- Structured error handling.

### Rate limiting and concurrency

The gateway includes process-local sliding-window rate limiting and bounded concurrency controls.

The current in-memory rate limiter is process-local. It does not establish distributed rate-limit enforcement across multiple gateway replicas.

Redis configuration exists, but active Redis-backed rate-limiting integration is not established by the audited Compose configuration.

### PostgreSQL

PostgreSQL is used for persistent application data.

The database layer includes:

- ORM models.
- User and application records.
- Family and device records.
- Analysis reports.
- Notification records.
- Dispatcher delivery state.
- Audit-related records.

### Database migrations

The project uses Alembic migrations.

The project audit records seven migration revisions. Recent development also includes dispatcher hardening and migration-related PostgreSQL integration testing.

### Security considerations

Before production deployment:

- Replace every placeholder password and API key.
- Use a secure PostgreSQL password.
- Protect Firebase credentials.
- Configure HTTPS/WSS ingress.
- Restrict administrative routes.
- Validate WebSocket authentication.
- Review log redaction.
- Review temporary audio-spool cleanup.
- Verify user ownership checks.
- Configure distributed rate limiting if deploying multiple gateway replicas.
- Store secrets outside source control.

---

## 12. Current Docker Deployment Topology

The current audited Docker Compose configuration defines a smaller deployment topology than the complete code-level target architecture.

| Service | Port | Role |
|---|---:|---|
| API Gateway | 8000 | HTTP and WebSocket entry point |
| Inference Orchestrator | 8200 | Inference coordination |
| LID | 8301 | Language identification |
| PellaV2 | 8321 | Acoustic deepfake analysis |
| PostgreSQL | Configured internally | Persistent storage |
| Cloudflare Tunnel | Outbound connection | External ingress |

ASR and RIAS source trees exist, but their containers are not defined in the current audited Compose file.

Therefore, a complete deployment requires the necessary model services and their dependencies to be configured and made available.

### Deployment architecture

```mermaid
flowchart LR
    A["External Client"] --> B["Cloudflare Tunnel"]
    B --> C["API Gateway :8000"]
    C --> D["Orchestrator :8200"]

    D --> E["LID :8301"]
    D --> F["PellaV2 :8321"]

    C --> G[("PostgreSQL")]
    C --> H["Notification Dispatcher"]
    H --> I["FCM"]
```

---

## 13. Android Application

The Android application is maintained under `android-app/`.

### Overview

The Android client is intended to provide mobile access to VoiceShield functionality, including audio analysis, backend communication, and user-facing security workflows.

### Technology stack

| Technology | Purpose |
|---|---|
| Kotlin | Application development |
| Jetpack Compose | UI development |
| Gradle Kotlin DSL | Build configuration |
| Room | Local persistence |
| OkHttp / WebSocket | Backend communication |
| Firebase Cloud Messaging | Push-notification integration |

### Directory

```text
android-app/
```

### Prerequisites

- Android Studio.
- Android SDK.
- JDK 17 or compatible configured JDK.
- Gradle build environment.

### Build instructions

From the repository root:

```powershell
cd android-app
.\gradlew.bat assembleDebug
```

If the Gradle wrapper is unavailable, install/configure Gradle or restore the required wrapper files before building.

### Installation

When a debug APK is successfully generated, install it on an Android device or emulator using Android Studio or:

```bash
adb install app/build/outputs/apk/debug/app-debug.apk
```

The APK path depends on the Android module configuration.

### Configuration

Review `android-app/.env.example` and the application configuration before running the client.

Representative configuration variables include:

```env
CFIC_WEBSOCKET_URL=YOUR_WEBSOCKET_URL
CFIC_API_KEY=YOUR_API_KEY
BASE_URL=YOUR_API_BASE_URL
```

Firebase-dependent functionality may also require a valid `google-services.json`.

Do not commit private Firebase credentials, production API keys, or local environment files.

**Validation note:** Android build and device-level acceptance must be verified in an environment with the required Android SDK and Gradle tooling.

---

## 14. Web Application

The Web application is maintained under `web-app/`.

### Overview

The Web application provides a browser-based interface for interacting with the VoiceShield backend and its analysis functionality.

### Technology stack

| Technology | Purpose |
|---|---|
| React 19 | UI framework |
| TypeScript | Type-safe application development |
| Vite 6 | Development server and build tooling |
| Tailwind CSS v4 | Styling |
| React Router v7 | Client-side routing |
| i18next | Internationalization |

### Directory

```text
web-app/
```

### Prerequisites

- Node.js 20 or later recommended.
- npm or Bun.

### Installation

```bash
cd web-app
npm install
```

### Development server

```bash
npm run dev
```

The configured development server uses port `3000`.

### Type checking

```bash
npm run lint
```

The current script runs TypeScript checking using:

```bash
tsc --noEmit
```

### Production build

```bash
npm run build
```

The generated production assets are written to:

```text
web-app/dist/
```

### Environment configuration

Copy the example environment file:

```bash
cp .env.example .env
```

Configure the backend URL:

```env
VITE_API_BASE_URL=https://YOUR_API_GATEWAY_URL
```

The Web application uses the configured API base URL to communicate with the FastAPI gateway.

Review API-key handling and all client-exposed environment variables before deployment. Vite variables prefixed with `VITE_` are exposed to browser code and must never contain private secrets.

### Validation note

Previous integration validation recorded:

- Dependency installation completed.
- TypeScript checking passed with zero errors.
- Production build was blocked by Windows Application Control when loading the native Rollup module.

A successful production build must be independently confirmed before deployment.

---

## 15. Combined Client and Backend Architecture

The Android and Web applications act as clients to the FastAPI API Gateway.

```mermaid
flowchart TD
    A["Android Application<br/>Kotlin / Jetpack Compose"]
    B["Web Application<br/>React / TypeScript"]

    C["FastAPI API Gateway<br/>HTTP / WebSocket"]
    D["Inference Orchestrator"]

    E["PellaV2"]
    F["LID"]
    G["ASR"]
    H["RIAS"]

    I[("PostgreSQL")]
    J["Notification Dispatcher"]
    K["Firebase Cloud Messaging"]

    A --> C
    B --> C

    C --> D
    D --> E
    D --> F
    D --> G
    D --> H

    C --> I
    C --> J
    J --> K
```

### Client responsibilities

**Android Application**

- Mobile application interface.
- Backend communication.
- WebSocket integration for streaming workflows.
- Device-related functionality.
- User-facing analysis and report workflows.

**Web Application**

- Browser-based interface.
- Backend HTTP communication.
- Analysis and report interaction.
- Dashboard and application navigation.

**Backend**

- Authentication and authorization.
- Audio processing and inference orchestration.
- Deepfake and conversational analysis.
- Report persistence.
- Family and device management.
- Notification dispatch.

The presence of source code and integration configuration does not independently establish successful operation of every end-to-end workflow.

For additional integration information, see [`docs/APP_INTEGRATION.md`](docs/APP_INTEGRATION.md).

---

## 16. Environment Configuration

Create a local environment file using the supplied example:

```bash
cp .env.example .env
```

The following are representative configuration variable families. The actual `.env.example` and Compose files are the source of truth for the complete configuration.

```env
# Gateway
CFIC_API_KEY=REPLACE_WITH_SECURE_API_KEY

# Firebase
CFIC_FIREBASE_PROJECT_ID=YOUR_FIREBASE_PROJECT_ID
CFIC_FIREBASE_CREDENTIALS_PATH=/path/to/firebase-credentials.json
CFIC_FCM_ENABLED=false
CFIC_FCM_TOKEN_ENCRYPTION_KEY=REPLACE_WITH_SECURE_KEY

# PostgreSQL
POSTGRES_DB=cfic
POSTGRES_USER=cfic
POSTGRES_PASSWORD=REPLACE_WITH_SECURE_PASSWORD
CFIC_DATABASE_URL=YOUR_DATABASE_URL

# LLM integration
CFIC_GROQ_API_KEY=YOUR_GROQ_API_KEY
CFIC_LLM_MODEL=openai/gpt-oss-20b
CFIC_LLM_BASE_URL=https://api.groq.com/openai/v1
CFIC_LLM_TIMEOUT_SECONDS=10.0

# ASR
CFIC_ASR_API_MODEL=whisper-large-v3-turbo

# Cloudflare
CLOUDFLARE_TUNNEL_TOKEN=YOUR_TUNNEL_TOKEN
```

**Important:**

- These values are examples, not production credentials.
- Variable availability and names must be checked against the current `.env.example` and service configuration.
- Do not commit `.env` files, Firebase service-account credentials, API keys, or encryption keys.
- Replace insecure default database credentials before deployment.
- Do not expose private API keys through browser-side configuration.

---

## 17. Local Setup

### Prerequisites

- Git.
- Python compatible with the project configuration.
- Docker.
- Docker Compose.
- PostgreSQL-compatible configuration.
- Required model artifacts.
- External API credentials where applicable.
- Firebase credentials when using Firebase-dependent features.
- Cloudflare Tunnel token when using the configured external ingress.

### Clone the repository

```bash
git clone https://github.com/yuvatejasainadh/cfic-for-voice-shield-hwa.git
cd cfic-for-voice-shield-hwa
```

### Configure environment variables

```bash
cp .env.example .env
```

Edit `.env` and supply the required credentials and service configuration.

### Build and start configured services

```bash
docker compose up --build
```

Run in detached mode:

```bash
docker compose up --build -d
```

### Inspect service status

```bash
docker compose ps
```

### View logs

```bash
docker compose logs -f
```

### Stop services

```bash
docker compose down
```

The above commands describe the repository-documented setup path. A successful complete deployment was not independently established in the project audit. Additional Compose configuration may be required to deploy all ASR and RIAS services.

---

## 18. Testing and Evaluation

The repository contains multiple categories of tests and evaluation artifacts.

### Test coverage areas

| Area | Available Artifacts |
|---|---|
| API Gateway | Unit, integration, and contract tests |
| WebSocket | Streaming and contract tests |
| Orchestrator | Inference orchestration tests |
| PellaV2 | Model and evaluation tests |
| ASR | Offline benchmark scripts and reports |
| RIAS | Candidate-comparison and evaluation artifacts |
| PostgreSQL | Database integration tests |
| Notifications | Dispatcher recovery and delivery-state tests |
| Deployment | Docker and end-to-end scripts |

### Running tests

The repository includes platform-specific test scripts.

Windows:

```powershell
scripts\run_tests.bat
```

Linux / macOS:

```bash
bash scripts/run_tests.sh
```

Individual tests can also be run using Pytest:

```bash
pytest
```

The exact test selection and environment requirements should be checked in the repository test configuration.

### Recent backend validation work

Recent development activity includes:

- API analysis and RIAS-related updates.
- Notification dispatcher hardening.
- Database migration work.
- PostgreSQL integration-test additions.
- Dispatcher recovery validation.
- Repository and API regression checks.

Test results must be associated with the exact commit and environment in which they were executed.

### Test execution limitations

The project audit recorded a full Pytest collection attempt with 20 collection errors and zero tests executed:

- 19 SQLAlchemy Cython DLL import failures attributed to Windows application-control restrictions.
- One broken RIAS assessor import.

The audit environment could not execute a new test run. Historical test scripts record successful checks, but some use legacy model identifiers and do not constitute a clean current end-to-end validation.

Recent development activity also records successful PostgreSQL integration-test work. Those results should be distinguished from the earlier failed full-suite collection attempt.

---

## 19. Phase 2 Requirement Traceability

The following table summarizes the current implementation and evidence status.

The official Phase 2 requirements PDF was not present in the audited checkout, so this is a best-effort mapping of the R1–R5 and NFR labels rather than a quotation of the official acceptance wording.

| Requirement | Scope | Implementation Evidence | Current Evidence Status |
|---|---|---|---|
| R1 | Deepfake Detection | PellaV2 service, model configuration, gateway integration, audio segmentation | PARTIAL |
| R2 | Conversational Fraud Detection | LID, ASR, RIAS, risk indicators, structured analysis | PARTIAL |
| R3 | Alerts and Reports | Family contacts, devices, reports, FCM integration, dispatcher and recovery logic | PARTIAL |
| R4 | Security and Reliability | Authentication, authorization, API keys, validation, rate limiting, audit models | PARTIAL |
| R5 | Multilingual Accessible UX | Backend language-specific service code and integrated client source; acceptance evidence incomplete | NOT VERIFIED |
| NFR | Testing and Performance | Test suites, evaluation artifacts, scripts, Docker configuration | PARTIAL |

### R1 – Deepfake Detection

Implemented:

- PellaV2 service structure.
- Model preprocessing and checkpoint-loading logic.
- Prediction interface.
- Audio-window processing.
- Orchestrator integration.

Still requiring evidence:

- Reproducible checkpoint and dataset identity.
- Verified EER target.
- Exact deployed model variant.
- Two-second streaming-window acceptance.
- Complete language and audio-condition validation.

### R2 – Conversational Fraud Detection

Implemented:

- Language identification source.
- English, Hindi, and Telugu ASR service source.
- Language-routing logic.
- RIAS risk-classification prompt and response handling.
- Fraud-related conversational indicators.

Still requiring evidence:

- Full live service readiness.
- End-to-end multilingual validation.
- Complete scripted audio-call evaluation.
- Verified alert and analysis latency.
- Language-wise accuracy and fairness evaluation.

### R3 – Alerts and Reports

Implemented:

- Family contact APIs.
- Device registration functionality.
- User-scoped reports.
- FCM integration.
- Notification dispatcher.
- Delivery-state persistence.
- Retry and recovery mechanisms.
- Database migration and integration-test work.

Still requiring evidence:

- Real-device notification delivery.
- Confirmed delivery timing.
- End-to-end recovery under real provider failures.
- Complete privacy and retention verification.

### R4 – Security and Reliability

Implemented:

- API-key authentication.
- Firebase token verification.
- Administrative authorization dependencies.
- Input validation.
- Request identifiers.
- Audit-related persistence.
- Bounded concurrency.
- Process-local rate limiting.

Still requiring evidence:

- Current full security regression run.
- Distributed rate limiting.
- Production deployment verification.
- Sustained load and resilience testing.

### R5 – Multilingual Accessible UX

Android and Web application source code is included in the repository.

However, complete acceptance evidence is still needed to verify:

- Client-side microphone capture.
- Onboarding.
- Language selection.
- Accessibility.
- Responsive layouts.
- User-facing multilingual localization.
- End-to-end multilingual audio analysis.

R5 must therefore remain **NOT VERIFIED** until the client implementation and acceptance evidence are available.

---

## 20. Performance and Non-Functional Requirements

The project contains historical model, ASR, RIAS, and end-to-end evaluation artifacts.

These measurements belong to their individual evaluation protocols and must not be presented as one unified production benchmark.

### Known evidence

| Component | Historical Evidence |
|---|---|
| PellaV2 FP32 | EER artifact records 23.33% |
| PellaV2 INT8 | EER artifact records 51.67% |
| Telugu ASR | 100-item corpus WER of 25.27% |
| Telugu ASR | Mean offline latency of 0.893 seconds |
| RIAS | 81-text evaluation accuracy of 95.06% |
| RIAS | Mean recorded latency of approximately 3.25 seconds |

### Performance limitations

The following have not been established by the available evidence:

- Production-grade deepfake detection accuracy.
- EER of 10% or lower.
- Consistent end-to-end latency below three seconds.
- Confirmed alert delivery within three seconds.
- Successful 40-scripted-call audio evaluation.
- Complete multilingual validation.
- Sustained concurrent-user capacity.
- Current deployment-wide resource consumption.
- Verified production availability.

Historical end-to-end results contain legacy model identifiers and should not be used as current performance claims.

---

## 21. Privacy and Data Handling

VoiceShield handles potentially sensitive audio, transcripts, authentication data, and user reports.

The backend includes report-persistence helpers designed to avoid storing raw audio, authentication tokens, and WebSocket tickets in persisted report payloads.

However, streaming sessions can temporarily spool audio using memory or disk-backed temporary storage.

A complete privacy assessment must consider:

- Audio buffering and temporary spooling.
- Temporary-file cleanup.
- Application and infrastructure logs.
- Transcript handling.
- Report retention.
- User consent.
- Device and family-contact data.
- Notification-token protection.
- Access control and ownership checks.
- Backup and database retention policies.

A `not_stored` metadata field alone is not sufficient evidence that audio is never retained by buffers, logs, temporary files, or infrastructure.

---

## 22. Repository Structure

The following is a conceptual overview of the main repository areas. Individual paths and filenames may evolve.

```text
CFIC-VoiceShield/
│
├── api-gateway/
│   ├── app/
│   │   ├── api/
│   │   │   └── routes/
│   │   ├── core/
│   │   ├── db/
│   │   ├── orchestration/
│   │   └── services/
│   │
│   ├── alembic/
│   │   └── versions/
│   │
│   └── tests/
│       ├── unit/
│       ├── integration/
│       └── contracts/
│
├── cloud-inference/
│   ├── orchestrator/
│   │   └── app/
│   │
│   ├── models/
│   │   ├── pellav2/
│   │   ├── lid/
│   │   ├── asr/
│   │   └── rias/
│   │
│   └── shared/
│       └── contracts/
│
├── android-app/
│   ├── app/
│   ├── gradle/
│   └── build.gradle.kts
│
├── web-app/
│   ├── public/
│   ├── src/
│   ├── package.json
│   └── vite.config.ts
│
├── notification_providers/
│
├── benchmark/
│
├── cfic-asr-benchmark/
│
├── scripts/
│
├── docs/
│   ├── architecture/
│   ├── security/
│   ├── validation/
│   └── APP_INTEGRATION.md
│
├── docker-compose.yml
├── .env.example
├── pyproject.toml
└── README.md
```

Model weights and external datasets may need to be downloaded or configured separately. The audited repository does not contain the model checkpoints required for fully reproducible inference.

---

## 23. Current Implementation Status

| Capability | Status |
|---|---|
| FastAPI gateway | Implemented in source |
| HTTP API routes | Implemented in source |
| WebSocket streaming | Implemented in source |
| Five-second audio-window buffering | Implemented in source |
| Inference orchestrator | Implemented in source |
| PellaV2 service | Implemented in source; checkpoint unavailable in checkout |
| LID service | Implemented in source |
| English ASR service | Implemented in source |
| Telugu ASR service | Implemented in source |
| Hindi ASR service | Implemented in source |
| RIAS service | Implemented in source |
| Full ASR/RIAS Compose deployment | Not present in audited Compose |
| PostgreSQL persistence | Implemented |
| Alembic migrations | Implemented |
| Authentication and authorization | Implemented in source |
| Family contact APIs | Implemented in source |
| Device registration | Implemented in source |
| User-scoped reports | Implemented in source |
| Notification dispatcher | Implemented in source |
| Notification recovery logic | Implemented in source |
| Real-device notification delivery | Not verified |
| Production model accuracy | Not verified |
| Android application source | Integrated |
| Web application source | Integrated |
| Android device-level acceptance | Not verified |
| Web end-to-end acceptance | Not verified |
| Full multilingual UX | Not verified |
| Complete Phase 2 acceptance | Not verified |

---

## 24. Future Development Roadmap

### Model and inference improvements

- Pin the exact PellaV2 checkpoint and model configuration.
- Restore reproducible model-weight availability.
- Resolve benchmark-report discrepancies.
- Improve acoustic model performance.
- Complete independent held-out evaluation.
- Validate false-positive and false-negative behavior.
- Evaluate supported languages and recording conditions.

### Streaming improvements

- Validate shorter audio-window processing.
- Improve streaming inference latency.
- Add robust session recovery.
- Validate audio normalization and segmentation.
- Measure sustained concurrent-user performance.

### Conversational intelligence

- Complete multilingual ASR validation.
- Expand scripted fraud-conversation evaluation.
- Improve RIAS confidence and inconclusive handling.
- Evaluate language-wise risk classification.
- Validate the complete audio-to-risk pipeline.

### Notifications and privacy

- Perform real-device FCM delivery tests.
- Verify retry and recovery behavior.
- Validate delivery timing.
- Complete temporary audio-spool cleanup testing.
- Establish retention and consent policies.

### Security and reliability

- Run the complete test suite in a reproducible environment.
- Resolve test collection failures.
- Validate authorization and ownership boundaries.
- Add distributed rate limiting where required.
- Perform load and failure-recovery testing.
- Verify deployment health and service dependencies.

### Client experience

- Validate Android microphone capture and streaming.
- Complete Web dashboard and API integration testing.
- Verify multilingual user-facing flows.
- Validate accessibility and responsive behavior.
- Test onboarding and report presentation.
- Verify real-device notifications and report synchronization.

---

## 25. Conclusion

CloudForge Intelligence Core × VoiceShield brings together acoustic deepfake analysis, language identification, speech recognition, conversational fraud classification, and backend security infrastructure.

The project demonstrates substantial implementation across:

- Real-time WebSocket audio processing.
- Inference orchestration.
- PellaV2 acoustic analysis.
- Multilingual ASR service code.
- Transcript-based conversational risk analysis.
- Authentication and authorization.
- PostgreSQL persistence.
- Family contacts and device management.
- User-scoped reports.
- Notification dispatch and recovery.
- Android and Web application integration.

The current evidence supports describing VoiceShield as a **substantial backend prototype with integrated client application source code and partial Phase 2 implementation**.

Further work is required to establish reproducible model performance, complete multilingual end-to-end operation, full deployment readiness, real-device notification delivery, and client-side acceptance.

The project prioritizes evidence-based validation rather than claiming unverified accuracy, latency, or production-readiness results.

---

## 26. Team Information

| Field | Value |
|---|---|
| Team ID | HWA26-DGAW |
| Team Name | Prompt Pirates |
| Event | HackWithAditya 2026 |
| Project | CloudForge Intelligence Core × VoiceShield |

---

## 27. Documentation and Evidence

Important project evidence and implementation references include:

- `docker-compose.yml`
- `.env.example`
- `pyproject.toml`
- `docs/R1_R2_PHASE2_VALIDATION_AUDIT.md`
- `docs/R1_MODEL_FORENSIC_VALIDATION_REPORT.md`
- `docs/WEBSOCKET_STREAMING.md`
- `docs/architecture/`
- `docs/security/security-and-auth.md`
- `docs/APP_INTEGRATION.md`
- `api-gateway/app/`
- `api-gateway/alembic/`
- `api-gateway/tests/`
- `cloud-inference/orchestrator/`
- `cloud-inference/models/`
- `benchmark/`
- `cfic-asr-benchmark/outputs/results/`
- `cloud-inference/llm-evaluation/results/`
- `scripts/e2e_results.json`

For accurate reproduction, use the exact repository commit, model checkpoint, dataset version, environment configuration, and evaluation protocol associated with each reported result.

---

**CloudForge Intelligence Core × VoiceShield**

**Team ID:** HWA26-DGAW  
**Team Name:** Prompt Pirates  
**HackWithAditya 2026**
