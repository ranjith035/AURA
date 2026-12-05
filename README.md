# AURA — Autonomous User-centric Runtime Assistant

> An offline-first, Android-native personal AI agent with on-device inference, persistent memory, background tasks, and permissioned local tools.

## Features (v0.1 MVP)

- **100% Offline-First Core**: No `INTERNET` permission in `AndroidManifest.xml`; chat, tool calling, notes, reminders, document search, and memory all run locally.
- **Model-Independent Runtime (`ModelProvider`)**: Clean inference abstraction (`load`, `unload`, `stream`, `cancel`, `capabilities`) with a built-in deterministic offline provider and SAF local model import with SHA-256 verification.
- **Bounded, Observable Agent Loop (`AgentRuntime`)**:
  - Enforces step, tool-call, and wall-clock limits.
  - Validates all model-proposed tool arguments against strict JSON schemas (`ToolSchemaValidator`).
  - Evaluates capability permissions and risk tiers (`PolicyEngine`) outside the LLM.
  - Pauses for explicit human approval (`AWAITING_APPROVAL`) on destructive actions (`notes.delete`, `reminders.cancel`).
- **Initial Local Tools**:
  - **Notes**: `notes.create`, `notes.search`, `notes.get`, `notes.update`, `notes.delete`
  - **Reminders**: `reminders.create`, `reminders.list`, `reminders.complete`, `reminders.cancel` (persisted in Room + scheduled via `WorkManager` + `BootReceiver` reboot reconciliation)
  - **Documents (SAF)**: `files.list_selected`, `files.search`, `files.extract_text`, `files.summarize` with `PromptInjectionGuard`
- **Inspectable Memory & Execution Trace**: Room + SQLite FTS4 memory inspector with pin, mark-incorrect, delete, and JSON export controls.
- **Stage 1 Voice**: Push-to-talk `SpeechRecognizer` (displays recognized text before execution) and `TextToSpeech` with interrupt controls.

## Architecture

```text
:app          Jetpack Compose UI · Voice · WorkManager · Notifications · SAF
  │
  ▼
:core:domain  AgentRuntime · ModelProvider · ToolRegistry · PolicyEngine · PromptInjectionGuard
  ▲
  │
:core:data    Room (SQLite + FTS4) · Repositories · DataStore Preferences · SHA-256 Verifier
```

## Building and Running

1. Open `AURA_Mobile` in Android Studio (or build via Gradle with JDK 17 and Android SDK 35).
2. Run unit tests:
   ```powershell
   ./gradlew :core:domain:test
   ```
3. Build debug APK:
   ```powershell
   ./gradlew :app:assembleDebug
   ```

## Security & Privacy Model

- Retrieved documents are wrapped as untrusted data (`<<<UNTRUSTED_DOCUMENT_DATA>>>`) and scanned for prompt-injection patterns.
- Financial/security-sensitive actions are denied in MVP; destructive actions always require explicit user confirmation.
- Users can toggle individual capabilities (`notes.*`, `reminders.*`, `files.*`), export chat/memory JSON, and clear history at any time.

## License

Apache-2.0 (see [LICENSE](LICENSE)).
