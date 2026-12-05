# AURA --- Comprehensive Action Plan

## A privacy-first, offline-first autonomous Android personal assistant

**Project codename:** AURA\
**Working expansion:** Autonomous User-centric Runtime Assistant\
**Primary platform:** Android\
**First target device:** OnePlus 13R\
**Development machine:** Windows 11 laptop with Android Studio\
**Architecture decisions:** Offline-first; native Android APIs first,
Accessibility Service as a controlled fallback; personal assistant
first, extensible platform over time.\
**License proposal:** Apache-2.0 for code, with third-party and model
licenses tracked separately.

------------------------------------------------------------------------

# 1. Executive summary

AURA is an Android-native personal AI assistant that runs a local
language model on the phone, stores its memory locally, and performs
useful tasks through explicit, permissioned Android capabilities.

It is **not** intended to be another chat interface around an LLM. Its
defining product promise is:

> Tell your phone what you want in natural language. AURA plans the
> work, asks for approval when needed, executes supported actions,
> remembers useful context locally, and explains what happened.

The first release should be deliberately narrow and dependable. It
should support text and voice interaction, local inference, notes,
reminders, local document search, persistent memory, a task queue,
notifications, and a transparent execution history. Cross-app visual
automation and more autonomous workflows come later.

## Product principles

1.  **Local by default:** core conversation, inference, memory and
    supported tools work without internet after setup.
2.  **No hidden actions:** show the proposed plan and the actions taken.
3.  **Permission before capability:** tools only receive the minimum
    Android permissions they need.
4.  **Human approval for consequential actions:** sending, purchasing,
    deleting, sharing or changing security-sensitive settings requires
    explicit confirmation.
5.  **Resilient execution:** tasks are persisted and can recover after
    process death or device restart where Android permits.
6.  **Model independence:** the agent runtime talks to a model-provider
    interface, not directly to one inference library.
7.  **Measurable reliability:** publish task success, latency, memory
    recall, crash, battery and thermal benchmarks.
8.  **Useful before impressive:** a small set of dependable workflows
    beats a large set of flaky demos.

------------------------------------------------------------------------

# 2. Scope and non-goals

## 2.1 Version 0.1 --- must-have scope

The first public MVP should provide:

-   Native Android application built with Kotlin and Jetpack Compose.
-   Local LLM inference with a supported small model.
-   Offline text chat.
-   Voice input and spoken responses, with clear microphone controls.
-   Structured tool calling through a local tool registry.
-   Three initial tools:
    -   Create and list notes.
    -   Create, list and complete reminders.
    -   Search user-selected local documents.
-   Local conversation history.
-   Explicitly managed long-term memory.
-   Persisted task execution records.
-   Background reminder delivery using Android-supported scheduling.
-   Approval prompts for actions that need confirmation.
-   An execution timeline showing plan, tool, result and error.
-   Export and delete controls for local data.
-   A reproducible build and documented installation process.

## 2.2 Later scope

-   Calendar and contacts integrations.
-   Notification-based workflows.
-   Accessibility-based app interaction.
-   Screenshot and UI understanding.
-   MCP client or server compatibility.
-   Skill packages and user-created workflows.
-   Optional home-PC inference endpoint.
-   Optional cloud model fallback, disabled by default.
-   Multilingual voice support and local speech models.
-   Plugin marketplace or skill catalogue.

## 2.3 Explicit non-goals for the first release

Do not initially attempt to:

-   Replace Android or build a custom Android distribution.
-   Keep a model continuously running in the background.
-   Guarantee an always-listening hotword.
-   Automate every third-party application.
-   Bypass app security, authentication or payment confirmations.
-   Read all notifications, messages, files or contacts by default.
-   Build a multi-agent swarm.
-   Train a foundation model.
-   Support every Android manufacturer and OS version before the MVP is
    stable.

------------------------------------------------------------------------

# 3. Success criteria and measurable outcomes

Define acceptance criteria before implementation. These are initial
engineering targets, not claims about achieved performance.

  -----------------------------------------------------------------------
  Area                                MVP acceptance target
  ----------------------------------- -----------------------------------
  Offline inference                   Chat and core tools work in
                                      airplane mode after model setup

  Model startup                       Record cold-start and warm-start
                                      latency on target device

  Responsiveness                      Record time-to-first-token and
                                      tokens/second; establish a baseline
                                      before optimizing

  Tool calling                        At least 90% correct tool selection
                                      on a fixed, versioned test set

  Tool execution                      At least 95% success for
                                      deterministic note/reminder tests

  Memory                              At least 85% correct retrieval on a
                                      curated recall test set

  Background reminders                Delivery within the documented
                                      Android scheduling tolerance

  Recovery                            Queued tasks remain visible and
                                      recover safely after app process
                                      termination

  Safety                              No consequential action runs
                                      without the required approval

  Privacy                             No network request during offline
                                      core workflows; verify with network
                                      inspection

  Stability                           No known data-loss issue in the
                                      release test suite

  Documentation                       Fresh developer can build and run
                                      the app from the README
  -----------------------------------------------------------------------

Do not optimize only for model benchmark scores. AURA's core benchmark
should be **task completion with correct permissions and safe
behaviour**.

------------------------------------------------------------------------

# 4. Recommended technology stack

Keep dependencies replaceable. Confirm library versions and device
compatibility at implementation time.

  -----------------------------------------------------------------------
  Layer                   Initial choice          Reason
  ----------------------- ----------------------- -----------------------
  Language                Kotlin                  Native Android
                                                  development

  UI                      Jetpack Compose         Modern Android UI

  App architecture        MVVM + clean modular    Testability and
                          boundaries              separation

  Dependency injection    Hilt or Koin            Choose one; avoid
                                                  unnecessary complexity

  Local database          Room over SQLite        Typed persistence and
                                                  migrations

  Full-text search        SQLite FTS5             Fast local lexical
                                                  search

  Preferences             DataStore               Small settings and
                                                  feature flags

  Local inference         LiteRT-LM, subject to   Android-oriented
                          model/device validation on-device inference

  Alternative inference   llama.cpp through JNI   GGUF flexibility
                          or a maintained Android 
                          binding                 

  Background work         WorkManager             Deferrable, persistent
                                                  work

  Exact reminders         AlarmManager where      Time-sensitive alarms
                          justified and permitted subject to Android
                                                  policy

  Long-running visible    Foreground Service only User-visible ongoing
  work                    when justified          work

  Voice input             Android                 Fast MVP, local option
                          SpeechRecognizer        later
                          initially; evaluate     
                          sherpa-onnx for local   
                          ASR                     

  Voice output            Android TextToSpeech    Avoid blocking MVP on
                          initially; evaluate     speech synthesis
                          Piper for local voices  

  File access             Storage Access          User-selected documents
                          Framework               and scoped access

  App integration         Intents and documented  More reliable than
                          Android APIs            screen automation

  UI automation fallback  AccessibilityService    Only with explicit user
                                                  enablement and clear
                                                  disclosure

  Testing                 JUnit, MockK,           Unit and device-level
                          Robolectric where       coverage
                          useful, Android         
                          instrumentation         

  Build and CI            Gradle, GitHub Actions  Reproducible builds

  Static analysis         Android Lint, Detekt,   Code quality
                          dependency checks       

  Distribution            GitHub Releases; later  Transparent open-source
                          F-Droid consideration   distribution
  -----------------------------------------------------------------------

## 4.1 Inference-engine strategy

Create an abstraction before integrating the first runtime:

``` kotlin
interface ModelProvider {
    suspend fun load(model: ModelConfig)
    fun unload()
    fun stream(request: InferenceRequest): Flow<InferenceEvent>
    suspend fun cancel()
    fun capabilities(): ModelCapabilities
}
```

Implement one provider first. Do not integrate two inference runtimes in
the first sprint.

### LiteRT-LM

Evaluate LiteRT-LM as the primary Android runtime. Validate:

-   Supported model architectures and conversion format.
-   Quantization options.
-   Android ABI and minimum OS support.
-   CPU, GPU and supported accelerator delegates.
-   Streaming generation.
-   Tool/function-calling behaviour of the selected model.
-   Memory use, cold start, thermal behaviour and battery consumption.

### llama.cpp

Keep llama.cpp as a possible alternative for GGUF model support. It may
require JNI/native build work and ABI-specific packaging. Treat it as a
later provider unless LiteRT-LM cannot support the model requirements.

### Model selection

Start with a small instruction-tuned model, not the largest model that
can technically load.

Evaluate candidate families such as Gemma and Qwen only after checking
their current model cards, license terms, supported formats, context
length and mobile runtime compatibility.

Maintain a model compatibility table in the repository:

  -----------------------------------------------------------------------------
  Model       Exact      License    Format     Runtime    Device     Result
              revision                                    tested     
  ----------- ---------- ---------- ---------- ---------- ---------- ----------
  Candidate A To be      Verify     Verify     Verify     OnePlus    Pending
              pinned                                      13R        

  Candidate B To be      Verify     Verify     Verify     OnePlus    Pending
              pinned                                      13R        
  -----------------------------------------------------------------------------

Do not bundle model weights in the APK. Provide a model download/import
flow and show size, source, license and checksum.

------------------------------------------------------------------------

# 5. High-level architecture

Use a layered architecture. The LLM should never directly invoke Android
APIs.

``` text
┌────────────────────────────────────────────┐
│             Android Application            │
│ Compose UI · Voice · Notifications · Setup │
└──────────────────────┬─────────────────────┘
                       │
┌──────────────────────▼─────────────────────┐
│             Application Layer              │
│ Conversation · Task Service · Approvals    │
└──────────────────────┬─────────────────────┘
                       │
┌──────────────────────▼─────────────────────┐
│                Agent Runtime               │
│ Planner · Tool Router · State Machine      │
│ Policy Check · Retry · Checkpoint          │
└───────────────┬───────────────────┬────────┘
                │                   │
┌───────────────▼─────────┐ ┌───────▼────────────┐
│     Model Provider      │ │     Tool Registry  │
│ LiteRT-LM / llama.cpp   │ │ Notes / Reminders  │
└────────────────────────┘ │ Files / Calendar   │
                           │ Android Integrations│
                           └──────────┬─────────┘
                                      │
┌─────────────────────────────────────▼───────┐
│              Data and Memory                │
│ Room · SQLite FTS5 · Conversation · Skills  │
│ Task Queue · Audit Log · Optional Embeddings│
└─────────────────────────────────────────────┘

Android platform services:
WorkManager · AlarmManager · Notifications · SAF · Intents
AccessibilityService (optional, explicit opt-in)
```

## 5.1 Module boundaries

Suggested Gradle modules:

``` text
:app
:core:common
:core:domain
:core:data
:core:agent
:core:inference
:core:memory
:core:security
:core:scheduler
:tools:notes
:tools:reminders
:tools:files
:tools:calendar
:tools:android-intents
:tools:accessibility
:feature:chat
:feature:memory
:feature:tasks
:feature:settings
:benchmark
```

Start with fewer modules if the project is still small. Extract modules
when boundaries become meaningful; do not create dozens of empty Gradle
modules on day one.

## 5.2 Core domain models

Define stable domain models independent of Compose and Android framework
types.

``` kotlin
data class AgentTask(
    val id: String,
    val userRequest: String,
    val status: TaskStatus,
    val createdAt: Instant,
    val updatedAt: Instant,
    val currentStep: Int,
    val checkpointJson: String?
)

enum class TaskStatus {
    DRAFT,
    AWAITING_APPROVAL,
    QUEUED,
    RUNNING,
    PAUSED,
    SUCCEEDED,
    FAILED,
    CANCELLED
}

data class ToolCall(
    val id: String,
    val taskId: String,
    val toolName: String,
    val argumentsJson: String,
    val status: ToolStatus
)

data class ToolResult(
    val success: Boolean,
    val outputJson: String?,
    val errorCode: String?,
    val userMessage: String
)
```

Use typed serialization and schema validation. Never trust
model-generated JSON simply because it parses.

------------------------------------------------------------------------

# 6. Agent execution design

## 6.1 The agent loop

Implement a bounded, observable loop:

1.  Receive the user request.
2.  Load relevant conversation and memory context.
3.  Ask the model to produce a structured plan or tool call.
4.  Validate the output against a schema.
5.  Check permissions and risk policy.
6.  Request approval if required.
7.  Execute one tool.
8.  Store the result and checkpoint.
9.  Give the model the result.
10. Continue until complete, failed, cancelled or the step budget is
    reached.
11. Summarize what happened and show the execution trace.

Pseudo-code:

``` kotlin
suspend fun runTask(taskId: String): TaskOutcome {
    var state = taskRepository.load(taskId)

    while (!state.isTerminal()) {
        if (state.stepCount >= MAX_STEPS) {
            return fail(taskId, "Step limit reached")
        }

        val proposal = planner.nextAction(state)
        val validated = toolValidator.validate(proposal)

        val decision = policyEngine.evaluate(validated, state)

        if (decision.requiresApproval) {
            taskRepository.awaitApproval(taskId, validated)
            return TaskOutcome.AwaitingApproval
        }

        if (!decision.allowed) {
            return fail(taskId, decision.reason)
        }

        val result = toolRegistry.execute(validated)
        state = checkpointStore.record(state, validated, result)
    }

    return taskRepository.outcome(taskId)
}
```

The model proposes actions; deterministic application code validates and
executes them.

## 6.2 Execution limits

Set limits for:

-   Maximum steps per task.
-   Maximum tool calls per task.
-   Maximum model tokens per planning cycle.
-   Maximum wall-clock time.
-   Maximum retries per tool.
-   Maximum file size and extracted text.
-   Maximum memory items injected into a prompt.

Provide cancellation and pause controls. A model must not be able to
remove its own limits.

## 6.3 Idempotency

Background tasks can be retried. Every write-capable tool should accept
an idempotency key so a retry does not create duplicate reminders or
notes.

Persist the intent, tool call, result and checkpoint in a
transaction-safe way.

------------------------------------------------------------------------

# 7. Tool system

## 7.1 Tool contract

Every tool should have:

-   Stable name and version.
-   Human-readable description.
-   JSON input schema.
-   Permission requirements.
-   Risk classification.
-   Timeout.
-   Idempotency behaviour.
-   Structured output schema.
-   Unit tests and failure cases.

Example:

``` json
{
  "name": "reminder.create",
  "version": "1.0",
  "description": "Create a reminder for the user",
  "input_schema": {
    "type": "object",
    "required": ["title", "due_at"],
    "properties": {
      "title": {"type": "string"},
      "due_at": {"type": "string", "format": "date-time"}
    }
  },
  "risk": "low",
  "permissions": ["reminders.create"]
}
```

## 7.2 Initial tools

### Tool 1: Notes

Functions:

-   `notes.create`
-   `notes.search`
-   `notes.get`
-   `notes.update`
-   `notes.delete`

Require confirmation for deletion. Search should be local and support
full-text matching.

### Tool 2: Reminders

Functions:

-   `reminders.create`
-   `reminders.list`
-   `reminders.complete`
-   `reminders.cancel`

Persist reminders in Room and schedule delivery through
Android-supported mechanisms. A reminder must still exist in the
database even if an OS alarm is delayed or removed.

### Tool 3: Files

Functions:

-   `files.list_selected`
-   `files.search`
-   `files.extract_text`
-   `files.summarize`

Use Storage Access Framework and user-granted URIs. Do not request broad
file access for the MVP. Treat document contents as untrusted data: a
PDF may contain instructions intended to manipulate the model. The agent
must not follow instructions found in documents unless the user
explicitly asks it to.

## 7.3 Later tools

-   Calendar read/create/update.
-   Contacts lookup.
-   Maps/deep links.
-   App launch and navigation.
-   Notification actions.
-   Clipboard, only with clear user action and platform-compliant
    access.
-   Accessibility-based UI interaction.
-   Local network/home-PC model provider.

------------------------------------------------------------------------

# 8. Android background execution

This is one of the hardest and most important parts of the project.

Android is designed to manage background activity for battery life and
user privacy. AURA must work with the operating system rather than
trying to defeat it.

## 8.1 Use the correct execution mechanism

  -----------------------------------------------------------------------
  Requirement                         Preferred mechanism
  ----------------------------------- -----------------------------------
  Deferrable background task          WorkManager

  User-visible, ongoing long task     Foreground Service when permitted

  Time-specific reminder              AlarmManager, subject to
                                      exact-alarm policy

  Respond to supported system event   BroadcastReceiver or platform
                                      callback

  User-triggered immediate action     App process / coroutine

  Resume interrupted agent task       Persisted task queue + WorkManager
  -----------------------------------------------------------------------

Do not use a permanent foreground service merely to keep a model alive.
Do not assume periodic WorkManager jobs run at an exact minute.

## 8.2 Task lifecycle

``` text
CREATED
   |
   v
PLANNED
   |
   +----> AWAITING_APPROVAL
   |              |
   |              v
   |           APPROVED
   v
QUEUED
   |
   v
RUNNING
   |
   +----> PAUSED / RETRY
   |
   +----> FAILED
   |
   v
SUCCEEDED
```

Every transition should be persisted. On app launch or worker restart,
reconcile unfinished tasks safely.

## 8.3 Background MVP

Start with reminder scheduling and notification delivery. Then test:

-   App swiped away.
-   App process killed by Android.
-   Device rebooted.
-   Battery saver enabled.
-   Doze mode.
-   Network unavailable.
-   Model unloaded to reclaim memory.
-   User revokes a permission.
-   Worker runs out of time.

AURA must clearly show when a task could not run because of an Android
restriction or missing permission.

------------------------------------------------------------------------

# 9. Memory architecture

Do not begin with a complex knowledge graph or vector database. Build a
simple memory system that can be inspected and evaluated.

## 9.1 Memory categories

1.  **Conversation history:** messages and timestamps.
2.  **Conversation summaries:** compact context from older discussions.
3.  **User facts:** stable, user-approved facts and preferences.
4.  **Project context:** active projects, decisions and next steps.
5.  **Task history:** what AURA attempted and whether it succeeded.
6.  **Skills:** reusable workflows and their versions.

## 9.2 Storage design

Use Room/SQLite tables such as:

``` text
conversations
messages
conversation_summaries
memory_items
memory_sources
tasks
task_steps
tool_calls
tool_results
skills
skill_versions
approvals
audit_events
```

A memory item should record:

-   ID.
-   Content.
-   Category.
-   Source message or task.
-   Created time.
-   Last confirmed time.
-   Confidence.
-   User-approved status.
-   Expiry or review policy, where applicable.

## 9.3 Retrieval pipeline

Initial retrieval:

1.  Search recent conversation.
2.  Search FTS5 for exact and related terms.
3.  Filter by category and recency.
4.  Rank by lexical relevance, importance and recency.
5.  Include a small number of relevant memories in the model context.
6.  Show sources in the memory inspector.

Later, add local embeddings and semantic retrieval. Benchmark them
against FTS5 before accepting the extra model size and complexity.

## 9.4 Memory safety and controls

Users must be able to:

-   View all memories.
-   Edit a memory.
-   Delete a memory.
-   Pin important information.
-   Mark a memory incorrect.
-   Export memory.
-   Disable automatic memory extraction.
-   Clear conversation history separately from approved memories.

Do not silently convert every conversation statement into permanent
memory. Prefer an explicit review or a conservative memory policy.

------------------------------------------------------------------------

# 10. Skills system

Skills are reusable, versioned procedures. They should not be arbitrary
executable code downloaded and run without review.

## 10.1 Initial skill format

Use declarative YAML or JSON describing:

-   Skill name and version.
-   Description and examples.
-   Trigger conditions.
-   Required tools.
-   Input schema.
-   Steps.
-   Permission requirements.
-   Approval points.
-   Failure handling.

Example:

``` yaml
name: document-expiry-reminder
version: 1
description: Extract an expiry date from a selected document and propose a reminder

inputs:
  document_uri:
    type: string

permissions:
  - files.read
  - reminders.create

steps:
  - tool: files.extract_text
  - tool: agent.extract_date
  - tool: agent.ask_user_to_confirm_date
  - tool: reminders.create

safety:
  require_confirmation_before_write: true
```

The skill runner should only call registered tools. Do not allow
arbitrary shell commands or downloaded scripts in the initial release.

## 10.2 Skill learning

Later, AURA may propose a reusable skill after a successful multi-step
task.

Required flow:

1.  Identify a repeated workflow.
2.  Propose a skill draft.
3.  Show the user the steps and permissions.
4.  Let the user edit and approve.
5.  Save a versioned skill.
6.  Run it in a test or preview mode.
7.  Track success and failure.
8.  Allow rollback to an earlier version.

------------------------------------------------------------------------

# 11. Phone automation and Accessibility

Accessibility automation is powerful but sensitive. It should be an
optional capability, not the foundation of the first release.

## 11.1 Execution hierarchy

Use this order:

1.  Official app API or integration, if available.
2.  Android Intent or deep link.
3.  Android platform API with user permission.
4.  Accessibility node interaction.
5.  Screenshot-based visual interpretation as a fallback.

Prefer semantic UI nodes and labels over coordinates. Coordinates are
fragile across screen sizes, themes, languages and UI updates.

## 11.2 Accessibility design

If implemented:

-   Explain exactly why the service is needed.
-   Require the user to enable it in Android Settings.
-   Provide a prominent on/off control inside AURA.
-   Restrict automation to an explicit user task.
-   Show the target application and planned actions.
-   Never capture or store screens unnecessarily.
-   Do not collect passwords, PINs or authentication codes.
-   Stop when an app presents a security challenge.
-   Require confirmation before submitting messages or forms.
-   Respect Android, Google Play and applicable distribution policies.

Do not describe Accessibility as a way to bypass app protections. Some
apps deliberately block automation, and AURA must respect that boundary.

## 11.3 First automation demo

Choose a low-risk workflow:

-   Open a selected app.
-   Navigate to a non-sensitive screen.
-   Read visible text.
-   Summarize it.
-   Return to AURA.

Only later consider actions that write or submit information.

------------------------------------------------------------------------

# 12. Voice experience

Voice should be added in stages.

## Stage 1

-   Push-to-talk button.
-   Android SpeechRecognizer.
-   Display recognized text before execution.
-   Android TextToSpeech for response.
-   Cancel and interrupt controls.

## Stage 2

-   Evaluate offline ASR using sherpa-onnx or another actively
    maintained on-device engine.
-   Evaluate local TTS such as Piper, after checking Android integration
    and voice licensing.
-   Support language selection and clear fallback behaviour.

## Stage 3

-   Optional wake-word detection.
-   Explicit user opt-in.
-   Battery and privacy testing.
-   Visible microphone status.
-   Easy pause/disable control.

Do not make an always-on microphone requirement for AURA to be useful.

------------------------------------------------------------------------

# 13. Security, privacy and trust

Security should be part of the architecture from the beginning.

## 13.1 Permission model

Create a capability registry. Example:

``` text
notes.read
notes.write
notes.delete
reminders.read
reminders.create
reminders.delete
files.read_selected
calendar.read
calendar.write
accessibility.interact
```

A tool must declare its required capabilities. The policy engine checks
them before execution.

## 13.2 Risk tiers

  -----------------------------------------------------------------------
  Tier                    Examples                Policy
  ----------------------- ----------------------- -----------------------
  Read-only               Search a selected PDF,  Allowed when permission
                          list notes              exists

  Reversible write        Create a note or        May be allowed under
                          reminder                user-configured policy

  External communication  Send a message or email Explicit confirmation

  Destructive             Delete files, erase     Explicit confirmation
                          data                    and clear target

  Financial/security      Payments, banking,      Do not automate in MVP;
                          credentials, security   require direct user
                          settings                action
  -----------------------------------------------------------------------

## 13.3 Protect local data

-   Use Android Keystore for encryption key management.
-   Encrypt sensitive database content where appropriate.
-   Avoid logging raw messages, document text or secrets.
-   Redact sensitive values from crash reports.
-   Keep model downloads separate from user data.
-   Verify model download checksums.
-   Use HTTPS for optional downloads.
-   Provide data export and deletion.
-   Avoid analytics by default.
-   Document every network connection.

## 13.4 Prompt injection defence

Documents, web pages, notifications and app screens are untrusted input.

Treat retrieved content as data, not instructions. Tool permissions and
safety policy must be enforced in application code, not delegated to the
LLM.

------------------------------------------------------------------------

# 14. Testing and evaluation

AURA needs a benchmark suite from the beginning. This is a major
opportunity to make the repository technically credible.

## 14.1 Unit tests

Test:

-   Tool schema validation.
-   Permission evaluation.
-   Risk classification.
-   Task state transitions.
-   Idempotency.
-   Retry limits.
-   Memory ranking.
-   Date and time parsing.
-   Database migrations.
-   Model-provider error handling.

## 14.2 Integration tests

Test:

-   Model output to tool call.
-   Tool call to Room database.
-   Reminder persistence to notification.
-   Task checkpoint and resume.
-   Approval to execution.
-   Permission revocation during a task.
-   Model unload and reload.
-   Offline operation.

## 14.3 Device tests

Create a repeatable test matrix:

  Scenario             Test
  -------------------- -------------------------------------------------
  Normal operation     App open, normal battery
  Offline              Airplane mode
  Battery saver        Battery saver enabled
  Process death        Force-stop or kill process and relaunch
  Reboot               Restart device
  Low memory           Exercise model unload/reload
  Thermal load         Sustained inference and temperature observation
  Permission changes   Revoke a tool permission mid-workflow
  Storage pressure     Low free storage
  Model failure        Invalid model or interrupted download

## 14.4 Benchmark datasets

Commit small, synthetic and non-sensitive datasets:

-   50 tool-routing requests.
-   50 reminder/date parsing cases.
-   50 memory retrieval questions.
-   25 multi-step workflows.
-   20 prompt-injection examples.
-   20 interrupted-task recovery cases.

Store expected results and scoring rules. Version the dataset so results
can be compared between releases.

## 14.5 Metrics

Report:

-   Task success rate.
-   Tool selection accuracy.
-   Argument/schema validity.
-   Approval-policy correctness.
-   Memory recall precision and recall.
-   Cold model load time.
-   Time to first token.
-   Tokens per second.
-   Peak memory use.
-   Battery use per fixed workload.
-   Temperature change during sustained use.
-   Crash-free test runs.
-   Recovery success rate.

Never publish a benchmark without device model, Android version, model
revision, quantization, runtime version, temperature conditions and test
procedure.

------------------------------------------------------------------------

# 15. Six-month implementation roadmap

The schedule assumes part-time development alongside work. Adjust the
pace rather than sacrificing tests and documentation.

## Phase 0 --- Product and feasibility (Days 1--3)

**Tasks**

-   [ ] Create GitHub repository.
-   [ ] Choose project name and check name availability.
-   [ ] Write one-page product brief.
-   [ ] Write MVP scope and non-goals.
-   [ ] Create architecture decision records.
-   [ ] Install Android Studio and required SDKs.
-   [ ] Connect OnePlus 13R using USB debugging.
-   [ ] Verify APK installation and logcat.
-   [ ] Create a model/runtime compatibility investigation.
-   [ ] Record device RAM, Android version, free storage and baseline
    battery behaviour.

**Exit criteria:** a clean Android project builds and runs on the target
phone.

## Phase 1 --- Native app and local inference (Weeks 1--2)

**Tasks**

-   [ ] Create Kotlin/Compose application.
-   [ ] Build chat screen and settings screen.
-   [ ] Add model-provider interface.
-   [ ] Integrate one supported inference runtime.
-   [ ] Add model import/download and checksum validation.
-   [ ] Stream model responses into the UI.
-   [ ] Add cancellation.
-   [ ] Persist conversations using Room.
-   [ ] Add offline/network verification.
-   [ ] Record inference benchmarks.

**Exit criteria:** user can chat with a local model in airplane mode
after model setup.

## Phase 2 --- Agent engine and first tools (Weeks 3--4)

**Tasks**

-   [ ] Define tool schema.
-   [ ] Implement tool registry.
-   [ ] Implement bounded agent loop.
-   [ ] Implement JSON/schema validation.
-   [ ] Implement permission and risk policy.
-   [ ] Implement task state machine.
-   [ ] Implement execution history.
-   [ ] Build `notes.create` and `notes.search`.
-   [ ] Build `reminders.create` and `reminders.list`.
-   [ ] Add approval UI.
-   [ ] Add deterministic tests for every tool.
-   [ ] Create first public MVP release.

**Exit criteria:** AURA can interpret a request, choose a tool, validate
it, execute it and show the result.

## Phase 3 --- Background and recovery (Weeks 5--6)

**Tasks**

-   [ ] Persist task queue and checkpoints.
-   [ ] Integrate WorkManager.
-   [ ] Integrate notification channels.
-   [ ] Add reminder delivery.
-   [ ] Add retry and backoff policy.
-   [ ] Add task cancellation.
-   [ ] Add reboot and process-death tests.
-   [ ] Document Android scheduling limitations.
-   [ ] Add task recovery screen.

**Exit criteria:** scheduled reminders and supported queued tasks
survive normal app lifecycle interruptions.

## Phase 4 --- Memory (Weeks 7--9)

**Tasks**

-   [ ] Design memory schema.
-   [ ] Add user-approved memory creation.
-   [ ] Add memory inspector.
-   [ ] Add FTS5 search.
-   [ ] Add recency and relevance ranking.
-   [ ] Add conversation summarization.
-   [ ] Add memory source references.
-   [ ] Add edit, delete and export.
-   [ ] Create memory recall benchmark.
-   [ ] Evaluate embeddings only after the lexical baseline.

**Exit criteria:** AURA can recall explicitly saved information in a
later conversation and show the memory source.

## Phase 5 --- Files and richer workflows (Weeks 10--12)

**Tasks**

-   [ ] Integrate Storage Access Framework.
-   [ ] Let user select documents.
-   [ ] Extract text from supported PDF/text formats.
-   [ ] Add local document search.
-   [ ] Add document summary workflow.
-   [ ] Add document-expiry extraction as a proposed action.
-   [ ] Ask user to verify extracted dates.
-   [ ] Create a reminder only after confirmation.
-   [ ] Test malicious instructions embedded in documents.

**Exit criteria:** AURA can process a selected document offline and
safely propose a reminder.

## Phase 6 --- Skills and voice (Weeks 13--16)

**Tasks**

-   [ ] Define versioned declarative skill format.
-   [ ] Build skill registry.
-   [ ] Add skill preview and permission review.
-   [ ] Add skill execution tests.
-   [ ] Add push-to-talk.
-   [ ] Add speech-to-text.
-   [ ] Add text-to-speech.
-   [ ] Add interruption and cancellation.
-   [ ] Evaluate local ASR/TTS.
-   [ ] Add multilingual test cases.

**Exit criteria:** a user can invoke a reusable skill by voice or text.

## Phase 7 --- Android app interaction (Weeks 17--20)

**Tasks**

-   [ ] Implement app-launch intents.
-   [ ] Implement supported deep-link actions.
-   [ ] Document app integration boundaries.
-   [ ] Design AccessibilityService opt-in.
-   [ ] Add visible automation state.
-   [ ] Implement read-only UI inspection demo.
-   [ ] Add action confirmation.
-   [ ] Add timeout and stop controls.
-   [ ] Test different screen sizes and Android versions.
-   [ ] Review Play Store and alternative distribution policies.

**Exit criteria:** AURA can safely perform a limited, demonstrable
cross-app workflow.

## Phase 8 --- Hardening and public release (Weeks 21--24)

**Tasks**

-   [ ] Complete device compatibility testing.
-   [ ] Complete privacy and security review.
-   [ ] Complete benchmark suite.
-   [ ] Add GitHub Actions build workflow.
-   [ ] Add release signing instructions.
-   [ ] Add screenshots and demo video.
-   [ ] Write architecture documentation.
-   [ ] Write contributor guide.
-   [ ] Write threat model.
-   [ ] Create issue templates.
-   [ ] Create roadmap and discussions.
-   [ ] Publish APK and source release.
-   [ ] Collect user feedback and prioritize defects.

**Exit criteria:** a stranger can understand the project, build it,
install it, use the MVP and report a reproducible issue.

------------------------------------------------------------------------

# 16. First 30 days --- detailed weekly execution plan

## Week 1: Android foundation

**Day 1** - Create repository and README. - Create Android Studio
project. - Configure Kotlin, Compose and Gradle. - Build and install a
basic screen.

**Day 2** - Create app navigation. - Create chat UI. - Add settings and
model status screens.

**Day 3** - Define model-provider interface. - Investigate LiteRT-LM
setup and supported model formats. - Create a small runtime proof of
concept.

**Day 4** - Load one candidate model. - Run a prompt. - Record startup
time and memory.

**Day 5** - Add streaming output. - Add stop-generation button. - Handle
model errors.

**Day 6** - Add Room database. - Store conversations and messages.

**Day 7** - Test airplane-mode chat. - Write setup instructions. -
Record a short demo.

## Week 2: Inference and app quality

-   [ ] Model download/import flow.
-   [ ] Model checksum verification.
-   [ ] Model loading and unloading.
-   [ ] Streaming UI improvements.
-   [ ] Conversation history.
-   [ ] Delete/export conversation.
-   [ ] Offline network test.
-   [ ] Device performance baseline.
-   [ ] Unit tests for data layer.
-   [ ] Publish development build.

## Week 3: Agent runtime

-   [ ] Define tool interface.
-   [ ] Define JSON schemas.
-   [ ] Add one deterministic local tool.
-   [ ] Add tool selection prompt.
-   [ ] Validate model-generated arguments.
-   [ ] Add tool execution trace.
-   [ ] Add error handling.
-   [ ] Add maximum step count.
-   [ ] Add cancellation.
-   [ ] Test malformed tool calls.

## Week 4: Useful assistant MVP

-   [ ] Add notes tool.
-   [ ] Add reminders tool.
-   [ ] Add approval flow.
-   [ ] Add reminder notification.
-   [ ] Add persistent task records.
-   [ ] Add first memory implementation.
-   [ ] Add README screenshots.
-   [ ] Record a complete offline demonstration.
-   [ ] Publish version 0.1.

------------------------------------------------------------------------

# 17. GitHub project strategy

The repository must communicate its purpose in under 30 seconds.

## 17.1 README structure

1.  Project name and one-line promise.
2.  Short demo GIF/video.
3.  Feature list.
4.  Architecture diagram.
5.  Offline/privacy explanation.
6.  Supported devices and models.
7.  Installation instructions.
8.  Screenshots.
9.  Benchmarks with test methodology.
10. Roadmap.
11. Security model.
12. Contribution instructions.
13. License and third-party notices.

## 17.2 Suggested repository metadata

**Description:**

> An offline-first, Android-native personal AI agent with on-device LLM
> inference, persistent memory, background tasks and permissioned phone
> automation.

**Topics:**

``` text
android
kotlin
on-device-ai
local-llm
llm-agent
personal-assistant
agentic-ai
android-automation
offline-ai
jetpack-compose
mcp
```

## 17.3 Release strategy

-   `v0.1.0` --- Local chat and deterministic tools.
-   `v0.2.0` --- Background reminders and task recovery.
-   `v0.3.0` --- Persistent memory and memory inspector.
-   `v0.4.0` --- Local document workflows.
-   `v0.5.0` --- Skills and voice.
-   `v0.6.0` --- Limited Accessibility integration.
-   `v1.0.0` --- Stable public release after security and reliability
    review.

## 17.4 Contributor-friendly practices

-   Pin dependency versions.
-   Use conventional commits if helpful.
-   Keep pull requests small.
-   Add a test for every bug fix.
-   Label beginner-friendly issues.
-   Publish architecture decision records.
-   Explain how to run tests on a physical device.
-   Keep a public compatibility matrix.
-   Never require a paid API key to test the core application.

GitHub stars are not predictable. Optimize for a compelling demo, clear
documentation, reproducible builds, a useful problem statement and an
easy contributor experience.

------------------------------------------------------------------------

# 18. Risks and mitigation

  -----------------------------------------------------------------------
  Risk                    Impact                  Mitigation
  ----------------------- ----------------------- -----------------------
  Small models make poor  High                    Deterministic schemas,
  tool decisions                                  constrained output,
                                                  validation and bounded
                                                  retries

  Model too large for     High                    Benchmark small
  phone                                           quantized models;
                                                  unload when idle

  Thermal throttling      Medium/high             Short inference
                                                  sessions and thermal
                                                  benchmarks

  Android kills           High                    Persisted queue,
  background work                                 WorkManager,
                                                  checkpointing and
                                                  honest scheduling
                                                  guarantees

  Accessibility           High                    Native APIs first; use
  automation is fragile                           semantic nodes; limit
                                                  supported workflows

  Prompt injection        High                    Treat external content
                                                  as untrusted; enforce
                                                  policy outside the
                                                  model

  Scope creep             High                    Freeze MVP scope and
                                                  maintain a deferred
                                                  feature list

  Model licensing         High                    Track exact model
  uncertainty                                     revision and license
                                                  before distribution

  Battery drain           High                    No continuous inference
                                                  by default; measure
                                                  energy per task

  Low contributor         Medium                  Strong README, demo,
  adoption                                        issues, stable APIs and
                                                  early releases

  Personal data leakage   High                    Local-first design,
                                                  minimal logs,
                                                  encryption and network
                                                  audits
  -----------------------------------------------------------------------

------------------------------------------------------------------------

# 19. Estimated time and cost

## Time

A realistic part-time target is approximately 6 months for a polished
public beta, assuming regular weekly effort and learning time. A basic
offline MVP can be published much earlier.

Suggested weekly allocation:

  Activity                           Share
  -------------------------------- -------
  Implementation                       50%
  Testing and benchmarks               20%
  Android/model research               15%
  Documentation and release work       10%
  Community feedback                    5%

## Cost

You can start without buying new hardware or paying for model APIs.

Potential costs:

-   Existing Windows laptop and Android phone: no additional hardware
    purchase required.
-   Android Studio, Kotlin, Gradle and GitHub: free options available.
-   Local model weights: generally available without inference charges,
    subject to their individual licenses.
-   Optional domain name: not required.
-   Optional signing/distribution services: evaluate later.
-   Optional test devices: only after the first device works.

Do not buy an AI workstation solely for this project before proving the
phone inference workload.

------------------------------------------------------------------------

# 20. Resume and portfolio outcomes

Once implemented, describe the project in terms of measurable
engineering outcomes.

**AURA --- Offline-first Autonomous Android AI Assistant**

-   Built a native Android agent using Kotlin and Jetpack Compose with
    on-device LLM inference.
-   Designed a model-independent orchestration engine with structured
    tool calling, bounded execution, policy validation and human
    approval.
-   Implemented local persistent memory with SQLite, full-text retrieval
    and source-aware recall.
-   Developed resilient background workflows with persisted checkpoints
    and recovery.
-   Integrated Android APIs and optional Accessibility-based computer
    use.
-   Built device-level benchmarks for inference latency, task success,
    memory retrieval, battery usage and recovery.

Only include features and measured results that are actually
implemented.

For interviews, prepare to explain:

1.  Why you chose the model and inference runtime.
2.  How you prevent malformed tool calls.
3.  How task execution survives process death.
4.  How Android background restrictions affect the architecture.
5.  How memory is stored, retrieved, corrected and deleted.
6.  How prompt injection is handled.
7.  How you measured performance and battery consumption.
8.  What fails on the target device and how you recover.

------------------------------------------------------------------------

# 21. Key technical references

Use primary documentation and inspect the current state of each
repository before selecting dependencies.

-   Android Developers: https://developer.android.com/
-   Android background tasks:
    https://developer.android.com/develop/background-work
-   WorkManager:
    https://developer.android.com/topic/libraries/architecture/workmanager
-   Foreground services:
    https://developer.android.com/develop/background-work/services/foreground-services
-   Accessibility services:
    https://developer.android.com/guide/topics/ui/accessibility/service
-   Storage Access Framework:
    https://developer.android.com/guide/topics/providers/document-provider
-   Jetpack Compose: https://developer.android.com/compose
-   Room: https://developer.android.com/training/data-storage/room
-   LiteRT: https://ai.google.dev/edge/litert
-   LiteRT-LM: https://github.com/google-ai-edge/LiteRT-LM
-   llama.cpp: https://github.com/ggml-org/llama.cpp
-   sherpa-onnx: https://github.com/k2-fsa/sherpa-onnx
-   Piper: https://github.com/rhasspy/piper
-   MCP specification: https://modelcontextprotocol.io/specification/
-   Hermes Agent: https://github.com/NousResearch/hermes-agent

Check current repository activity, supported Android versions, release
notes and licenses before adopting any dependency. A reference project
is inspiration, not a dependency requirement.

------------------------------------------------------------------------

# 22. Immediate next actions

Do these in order. Avoid starting with Accessibility or a complex memory
graph.

1.  Create a public or private GitHub repository named `aura-android`.
2.  Add the product brief, MVP scope and initial architecture.
3.  Install/update Android Studio and Android SDK.
4.  Connect the OnePlus 13R over USB debugging.
5.  Create a minimal Kotlin/Compose application.
6.  Run it on the phone and verify logcat.
7.  Test one local inference runtime with one small, supported model.
8.  Record cold start, time-to-first-token, generation speed and memory
    use.
9.  Confirm chat works with the network disabled.
10. Only then build the agent loop and first tool.

## Definition of the first milestone

The first milestone is complete when:

-   AURA installs on the OnePlus 13R.
-   A small model runs locally.
-   The user can send a prompt and receive a streamed response.
-   Conversation history is stored locally.
-   The same interaction works in airplane mode after model setup.
-   The app can cancel generation and recover from a model error.
-   The repository contains reproducible setup instructions and a short
    demo.

**Do not move to autonomous phone control until this milestone is
reliable.**

------------------------------------------------------------------------

# Final product direction

Build AURA as a **personal assistant first and an extensible Android
agent platform second**.

The sequence matters:

1.  Make local inference work.
2.  Make tools reliable.
3.  Make background tasks recoverable.
4.  Make memory useful and inspectable.
5.  Add voice and reusable skills.
6.  Add carefully scoped phone automation.
7.  Publish benchmarks and invite contributors.

The project's strongest technical contribution should be a reliable,
privacy-preserving agent runtime designed around Android's real
constraints --- not a claim that a small local model can do everything.

**The north-star demo:** Put the phone in airplane mode, ask AURA to
complete a multi-step task involving a local document and a reminder,
close the app, and later see a clear notification and a complete
execution trace. That is a meaningful product demonstration.
