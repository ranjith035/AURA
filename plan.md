# AURA --- Implementation Plan & Priority Roadmap

## Milestone Priority Matrix

| Priority | Next milestone | Why it matters |
| :--- | :--- | :--- |
| **P0** | **Reliable background agent** | Execute tasks even when AURA isn't open |
| **P0** | **Agent state persistence** | Resume interrupted multi-step tasks |
| **P1** | **Android app integration** | Interact with real applications |
| **P1** | **Voice-first experience** | Hands-free personal assistant |
| **P1** | **Long-term memory** | Learn preferences and previous actions |
| **P2** | **Agent-to-agent communication** | Multiple specialized agents |
| **P2** | **Plugin/skill marketplace** | Community contributions |
| **P2** | **Benchmark suite** | Demonstrate reliability and performance |

---

## P0 --- Reliable Background Agent & State Persistence (Active Implementation)

1. **Task Checkpoint Persistence (`TaskCheckpoint` -> `AgentTask.checkpointJson`)**
   - Serialize `lastToolName`, `lastToolResultText`, `executedCalls`, and `validationRetries` into Room (`tasks.checkpointJson`) after every tool step.
   - Ensure `AgentRuntime.resumeTask(taskId)` restores the checkpoint and continues execution from the exact interrupted step without re-running completed idempotent tools.
2. **General-Purpose Background `AgentTaskWorker` (`WorkManager`)**
   - Support queuing any natural-language user request (`TaskStatus.QUEUED`) or resuming a `PAUSED` task in `AgentTaskWorker` even when AURA is closed or swiped away.
   - Persist the assistant's final response to `ConversationRepository` and post a `NotificationHelper` alert on completion, approval request, or failure.
3. **UI Controls for Background Queue & Task Resume**
   - Add a **Queue Background** (`ScheduleSend`) button in `ChatScreen` so any prompt can run asynchronously in `WorkManager`.
   - Add **Resume** and **Resume in Background** buttons on `PAUSED` / `QUEUED` tasks in `TasksScreen`.

---

## P1 --- Android App Integration, Voice-First & Long-Term Memory

- **Android App Integration**: `apps.list`, `apps.launch`, `intents.open_url`, `intents.maps_search`, opt-in `AuraAccessibilityService` (`screen.read_hierarchy`, `screen.tap` with `(x, y)` coordinates); expand with Calendar/Contacts connectors and semantic UI macros.
- **Voice-First Experience**: Stage 1 push-to-talk `SpeechRecognizer` + `TextToSpeech` already implemented; Stage 2 adds offline ASR (`sherpa-onnx`) and local TTS (`Piper`).
- **Long-Term Memory**: Room + SQLite FTS4 Memory Inspector implemented; add proactive memory extraction proposals in Chat with 1-tap user approval.

---

## P2 --- Multi-Agent, Plugin Marketplace & Benchmark Suite

- **Agent-to-Agent Communication**: Specialized sub-agents (Planner, Researcher, Verifier) communicating over a bounded local message bus.
- **Plugin / Skill Marketplace**: Signed, versioned declarative `SKILL.md` / JSON packages with permission review before install.
- **Benchmark Suite**: Automated device-level harness measuring task success rate, tool-selection accuracy, cold-start latency, TTFT, tok/s, memory recall, and process-death recovery rate.
