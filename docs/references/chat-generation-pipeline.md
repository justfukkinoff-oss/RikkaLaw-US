# Message generation link document

This document describes the complete data flow from the user sending a message to the completion of the AI ​​reply, including the core classes and processing stages involved.

## Core classes overview

| kind                          | Responsibilities                          |
|----------------------------|-----------------------------|
| `ChatService`              | The entrance and orchestration layer manages all sessions and exposes the operation interface to the outside world.      |
| `ConversationSession`      | State container for a single session (reference counting, job generation, processing state) |
| `GenerationHandler`        | Core generation logic drives Step loops and tool calls      |
| `InputMessageTransformer`  | Transformation pipeline for message list before sending to API         |
| `OutputMessageTransformer` | The transformation pipeline of the message list after receiving the streaming chunk     |

---

## Complete link generation

```
User sends message
    │
    ▼
ChatService.sendMessage()
    ├── Cancel the previous job (cancel + join)
    ├── finishInterruptedPendingTools() // Complete the last interrupted Tool output
    ├── preprocessUserInputParts() // Perform helper regex replacement on user text
    ├── Append UIMessage(USER) to Conversation.messageNodes
    └── handleMessageComplete()
            │
            ▼
        GenerationHandler.generateText()   ← Flow<GenerationChunk>
            │ (Maximum maxSteps=256 rounds)
            │
            ├─ [If there is no Tool to be processed] generateInternal()
            │ ├── Build internalMessages
            │ │ ├── System message (system prompt + memory + tool.systemPrompt)
            │ │ ├── limitContext() press contextMessageLimit stepwise clipping history
            │ │ └── InputTransformers pipeline
            │ ├── Build TextGenerationParams
            │ └── Call Provider
            │ ├── stream=true → providerImpl.streamText() emit chunk by chunk
            │ └── stream=false → providerImpl.generateText() returns once
            │
            ├─ Each time a chunk is received → OutputTransformers.transforms() (real-time)
            │                  → OutputTransformers.visualTransforms() → emit GenerationChunk
            │
            ├─ Generation completed → OutputTransformers.visualTransforms()
            │           → OutputTransformers.onGenerationFinish()
            │ → Set message.finishedAt
            │
            ├─ Check whether there are unexecuted Tools in the latest news
            │ ├── No Tool → break (end of generation)
            │ ├── There is a Tool and requires approval → Set to ToolApprovalState.Pending
            │ │ → emit → break (waiting for user approval)
            │ └── There is a Tool and it has been approved → Execute the tool (see below)
            │
            ├─ Tool execution
            │ ├── Denied → Output {"error": "denied by user"}
            │ ├── Answered → Directly use the answers provided by the user
            │       └── Auto / Approved → toolDef.execute(args)
            │ ├── If the output exceeds 32KB and you have shell permissions → truncate and write to the file
            │ └── CancellationException must be propagated upward (cannot be swallowed)
            │
            └─ Write the execution result back to messages → emit → continue to the next step
                    (Tool results are inlined in the parts of the ASSISTANT message, no TOOL role messages are created)

    ▼
onCompletion (Flow ends or cancels)
    ├── cancelLiveUpdateNotification()
    ├── finishReasoning() for all messages (cover the whole story)
    └── If the App is not in the foreground → sendGenerationDoneNotification()

    ▼
onSuccess
    ├── saveConversation()
    ├── generateTitle() (asynchronous, using titleModel)
    └── generateSuggestion() (asynchronous, using suggestionModel)
```

---

## Phase 1: User message preprocessing

**Entry**: `ChatService.preprocessUserInputParts()`

Execute `Assistant.replaceRegexes(scope=USER)` on the `UIMessagePart.Text` entered by the user, that is, `AffectScope.USER` in the assistant configuration
Regular replacement rules for normalizing or desensitizing input text. Non-text parts (pictures, documents, etc.) are not involved in processing.

---

## Stage 2: InputMessage transformation pipeline

**Timing**: `generateInternal()` is called after constructing `internalMessages` and before sending it to the API.

Transformers are executed in order (`fold`), with each transformer receiving the output of the previous one:

| order | converter                            | illustrate                                       |
|----|--------------------------------|------------------------------------------|
| 1  | `TimeReminderTransformer`      | Inject current time/date in system messages                          |
| 2  | `PromptInjectionTransformer`   | Inject prompt words triggered by ModeInjection and Lorebook       |
| 3  | `PlaceholderTransformer`       | Replace `{{placeholder}}` placeholder in message             |
| 4  | `DocumentAsPromptTransformer`  | Convert document attachments to text content for injection into messages                         |
| 5  | `OcrTransformer`               | Perform OCR on the image Part and append the recognition results as text               |
| 6  | `TemplateTransformer`          | Render messages with the Pebble template engine (with access to time/date/role variables) |
| 7  | `WorkspaceReminderTransformer` | If the conversation is associated with Workspace, inject the workspace path prompt                |

`PromptInjectionTransformer` supports four injection locations:

- `BEFORE_SYSTEM_PROMPT` / `AFTER_SYSTEM_PROMPT` — inserted before and after system messages
- `TOP_OF_CHAT` — inserted before the first user message
- `BOTTOM_OF_CHAT` — inserted before the last message
- `AT_DEPTH` — Insert N items from the latest news

---

## Stage 3: OutputMessage Transformation Pipeline

Called at three times:

| opportunity                  | method                     | illustrate                             |
|---------------------|------------------------|--------------------------------|
| When streaming chunks arrive (real time)    | `transforms()`         | Real transformation, used for internal message storage                  |
| When streaming chunk arrives (UI display) | `visualTransforms()`   | Visual transformation without affecting actual storage (such as streaming think tag conversion) |
| After the generation is completely completed             | `onGenerationFinish()` | Final post-processing, such as base64 image downloading            |

Current Output transformer:

| converter                                 | transforms            | visualTransform               | onGenerationFinish |
|-------------------------------------|-----------------------|-------------------------------|--------------------|
| `ThinkTagTransformer`               | —                     | ✓(`<think>` → Reasoning Part) | ✓ (final extraction)            |
| `Base64ImageToLocalFileTransformer` | —                     | —                             | ✓ (base64 → local file)   |
| `RegexOutputTransformer`            | ✓ (Helper regex OUTPUT replacement) | —                             | —                  |

---

## Stage 4: Tool system

### Tool registration sequence

The tool list is built in `handleMessageComplete()` in the following order:

1. **Search Tools** (`createSearchTools`) — when `settings.enableWebSearch = true`
2. **Local Tools** (`localTools.getTools(assistant.localTools)`) — Enabled by assistant configuration:
  - `JavascriptEngine`: Execute JS code snippets
  - `TimeInfo`: Get the current time
  - `Clipboard`: read and write clipboard
  - `Tts`: text-to-speech
  - `AskUser`: Ask a question to the user (requires approval)
  - `ScreenTime`: Get screen usage time
3. **Conversation Tools** (`createConversationTools`) — Query historical conversations when `enableRecentChatsReference = true`
4. **Workspace Tools** (`createWorkspaceToolsIfReady`) — Injected when the Workspace Shell is ready, including `workspace_shell`
5. **Skill Tools** (`createSkillTools`) — List of Skills enabled by the assistant
6. **MCP Tools** — All tools connected to the MCP server, naming format `mcp__{serverName}__{toolName}`
7. **Memory Tools** (`buildMemoryTools`, built in GenerationHandler) - When `enableMemory = true`, support addition, deletion and modification of memory

### Tool Approval State Machine

```
Auto (default)
    │ toolDef.needsApproval() == true
    ▼
Pending ──── User Action ────► Approved → Execute Tool
                       ──► Denied → Return a rejection error
                       ──► Answered → Use user-supplied text as result
```

The approval process is triggered by `ChatService.handleToolApproval()`, and `handleMessageComplete()` is called again after updating the status, and `GenerationHandler` detects
`canResumeExecution` Tool directly skips this round of generation and enters the tool execution phase.

### Tool output truncation

When the Workspace Shell tool is available and the tool output exceeds **32KB**, the output is truncated:

- The first 4KB are retained in the message
- Complete output is written to `filesDir/tool_outputs/{toolCallId}.txt`
- The message comes with a shell read command prompt.

---

## Phase Five: Session Lifecycle Management

`ConversationSession` uses atomic reference counting to manage memory lifetime:

- `acquire()` / `release()` — called when the UI page is opened/closed
- `refCount == 0 && !isGenerating` — `ChatService.removeSession()` cleans up the session after triggering a 5 second idle timeout
- `setJob()` — Set the generated Job, automatically set to null after completion and trigger idle check

---

## Stage six: background notification

| notification type                 | Trigger condition           | Channel                                    |
|----------------------|----------------|--------------------------------------------|
| Live Update(ongoing) | During the build process and the app is in the background | `CHAT_LIVE_UPDATE_NOTIFICATION_CHANNEL_ID` |
| Generation completed                 | The build ends and the app is in the background  | `CHAT_COMPLETED_NOTIFICATION_CHANNEL_ID`   |

Live Update notification content is dynamically updated based on the current build status:

- The tool is executing → Display tool name and input preview
- Reasoning → Display reasoning content fragments
- Writing a reply → Show text snippet

---

## Key file path

```
app/src/main/java/me/rerere/rikkalaw/
├── service/
│ ├── ChatService.kt # Arrangement entrance
│ └── ConversationSession.kt # Conversation state container
└── data/ai/
    ├── GenerationHandler.kt # Core generation logic
    ├── transformers/
    │ ├── Transformer.kt # Interface definition and extension function
    │   ├── PromptInjectionTransformer.kt
    │   ├── TemplateTransformer.kt
    │   ├── TimeReminderTransformer.kt
    │   ├── ThinkTagTransformer.kt
    │   ├── RegexOutputTransformer.kt
    │   ├── DocumentAsPromptTransformer.kt
    │   ├── OcrTransformer.kt
    │   ├── Base64ImageToLocalFileTransformer.kt
    │   ├── PlaceholderTransformer.kt
    │   └── WorkspaceReminderTransformer.kt
    └── tools/
        ├── SearchTools.kt
        ├── ConversationTools.kt
        ├── WorkspaceTools.kt
        ├── SkillsTools.kt
        ├── MemoryTools.kt
        └── local/
            └── LocalTools.kt # Local tool registry
```
