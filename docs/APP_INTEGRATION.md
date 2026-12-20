# Application Integration Guide

This document records the integration of the Android and Web client applications into the main CFIC VoiceShield repository.

## Directory Structure

- `android-app/`: Complete Android application (Kotlin, Jetpack Compose, Gradle Kotlin DSL, Room, OkHttp/WebSocket, Firebase Cloud Messaging).
- `web-app/`: Complete Web application (React 19, TypeScript, Vite 6, Tailwind CSS v4, React Router v7, i18next).
- `api-gateway/`: FastAPI backend gateway and orchestration layer.
- `cloud-inference/`: VoiceShield ML inference services (deepfake detection, transcription, conversational fraud analysis).

## Excluded Files

The following generated, machine-specific, or sensitive files were excluded during integration and are ignored via `.gitignore`:

- **Android**: `.gradle/`, `build/`, `.idea/`, `.artifacts/`, `local.properties`, `*.apk`, `*.aab`
- **Web**: `node_modules/`, `dist/`, `build/`, `.next/`, `coverage/`, `.cache/`, `.env`, `.env.local`, `.env.*.local`
- **OS**: `.DS_Store`, `Thumbs.db`

## Configuration Requirements

- **Android (`android-app/.env.example`)**:
  - `CFIC_WEBSOCKET_URL`: WebSocket endpoint for real-time audio streaming (`/ws/analyze`).
  - `CFIC_API_KEY`: API key for authenticating with the CFIC API Gateway.
  - `BASE_URL`: Base HTTPS URL of the CFIC API Gateway.
- **Web (`web-app/.env.example`)**:
  - `VITE_API_BASE_URL`: Base HTTPS URL of the deployed FastAPI backend (defaults to `https://cfic-api.yuvatejasainadh.me` if unset).
