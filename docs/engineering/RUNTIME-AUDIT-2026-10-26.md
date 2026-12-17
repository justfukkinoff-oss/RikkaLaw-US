# Backend runtime audit — 2026-10-26 (second round)

Scope: Build/Tool Execution Loops, Subprocess Layer, Background Services and Poll Loops, Ktor Web Service Runtime,
Concurrency/cancellation/resource leaks. The first round of reports is available in `BUG-AUDIT-2026-10-26.md` (7 fixes have been made by
PR #423 merged into `rikkalaw`:`114cf6a`).

The method is the same as the first round: read through the key runtime path file by file (no local JDK/Android SDK, rely on code reading
Confirm, use PR’s CI to run compilation and unit testing).

## Fixed (PR this round)

| serial number | Location | question |
|---|---|---|
| R1 | `workspace/.../WorkspaceBackgroundProcesses.kt` | The background process stdin never closes: commands that read stdin (`cat`, interactive login, etc.) are permanently blocked, occupying one of only 5 background slots per workspace. The foreground path `Process.readResult` has already closed stdin for this purpose, and the background path is missing. Fix: `process.outputStream.close()` when registering (the background path ignores stdin). Contains FakeProcess shutdown assertion + real `cat` EOF exit test; the original kill test uses `sleep` instead. |
| R2 | `app/.../service/ChatService.kt`(`removeSession`/`dropSession`) | Four registries by session id are never cleaned: `toolActivations`, `generationFailures`, `toolUnavailableWarned`, `conversationNotificationSequence`. headless/cron creates a new session in each round, and entries accumulate with the process for life. Fix: remove along with session eviction (`toolActivations` is already marked session-scoped; the rest are runtime accounting, reset semantic security). |
| R3 | `app/.../tools/local/TermuxSessionTool.kt`(`readUntilDone`) | Append a full screen string every 200 ms and never prune it, up to 3000 copies in 600 s. Fix: Old samples are discarded when the content changes - the settle scan of `evaluatePoll` stops at the first different sample, and the old samples are never used again, which is semantically equivalent. |
| R4 | `app/.../shizuku/ShizukuCommandRunner.kt` | `InterruptedException` of `waitFor` escapes directly without destroying the process, and the shell UID command will run unattended. Fix: Throw `destroyForcibly()` after capture, align with `readResult`. Single test with interrupt and return. |
| R5 | `workspace/.../WorkspaceBackgroundProcesses.kt`(`toStatus`) | After the process exits, each status query will cost `join(1000)`×2; if the descendant process inherits the pipe fd and does not close it, the drain thread will be permanently blocked, and `list/status` will pay 2 s each time. Fix: join(AtomicBoolean) only on first query. |
| R6 | `app/.../service/ChatService.kt`(`addError`) | `_errors` is only incremented, no one dismisses it in headless/cron, and the list grows with the process for life (and every SSE subscriber forwards it in full). Fix: Keep last 50 items. |

## Report item (not revised, recommended)

- **R7 grandson process remnants**: host/shizuku path timeout only `destroyForcibly()` direct child process,
  The grandchild process derived from `sh -c` can remain (continue to occupy ports/locks and continue to consume power). The proot path already exists
  `--kill-on-exit` override. Optional solution: Use `java.lang.ProcessHandle` in the same UID scenario
  (API 26+) traverse `descendants()`; cross UID under Android 10+ hidepid (shizuku shell
  UID) is not visible and needs to be processed within the user-service process. The kill semantics will not be blindly changed without real machine verification.
- **R8 timeout non-preemption of generation loop**: `GenerationLoop` is executed serially by tools at the same level,
  `withTimeoutOrNull` cannot preempt tools blocked in non-cooperative IO; the 30-minute wall clock limit is only
  The suspension point takes effect. Blocking tools should each have their own upper limit within `runInterruptible` + child process timeout
  (This is basically the current situation), this item only records the boundaries.
- **R9 Telegram at-most-once**: `pollLoop` advances and persists offset first, then asynchronously
  dispatch, if the process in the window is killed, the message will be lost. This is the choice stated in the comments (in case it cannot be parsed update
  Unlimited rerolls), logging only.
- **R10 Web SSE cost**: `/{id}/stream` will be done once for the entire session for each token.
  `toDto` + diff; significant CPU cost on very long sessions. `knownErrorIds` is unbounded with the connection duration
  Growth (small magnitude). Node-level incremental flow (larger workload) can be considered.
- **R11 sub-agent front-end join swallows cancellation (observation, harmless)**: `SubAgentEngine` front-end
  `executionJob.join()` peripheral `catch (Throwable)` will swallow `CancellationException`
  And return the current registry status; the sub-run itself has an independent cancellation channel
  (`stopGeneration` → `cancelAllForParent`), the parent round will also be sensed at the next suspension point
  Canceled, so only recorded.

## Checked and confirmed to be healthy

- `Process.readResult`: concurrent drain, continue draining after the upper limit, destroy and recycle threads when interrupted.
- Telegram `pollLoop`: exponential backoff, 401/404 deactivate and notify, 429 respect `retry_after`,
  Offset persistence, token change reset offset, WakeLock timeout recycling.
- MCP: `callTool` 120 s timeout, cancellation exception correctly rethrown, connection life cycle same mutex serialization.
- `CronJobWorker`: WorkManager replay suppression, timeout stop generation, slot semantics.
- `SubAgentEngine`: Slot checking and occupancy are completed atomically in the same lock;
  `invokeOnCompletion` safety net covers runs canceled before body.
- OkHttp main client: The dispatcher upper limit has been raised to prevent the same host from queuing and pinging to keep alive.
- `WebServerManager`: start and stop serialization mutex (old race has been fixed).
- `ConversationSession`: Job replacement CAS, waiter is canceled first.
- `MissionSupervisor`: event-driven, no polling ticker.
