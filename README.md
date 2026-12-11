# AURA — Autonomous User-centric Runtime Assistant

> **A privacy-first, offline-first Android personal AI agent with on-device multimodal LLM inference (Gemma 4 E2B & Gemma 3 1B), persistent FTS4 memory, background task recovery, declarative skills, and permissioned phone automation.**

[![Platform](https://img.shields.io/badge/Platform-Android%20(API%2026%2B)-3DDC84?style=flat-square&logo=android&logoColor=white)](https://developer.android.com/)
[![Language](https://img.shields.io/badge/Kotlin-2.3.0-7F52FF?style=flat-square&logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![UI](https://img.shields.io/badge/UI-Jetpack%20Compose%20(Material%203)-4285F4?style=flat-square&logo=jetpackcompose&logoColor=white)](https://developer.android.com/compose)
[![Inference](https://img.shields.io/badge/On--Device%20AI-LiteRT--LM%20%7C%20MediaPipe-FF6F00?style=flat-square)](https://ai.google.dev/edge/litert)
[![License](https://img.shields.io/badge/License-Apache%202.0-blue.svg?style=flat-square)](LICENSE)

---

## About

**AURA** (**A**utonomous **U**ser-centric **R**untime **A**ssistant) is an open-source, privacy-first personal AI agent built natively for Android in Kotlin and Jetpack Compose. It is designed around a simple promise: **your assistant should run on your own device, respect explicit permissions, survive Android background limits, and never hide what it is doing.**

- **Repository**: [github.com/ranjith035/AURA](https://github.com/ranjith035/AURA)
- **Architecture**: Clean multi-module Kotlin (`:app`, `:core:domain`, `:core:data`) with model-independent `ModelProvider` orchestration
- **On-Device Runtimes**: LiteRT-LM (`.litertlm`, multimodal vision + text) & MediaPipe GenAI (`.task` / `.bin`)
- **License**: Apache-2.0

---

## Why AURA?

Most mobile AI apps are thin cloud chat wrappers. **AURA** brings a **Hermes-style autonomous agent runtime** directly onto your Android phone—running locally with deterministic policy enforcement, persistent execution checkpoints, and human-in-the-loop approvals.

> *Tell your phone what you want in natural language, voice, or an attached screenshot. AURA plans the work, checks permissions, asks for approval on sensitive actions, executes tools locally or in the background, remembers your preferences, and shows a transparent execution trace.*

---

## Key Capabilities

### 1. Dual On-Device LLM Runtimes & Multimodal Vision
- **LiteRT-LM (`litertlm-android:0.18.0`)**: Runs quantized **`.litertlm`** models such as **Gemma 4 E2B** (`gemma-4-E2B-it.litertlm`), including **multimodal image & screenshot understanding** (`Content.ImageFile` with `visionBackend`).
- **MediaPipe GenAI (`tasks-genai:0.10.35`)**: Runs quantized **`.task` / `.bin`** models such as **Gemma 3 1B** (`Gemma3-1B-IT_multi-prefill-seq_q8_ekv2048.task`).
- **Built-in Offline Fallback**: Deterministic `LocalHeuristicModelProvider` works out of the box without downloading weights.
- **Model Management**: SAF import with single-pass **SHA-256 checksum verification**, live cold-start, TTFT, and `tok/s` telemetry, plus a **15–20 line Custom System Prompt** editor in Settings.

### 2. Bounded Autonomous Agent Runtime & Crash Recovery (P0)
- **Observable ReAct Loop (`AgentRuntime`)**: Enforces step (`8`), tool-call (`6`), retry (`2`), and wall-clock (`120s`) limits, with duplicate-tool-call loop prevention and strict JSON/schema validation (`ToolSchemaValidator`).
- **Checkpoint Persistence (`TaskCheckpoint`)**: Serializes `lastToolName`, `lastToolResultText`, `executedCalls`, and `imagePath` to Room (`tasks.checkpointJson`) after every step so interrupted tasks can be **Resumed** from the exact step.
- **Background Execution (`AgentTaskWorker`)**: Queue any prompt or skill via `WorkManager` (`ScheduleSend` button in Chat or **Run in Background** in Tasks)—executes even when AURA is closed and posts completion/approval notifications.

### 3. Local Tools, Real PDF Extraction & App Integration (P1)
- **Notes**: `notes.create`, `notes.search`, `notes.get`, `notes.update`, `notes.delete` (requires approval).
- **Reminders**: `reminders.create`, `reminders.list`, `reminders.complete`, `reminders.cancel` — backed by Room, `WorkManager`, and `BootReceiver` reboot reconciliation.
- **Documents (SAF + PdfBox)**: `files.list_selected`, `files.search`, `files.extract_text`, `files.summarize` — real offline PDF text extraction (`pdfbox-android`) via Storage Access Framework.
- **Android App & Intent Integration**: `apps.list`, `apps.launch`, `intents.open_url`, `intents.maps_search`, `intents.create_calendar_event`, `intents.share_text` (approval-gated).
- **Accessibility UI Bridge (Opt-In)**: `AuraAccessibilityService` exposes `screen.read_hierarchy` (labels, `viewId`, bounds, and `(centerX, centerY)` coordinates), `screen.tap`, and `screen.click_text` (approval-gated, redacts `isPassword` fields).
- **Online Web Tools (OFF by Default)**: `web.search` and `web.fetch` with `PromptInjectionGuard`, deterministically blocked by `PolicyEngine` unless explicitly enabled in Settings.

### 4. Declarative Skills System (`SKILL.md` & JSON)
- **Built-in Hero Skills**:
  - `document-expiry-reminder`: Inspects selected PDFs/docs → extracts expiry date → requests user confirmation → schedules reminder.
  - `morning-briefing`: Aggregates active reminders, recent notes, and pinned memories into an executive briefing note.
  - `app-screen-inspector`: Launches a target app and captures its live UI tree & `(x, y)` coordinates.
- **Custom Skill Loading**: Import your own `SKILL.md` or `.json` workflows in **Tasks → Skills** (`Load Skill`) and run them on-demand or in the background.

### 5. Voice-First Experience, Memory Inspector & Polished UI
- **Hands-Free Voice**: Push-to-talk Android `SpeechRecognizer` auto-sends recognized commands and automatically speaks replies via `TextToSpeech` with interrupt controls.
- **FTS4 Long-Term Memory**: Room + SQLite FTS4 retrieval (`RoomMemoryRepository`), proactive preference detection (`MemoryExtractor`) with 1-tap **"Remember this preference?"** cards, plus pin, mark-incorrect, delete, and JSON export.
- **Light, Dark & System Themes**: Dedicated Material 3 palettes with Executive Telemetry & Governance metrics in **Tasks → Trace**.

---

## Architecture

```text
┌─────────────────────────────────────────────────────────────────┐
│                    :app (Android & Compose UI)                  │
│  Chat · Tasks/Skills · Memory Inspector · Settings · Voice      │
│  WorkManager (AgentTaskWorker / ReminderWorker) · BootReceiver  │
│  LiteRtLmModelProvider · MediaPipeGemmaProvider · PdfBox · SAF  │
│  AndroidAppLauncherBridge · AuraAccessibilityService · WebClient│
└───────────────────────────────┬─────────────────────────────────┘
                                │
┌───────────────────────────────▼─────────────────────────────────┐
│                  :core:domain (Pure Kotlin/JVM)                 │
│  AgentRuntime · TaskCheckpoint · SkillRunner · SkillParser      │
│  ModelProvider · ToolRegistry · ToolSchemaValidator             │
│  PolicyEngine · PromptInjectionGuard · MemoryExtractor          │
└───────────────────────────────▲─────────────────────────────────┘
                                │
┌───────────────────────────────┴─────────────────────────────────┐
│                  :core:data (Room + DataStore)                  │
│  SQLite + FTS4 · Repositories · AuraPreferences · SHA-256       │
└─────────────────────────────────────────────────────────────────┘
```

---

## Security & Privacy Model

1. **Offline-First & Opt-In Network**: `Online Web Tools` is **OFF by default**—when off, `PolicyEngine` strips `Capability.WEB_ACCESS` and denies all `web.*` calls.
2. **Risk-Tiered Policy Enforcement**:
   - `READ_ONLY` / `REVERSIBLE_WRITE`: Allowed when capability is granted (writes can optionally require approval in Settings).
   - `EXTERNAL_COMMUNICATION` / `DESTRUCTIVE`: Always pauses for explicit human approval (`AWAITING_APPROVAL`).
   - `FINANCIAL_SECURITY`: Blocked in MVP.
3. **Prompt-Injection Defense**: Document and web contents are wrapped with `<<<UNTRUSTED_DOCUMENT_DATA>>>` markers and scanned by `PromptInjectionGuard`.
4. **Accessibility Boundaries**: Disabled until enabled by the user in Android Settings; password fields (`isPassword`) are never read, and UI taps/clicks require explicit approval.

---

## Supported Models

| Model | Format | Runtime | Notes |
| :--- | :--- | :--- | :--- |
| **Gemma 4 E2B** (`gemma-4-E2B-it.litertlm`) | `.litertlm` | LiteRT-LM (`0.18.0`) | Multimodal text + image/screenshot vision |
| **Gemma 3 1B IT** (`Gemma3-1B-IT_*_q8_ekv2048.task`) | `.task` | MediaPipe GenAI (`0.10.35`) | Fast text & tool calling on mobile |
| **AURA Built-in Offline** | Built-in | `LocalHeuristicModelProvider` | Zero-setup deterministic fallback |

See [docs/MODEL_COMPATIBILITY.md](docs/MODEL_COMPATIBILITY.md) for the full compatibility table.

---

## Quickstart: Build & Run

### Prerequisites
- **JDK 17**
- **Android SDK 35** (minSdk 26, targetSdk 35)
- Android device with USB Debugging enabled (e.g., OnePlus 13R)

### 1. Run Unit Tests
```powershell
.\gradlew.bat :core:domain:test
```

### 2. Build Debug APK & Install
```powershell
.\gradlew.bat :app:assembleDebug
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

### 3. Load a Local Model (Optional)
1. Push a `.litertlm` (Gemma 4 E2B) or `.task` (Gemma 3 1B) model to your phone:
   ```powershell
   adb push path\to\gemma-4-E2B-it.litertlm /sdcard/Download/
   ```
2. Open **AURA → Settings → Import Local Model** and select the file.

---

## Roadmap

See [plan.md](plan.md) and [AURA_Comprehensive_Action_Plan.md](AURA_Comprehensive_Action_Plan.md) for the full **P0–P2** roadmap:
- **P0 (Implemented)**: Reliable background `AgentTaskWorker` & `TaskCheckpoint` state persistence/resume.
- **P1 (Implemented)**: Android app/Calendar/Share integration + semantic `screen.click_text`, voice-first auto-send & TTS, and proactive FTS4 memory learning.
- **P2 (Planned)**: Agent-to-agent delegation, signed skill marketplace, and automated device benchmark suite.

---

## License

Licensed under the **Apache License 2.0** — see [LICENSE](LICENSE).
