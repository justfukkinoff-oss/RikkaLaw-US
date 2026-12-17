# Guidance on contextual automatic compression transformation

Review date: 2026-08-01  
Scope: Document pre-retrofit baseline, reference implementation, and follow-on design. The "current implementation" mentioned in this article refers to the code before the transformation.

> 2026-08-01 Implementation update: Manual compression has been changed to write independent digests with message boundaries, original
> `message_node` will no longer be deleted. The model requests to read "original message after summary + bounds". Settings page has been added
> Automatic compression switch and trigger percentage, models with known `Model.contextLength` will check the budget before requesting.
> Streaming results are merged back into full sessions by message ID, and the digest prefix does not write or select any of the original message nodes.

## 1. Phenomenon confirmation

### 1.1 Before transformation: Manual compression will make old messages disappear from the current session

The phenomenon has been directly confirmed by the code:

- The warning text for `CompressContextDialog.kt` explicitly says "Compressing the context will reset all messages in the current conversation."
- `ChatService.compressConversation()` divides the old messages into "parts to be compressed" and recent messages, calls the compression model and constructs a new `messageNodes`, and finally overwrites the original session with `conversation.copy(messageNodes = newMessageNodes)`.
- `ConversationRepository.updateConversation()` Execute `messageNodeDAO.deleteByConversation()` before writing the new node, and then insert the new node.
- There are no archive copies of the `message_node` table, and the full-text index will also be rebuilt for the new session. So the old nodes are not just hidden from the interface, there is indeed no recoverable historical copy under the current implementation.

Key positions:

```text
app/src/main/java/me/rerere/rikkalaw/service/ChatService.kt:1252-1341
app/src/main/java/me/rerere/rikkalaw/data/repository/ConversationRepository.kt:296-306
app/src/main/java/me/rerere/rikkalaw/data/db/dao/MessageNodeDAO.kt:37-38
app/src/main/res/values/strings.xml:273
```

### 1.2 Before retrofit: No universal automatic compression or overflow recovery

The call chain of `compressConversation()` only has the manual entry of the chat page:

```text
FilesPicker -> ChatPage -> ChatVM.handleCompressContext -> ChatService.compressConversation
```

Generate a link and hand `conversation.currentMessages` directly to `GenerationHandler`. When sending fails, `ChatService.handleMessageComplete()` only saves the state and calls `addError()` without detecting context overflow, calling the compression model, rebuilding the request, or automatically retrying. So the "half-execution halt" that the user sees when the provider rejects a context that is too long is a reasonable consequence of the current design.

Additional restrictions:

- `Assistant.contextMessageSize` The default value is `0`, which means there is no limit to the number of entries.
- `limitContext()` is only intercepted based on the number of messages, retaining the complete tool call dependencies, without summarizing, and not based on token budget.
- `AICoreProvider` Special retention of the last 6 messages for Gemini Nano, this is provider-specific truncation, not universal automatic compression.
- `Model.contextLength` already exists, but there is currently no access generation request budget.
- Half-way stalls may also come from network errors, tool wall clock budget, or maximum number of steps. They should be distinguished later by the error type in the log. All stalls cannot be attributed to context overflow.

Key positions:

```text
app/src/main/java/me/rerere/rikkalaw/service/ChatService.kt:858-864, 1018-1036
app/src/main/java/me/rerere/rikkalaw/data/ai/GenerationHandler.kt:990
ai/src/main/java/me/rerere/ai/ui/Message.kt:272-315
app/src/main/java/me/rerere/rikkalaw/data/model/Assistant.kt:27
ai/src/main/java/me/rerere/ai/provider/Model.kt:21
```

### 1.3 Before transformation: There is no automatic compression switch and threshold in the settings page

The compression model and compression prompt words are already in the settings:

```text
compressModelId
compressPrompt
```

They only determine the model and hint words used when compressing manually. `Settings` does not have automatic compression configurations such as `enabled`, trigger ratio, retention budget, failure retry, etc., and there is no corresponding control on the settings page. Therefore, this phenomenon is confirmed to be established.

## 2. Reference implementation

The following projects have been shallow cloned into `D:\Temp`:

- OpenCode: `D:\Temp\opencode`, submit `19231fce4b70aa5f7894a0a0eb20ff29bd417db5`
- Aider: `D:\Temp\aider`, submit `5dc9490bb35f9729ef2c95d00a19ccd30c26339c`

### Lessons learned from OpenCode

Reference documents:

```text
D:\Temp\opencode\packages\opencode\src\session\compaction.ts
D:\Temp\opencode\packages\opencode\src\session\overflow.ts
D:\Temp\opencode\packages\opencode\src\session\processor.ts
D:\Temp\opencode\packages\core\src\session\compaction.ts
D:\Temp\opencode\packages\core\src\session\history.ts
```

Core practices:

1. Subtract the output budget and safety buffer from the model's context limit to get the available input budget.
2. Trigger automatic compression by token estimate before requesting, and then take the recovery path again when the provider returns overflow.
3. Press the complete user turn to keep the tail, the tool call and the tool result cannot be separated. The tail is first selected based on the token budget, rather than a fixed number of messages.
4. A compact digest is a boundary-marked persistence event. Old messages are still saved in the database and are read starting from the nearest compression boundary when loaded into the model.
5. When the digest fails, the original session is retained and an error is reported; upon success, a synthetic continuation is generated, allowing the original request to automatically continue at most once.
6. Truncate or mark the output of old tools individually to prevent one tool result from filling the entire compression request.
7. Each compression contains metadata such as `auto`, `overflow`, and the starting point of the tail, which facilitates UI display, rollback, and diagnosis.

### Lessons learned from Aider

Reference documents:

```text
D:\Temp\aider\aider\history.py
```

Core practices:

1. Use the model tokenizer to count the number of tokens in each message and determine whether it is too large based on the total budget.
2. About half of the budget is reserved for the tail first, and the head is sent to the summary model.
3. If the summary plus tail still exceeds the limit, recursive compression is performed, and an upper limit of depth is set to avoid compression loops.
4. Summary requests reserve safe space and support multiple models to be retried in sequence.
5. Summary results are presented as part of subsequent context with an explicit summary prefix.

This project should give priority to using OpenCode's "persistence boundary + automatic continuation" structure, and then absorb Aider's tokenizer, recursive compression and multi-model failure fallback.

## 3. Recommended target design

### 3.1 Data layer: Compression only changes the model view and does not delete the original text.

It is recommended to add a separate `conversation_compaction` table instead of continuing to overwrite `message_node`:

- `id`
- `conversation_id`
- `sequence`
- `source_end_node_id` or source range for stable positioning
- `tail_start_node_id`
- `summary`
- `summary_model_id`
- `auto`, `overflow`, `status`
- `created_at`, `completed_at`, error message

When the compression is successful, a compression record and activity boundary are written in the same Room transaction. The original `message_node` is retained, the chat history page can still view the complete record; the request constructor only reads "the latest summary + the original tail after the boundary".

Manual compression and automatic compression must share the same service. Manual compression no longer calls `updateConversation()` to delete nodes, and only creates one manual compression record. This way users can view the differences before and after compression, and can continue to use the original context in case of failure.

### 3.2 Configuration layer: Add interpretable automatic compression settings

It is recommended to add in `Settings`:

- `autoCompactionEnabled`
- `autoCompactionTriggerRatio`, default is about `0.80`
- `compactionReservedOutputTokens`
- `compactionPreserveRecentTokens` or retain the number of turns
- `compactionMaxRetriesPerTurn`, fixed to 1 to prevent loops
- Continue to reuse existing `compressModelId` and `compressPrompt`

The settings page should show the context length of the current model, the estimated trigger point, and a note that "compression does not delete the original history." The default value for migration of existing users needs to be clear: it is recommended that upgrading users turn it off by default and prompt once, and new installations can turn it on by default to avoid sudden additional digest requests and fees after upgrades.

### 3.3 Request layer: Add unified `ContextBudgetPlanner`

Don't guess at the number of messages in `ChatService`. It is recommended to call the planner after `GenerationHandler` has assembled system prompts, history, tool descriptions, and input transformations:

1. Get `Model.contextLength`, only use provider overflow recovery when unknown, no aggressive truncation.
2. Estimate the full request token, minus the output cap and safety buffer.
3. When the trigger ratio is exceeded, the complete history turn is selected as the compression header.
4. Current user turns, outstanding tool calls, and their results are retained, and half calls cannot be squashed during tool approval.
5. Generate or update an anchored summary, merge the previous summary into the summary, and delete outdated facts.
6. Returns a "summary + raw tail" view of the model message while persisting the compressed events.

Prefer calibrating estimates using real usage feedback from each provider; use conservative estimates when there is no tokenizer, and always leave room for output and tool schemas. Do not regard `contextMessageSize` as a token limit. It can only be used as a compatible option for users to manually limit the number of history items.

### 3.4 Automatic process and failure semantics

Every user turn and every tool step should go through the same budget check:

```text
Assembly request
  -> Not exceeding the threshold: sending normally
  -> Close to threshold: compress first, then send
  -> provider returns context overflow: compress and try again
  -> Digest successful: Rebuild request from compression boundary and automatically continue once
  -> Summary fails/overflows again: keep original message, show clear error, don't delete history
```

Implementation requires:

- One compaction mutex per session to avoid users hitting manual compaction and automatic compaction for concurrent writes.
- Use compaction epochs or retry counts to prevent "overrun after compaction" infinite loops.
- Auto-continue messages are marked as synthetic and do not appear as actual user input.
- Compression interruption, network failure, model not configured, provider disabled all keep the original session continuable.
- Background tasks, Telegram, and sub-agents must also reuse this service and cannot only access it on the chat page.
- Record start, success, failure, overflow, retention token and summary model to facilitate confirmation of the real reason for "stopping in the middle of execution".

### 3.5 UI processing

- Added automatic compression switch, trigger scale, retain turn/token and compression model selection to model or assistant settings.
- The session page displays the "Context Compressing" status, and repeated triggering is prohibited.
- Compression records are displayed as timeline markers, providing access to view summaries, view pre-compression history, and rollback activity boundaries.
- The manual compression confirmation text was changed to "Generate summary for model request, original message remains" to avoid continuing to imply that the message has been reset.

## 4. Implementation sequence

1. First add Room entities, migrations, DAO and `ConversationCompaction` domain objects, and supplement the test of "no nodes will be deleted if compression fails".
2. Implements token budget planner, full turn selection, tool output truncation, and anchored summary prompt words.
3. Change manual compression to writing compression records, and connect to the unified planner before `GenerationHandler` requests.
4. Enable automatic compression and automatic continuation in the provider overflow error path.
5. Added settings page, session status, history view/rewind and log indicators.
6. Supplement tests for OpenAI, Claude, Google, OpenRouter, AICore, tool calls, image attachments, concurrent compression and migration, and then conduct real machine verification.

## 5. Acceptance criteria

- After manual or automatic compression, the original number of `message_node` is not reduced, and the compression summary and boundaries can be queried.
- The next request only sends the summary and trailer, and the tool calls/results remain intact.
- Models with known context length are automatically compressed before reaching the threshold, and provider overflow after exceeding the threshold is automatically restored at most once.
- When the summary model fails, the network fails, or the compression request exceeds the limit again, the original session can be continued, and the user can see the specific reasons.
- Repeated compaction does not accumulate old summaries over and over again; new summaries merge and replace the previous active summary.
- Automatic compression can be turned off in the settings, and after it is turned off, overflow will not silently delete or rewrite history.
- Logs can distinguish between context overflow, network errors, tool wall clock budget, maximum number of steps, and user-initiated stops.

This implementation has been built with Kotlin compilation, context compression unit tests, and a full Debug APK using native Android Studio JBR and the Android SDK.
