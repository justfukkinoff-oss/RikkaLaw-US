# RikkaLaw Agent purified version·Phase 2 project (PHASE2)

> Project establishment: 2026-10-02 | Warehouse: `wuyhong715/rikkalaw-agent-pure` (public, AGPL-3.0)
> The first phase (T-01~T-12) has been completely completed and squashed and merged; the only legacy = **The old conclusion of T-03 prefix cache is invalid and will be retested by the fake agent**.

---

## 0. 30 second quick glance

- **Goal**: Expand from "single all-powerful agent" to "**all-powerful/hybrid/one parent with multiple children**" three execution strengths, and the token ledger must be **accurate enough to manage the budget**.
- **DO NOT DO**: Mode enumeration alternative (deprecated); parent must have thin toolface (deprecated); recursion guard relaxed (**decision frozen** D11, see §6/P2-10 - pending real chaining requirements).
- **Method**: **Orthogonal knobs + three sets of presets**; the base card first collects **single points** from "Tool Surface Assembly" and "Assistant Analysis", and the rest are superimposed on it.
- **Number of cards**: 12 items in the second phase + 1 closure cleaning (P2-14) + 1 candidate closure (P2-15) + acceptance repair batch (P2-16~P2-22) + follow-up cards (P2-23~P2-29); **All closures except P2-10 frozen** (P2-10 see §4 / §6).
- **Sequence**: `P2-11 → P2-01 → P2-02 → P2-04 → P2-06 → P2-05 → P2-07 → P2-08 → P2-12 → P2-13 → P2-14(closing cleaning ✅ `f518a65d`) → P2-15(§9.2 #7 envelope ✅ `e394e221`) → P2-16~P2-22(ACCEPT-FIX ✅) → P2-23~P2-25(D7/D10 ✅) → P2-26(D6 remaining ✅) → P2-27(D3 ✅) → P2-28(D4 grouped half ✅) → P2-29(D5 remaining ✅) →(Optional·frozen) P2-10`
  (P2-11 will make extra income first: conveniently collect the fake agent retest tail of the first phase of T-03.)
- ★ **Current status (after 2026-10-04 · P2-29)**: **All the second phase has been closed** - twelve items + ACCEPT-FIX 7 cards + D7/D10/D6/D3 + **D4 (half group) / D5 (`mcp_update` residual)** have been merged, CI is all green; **master=`695778a3`, 50 PRs Fully merged, 0 open PR / 0 open issue**. Remaining = **Product Pool** (D2 workspace / D13 backup and migration / D6 real-time statistics / D4 whether to pursue "independent pages") + "**35 sessions vs total number of conversations on the statistics page 1**" to be judged; P2-10 **freeze** to be triggered.

---

## 1. Red line (continued from the first phase + added in the second phase)

1. New feature **off by default**; behavior when off is **byte-for-byte unchanged** (default path = today's SOLO/catch-all path).
2. **Priority is given to new files** and less to `ChatService.kt` / `GenerationLoop.kt`.
3. Don't make up the API: `grep` to confirm the real signature before making changes.
4. Each card has one branch and one PR; **CI is all green + single test is passed** to be considered complete.
5. AGPL-3.0 open source.
6. ★ Newly added: **The ledger only stores metadata** (tokens/cost/id), **does not store message content**.
7. ★ Newly added: **Unknown ≠ 0** (Fields not reported by the provider will always be `null`, and 0 shall not be included in statistics).
8. ★ Newly added: **Return to structured envelope** (readable by model) when budget exceeds limit, no silent failure.

---

## 2. DECISIONS

| # | decision making | source |
|---|---|---|
| D1 | No mutually exclusive mode enumeration; use **orthogonal knobs + three sets of presets** | User veto P2-03 |
| D2 | Knob: Parent tool surface / Whether to send children / Child source (roster·dynamic creation) / Budget planning / Keep alive | design |
| D3 | Three sets of presets = all-round running to the end / partial task dispatch / one parent and multiple children concurrently, **can be mixed** | user |
| D4 | Expert **persistent reuse** + **independent namespace** (workspace/memory) | user |
| D5 | Two sets of "expert" concepts are **merged**: `SubAgentProfile`(DataStore) is moved into the Room expert library | This round |
| D6 | **New entity for experts `AgentDefinition`** (assistant subset) + "Definition → Synthesis Assistant" adapter | This round |
| D7 | Permissions: `subagent_create/update/delete` **Approval required**; **Use** already has an expert **No need for approval** | This round |
| D8 | Budget: upper limit of each orchestration token **default empty = no limit**; default concurrency 3 / number of children ≤8; each child `max_trips`·`timeout` maintains the status quo | This round |
| D9 | Namespace: `/workspace/agents/<slug>/`; expert cold memory = `memory/` in this directory (reuse T-06 `coldMemoryDir` field) | This round |
| D10 | The parent performs `agent_runs` (`kind=agent_def_write`) + UI change history for the write operation of the expert library | This round |
| D11 | Recursive guard **does not move** (one level, all arrangements are transferred by the parent); P2-10 is reserved for real chain requirements | This round |
| D12 | Price list: `Settings → Model provider → Price list` (by model, including peaks and valleys) + **agent injection entrance** (ALWAYS_ASK + audit + whole table version replacement) | This round |
| D13 | Cost is **frozen** when written to `UsageRecord` (save `priceVersionId` + `costMicro`) + "Recalculate at current price" button | This round |
| D14 | Export: metadata CSV details + JSON summary, fall into `/workspace/exports/`, support `since` increment | This round |
| D15 | The daily upper limit is **post-fixed** and will not be used in this period. | user |

---

## 3. Current status verification (basis for starting construction)

### 3.1 Six tool surface assembly points (closing list of P2-01)

| # | Location | path |
|---|---|---|
| 1 | `WorkflowEngine.kt:224` | workflow action path |
| 2 | `CronJobWorker.kt:368` | cron path |
| 3 | `ChatService.kt:1065` | fast-path router |
| 4 | `ChatService.kt:1562` | rerun |
| 5 | `ChatService.kt:1854` | regular conversation |
| 6 | `ChatToolFactory.kt:63` | tool factory |

⇒ Any change in tool surface semantics requires 6 changes, otherwise **path drift** will occur. P2-01 harvested **1 `resolveToolSurface(...)`**.

### 3.2 Existing single-source truth (can be reused directly, do not rebuild)

- `LocalTools.getTools()` **The only closing point at the end**: `tools.map { if (ToolApprovalDefaults.requiresApproval(it.name)) it.copy(needsApproval = { true }) else it }` —— **Natural hanging point for tool-by-tool filtering, one place takes effect** (P2-02 falls here).
- `ToolApprovalDefaults`: flat tool name registry, `ALWAYS_ASK` 132 items, **directly use the tool name per tool key**.
- `LocalToolOption`: 52 groups (`@SerialName` string key, 55 `options.contains` branch), already has `LenientLocalToolListSerializer` (backup-compatible precedent).
- MCP has been selected by assistant: `Assistant.mcpServers: Set<Uuid>` (`McpPicker.kt`); assistant defaults to `localTools = listOf(LocalToolOption.TimeInfo)`.
- `"Can you send subs" is an independent switch`: `LocalTools.kt:946` Gate control `LocalToolOption.SubAgents`; UI `AssistantLocalToolPage.kt:905`.
  ⇒ **"Full tool surface + pie" (= hybrid presets) available today with zero code. **

### 3.3 Current status of sub-agent

- `SubAgentEngine.kt:426`: `Conversation.ofId(id = Uuid.random(), assistantId = parentAsstUuid, …)`
  ⇒ The child session **reuses the parent assistant** and inherits the parent's **complete tool surface** + memory/compression strategy.
- `SubAgentProfile` (`SubAgentRun.kt:199`): Currently **only model + system prompt** (prompt is prepend to task text).
- Subrun usage fields: `SubAgentRun.kt:34/35` `tokensIn` / `tokensOut` (default 0).
- **Recursion Guard**: `SubAgentEngine.dispatch` Comment original text "…**v1 does not allow nested sub-agents.**"
- Concurrency: global cap + `Assistant.maxConcurrentSubAgents` (default 3, `:361` `coerceIn`); `run_in_background=true` true parallel fanout is possible.
- ★ **G1 expert roster is a real gap**: `SubAgentTools.kt:103`'s `agent` parameter description is **hard-coded static string**, **does not list profile** ⇒ The parent only knows the legal name when **dispatch fails**.

### 3.4 Unified run ledger (Phase 24, already exists)

- Package `data/agentrun/`: `AgentRun.kt` (`id` / `kind` / `domainId` / `parentRunId: String?` / `status`), `AgentRunRepository`, `AgentRunDao`, `AgentRunBootRecovery`.
- `AgentRunBootRecovery`: Start cleaning across pillars (covering five autonomous paths), convert unupdated lines exceeding `AgentRunDefaults.STRANDED_THRESHOLD_MS` into `AgentRunStatus.process_lost`, **only send one aggregation notification**, and best-effort is not thrown.
- ⇒ **Process killed = long task lost, only accounting but no continuation** (P2-08 motivation to keep alive).

### 3.5 ★Token status quo (P2-11 placement point, new verification in this round)

- **AI core is in independent module `ai/`** (non-app module).
- `ai/src/main/java/me/rerere/ai/core/Usage.kt` →
  ```kotlin
  data class TokenUsage(promptTokens=0, completionTokens=0, cachedTokens=0, totalTokens=0, cost: Double? = null)
  fun TokenUsage?.merge(other: TokenUsage): TokenUsage // ★ There are pitfalls in semantics, see below
  ```
- **Collection/aggregation point**:
  - provider streaming decoder produces `StreamChunk.Usage` (`ChatCompletionsStreamDecoder.kt:80` parses `payload["usage"]`; `GoogleStreamDecoder.kt:50`)
  - 
- **Existing single tests**: `ai/src/test/.../ChatCompletionsUsageParsingTest.kt`, `ai/src/test/.../UsageTest.kt` ⇒ **P2-11 has ready-made test placement**.
- Persistence: `ui/.../message/ChatMessageNerdLine.kt:73-78` rendering footer; `MessageNodeDAO.kt:59` `cachedTokens: Long = 0`.
- The statistics page ** already exists **: `ui/pages/stats/StatsPage.kt` / `StatsVM.kt` (including `totalCachedTokens`, `stats_page_cache_hit_rate`).
- Estimation side: `ContextBudgetPlanner` (give priority to the latest real usage, estimate if missing - good design); `CompactionTools.kt:18` comments clearly indicate that the number of `compact_context` is **not provider-reported usage**.

### 3.6 ★ Four accuracy defects that have been located (P2-11 needs to be repaired)

| # | defect | evidence |
|---|---|---|
| A1 | **`merge()` Semantics**: `totalTokens = prompt + completion` (ignoring the total reported by the provider); `cachedTokens` is **covered** not accumulated; `>0` is only adopted ⇒ "Not reported" and "0" are inseparable | `ai/core/Usage.kt` |
| A2 | **`cachedTokens = 0` Ambiguous**: not reported = 0 = true miss ⇒ tainted hit rate mean | `Usage.kt` + `MessageNodeDAO.kt:59` |
| A3 | **Attribution granularity = single assistant message = last API call** | `ChatMessageNerdLine.kt:78` |
| A4 | **Unused classification**: main round/tool ​​continuation/compression/title/suggestion/memory extraction/sub-agent/cron/workflow mixed together (and auxiliary calls are most likely not remembered at all**) | `StreamChunkHandler` has no purpose parameter |

---

## 4. card

> Format: **Goal / Current Situation / Implementation Point / Red Line / Acceptance / Single Test**

### P2-11 Ledger collection layer (★ first picture)

- **Goal**: One API round trip → one `UsageRecord`; full path coverage; unknown ≠ 0; cost freeze.
- **Status quo**: §3.5 / §3.6.
- **Placement**:
  1. `ai/core/Usage.kt`: `cachedTokens: Int?`, add `missTokens`/`reasoningTokens`; **Correct `merge()`** (according to provider semantics, total takes precedence over provider value).
  2. `ai/ui/StreamChunkHandler.kt`: Add optional `purpose` parameter (**default value ensures that the old path remains unchanged**), **single point reporting** next to the aggregation point.
  3. Added `app/.../data/usage/`: `UsageRecord.kt` / `UsageRecordDao.kt` / `UsageRecordRepository.kt` (Room new table, index `ts` / `parentRunId` / `assistantId`).
  4. Price list: `Settings → Model Provider → Price List` (DataStore, by model + peak valley), `priceVersionId` + `costMicro` frozen; **agent injection tool** into `ALWAYS_ASK` + audit + whole table replacement.
  5. Export: `/workspace/exports/token-ledger-<date>.csv|json`.
- **Red line**: Only metadata is written; fields `null` are not reported; the default path behavior remains unchanged (new parameters have default values).
- **Acceptance**: Run a round of real dialogue → N records appear in the table (N = actual number of round trips); the estimated number of `compact_context` is not regarded as the actual usage**; the export file is readable.
- **Single test**: Expand `UsageTest.kt` (merge semantics + null semantics); add `UsageRecordDaoTest`.
- ★ **Additional income**: This set of accounts is the source of evidence for **T-03 fake agent retest** (one retest for two purposes).

### P2-01 Two single points (pure refactoring, zero behavior changes)

- **Goals**: ① Tool surface assembly 6 → 1; ② Assistant parsing more → 1.
- **Status quo**: §3.1 (six points); assistant parsing is scattered throughout `settings.getAssistantById(cid)`.
- **Implementation**: Added `data/ai/ToolSurfaceResolver.kt` (the only assembly) + `data/ai/AssistantResolver.kt` (the only resolution, supporting subsequent "Expert Definition → Synthesis Assistant").
- **Red line**: **Zero behavior changes** (refactor first, then add capabilities); run a single test for each change.
- **Acceptance**: `grep` proves that all 6 calls are changed to a single point; all single tests are green.
- **Single test**: Added `ToolSurfaceResolverTest` (equivalence of six calling scenarios).
- ★ **The single point of assistant parsing is the prefix of P2-04/P2-06** (expert definition must be able to be parsed into "assistant" for the engine to use).

### P2-02 tool-by-tool switch

- **Target**: `Assistant.disabledLocalTools: Set<String>` (**default empty = fallback to status quo**).
- **Placement**: **The only closing point** at the end of `LocalTools.getTools()` (§3.2) → Filter `disabledLocalTools`; UI switches item by item in `AssistantLocalToolPage`.
- **Red line**: byte-by-byte equivalent when empty set.
- **Acceptance**: Close a tool → the model cannot see it (`tool_not_found`); reopen it to restore it.
- **Single test**: `LocalToolsFilterTest`.

### P2-04 sub-agent independent tool library + T-09 semantic upgrade

- **Target**: `SubAgentProfile`/`AgentDefinition` with **own tool surface** (can contain local tools and MCP that are not enabled by the parent) ⇒ Upgrade from "child ⊆ parent" to "**headless security bottom line**".
- **Status quo**: `SubAgentEngine.kt:426` Child Session = Parent Assistant ⇒ Face = Parent Face (`ChatService.kt` fixed in one place).
- **Point of Drop**: `SubAgentEngine` parses the "assistant/definition to be used by the child" instead of the parent assistant; the freezing logic is changed to **tool-by-tool bottom line determination** (sequential confirmation class + privacy class + UI binding class = no one can run unattended).
- **Red line**: Default (no independent faces configured) when **behavior = today**.
- **Acceptance**: Child agents can use tools that are not enabled by the parent; frozen tools will be rejected (the envelope is readable).
- **Single test**: `SubAgentSurfaceTest`.

### P2-06 Expert Definition (Room + Tool + UI)

- **Goals**: `AgentDefinition` (name/description/sysprompt/model/toolface/MCP/skills/namespace/budget) persistence + `subagent_create/update/list/delete` + expert library UI.
- **Placement**: New table + DAO; tool into `ALWAYS_ASK` (write to audit, D10); namespace `D9`; migrate `SubAgentProfile` (D5).
- **Red line**: Zero impact when not using experts; **No content written into the ledger**.
- **Acceptance**: Create an expert → the list is visible → the distribution is successful; it will still exist after restarting.
- **Single test**: `AgentDefinitionDaoTest` + migration test.

### P2-05 Tool Palette (Resurrection of T-03 Mechanism)

- **Goal**: Connect `ToolCatalogSource.LOCAL` (not used in current production) to provide search/browse tools for "experts".
- **Drop point**: `ToolCatalog.kt` LOCAL source + `ChatService.kt:1924` bypass; equipped with expert UI.
- **Red Line**: **Does not change** the directory behavior of the default conversation path.
- **Acceptance**: Palette can list local tool directories and bring back `source=LOCAL`.

### P2-07 Budget Settings

- **Target**: The upper limit of each orchestration token (**default empty = no limit**) + the number of concurrency/subscribers (3/≤8).
- **Placement**: Assistant-level settings + expert-level coverage; read caliber = `UsageRecord` summarized by `parentRunId`.
- **Acceptance**: The setting item is persistent; if it exceeds the limit, it can be read by P2-13.

### P2-08 Keep Alive (Scheduling Period FGS)

- **Goal**: Start the foreground service when there is an active child run, and stop it when the orchestration is completed.
- **Current situation**: `AgentRunBootRecovery` can only "account but not continue" (§3.4).
- **Red line**: **cannot service** when there is no active run (cannot become permanent).
- **Acceptance**: During the arrangement period, the screen will be locked or switched to the background without interruption; the notification will disappear after the end.

### P2-12 Ledger ownership and display

- **Target**: Round view (**N calls/inputs
- **Destination**: `ChatMessageNerdLine.kt` (footer upgrade), `StatsPage/StatsVM` (extension), new layout tree page.
- **Acceptance**: A round with tools can show all calls; the estimate of `compact_context` is marked as an estimate.
- ★ **Reconnaissance started and found F1 (blocking) ⇒ 4 sub-cards removed** (caliber all A, 2026-10-03):
  - **P2-12a collection completion** (✅ Merged): The streaming call was not entered into the ledger at all** (the decorator only overwrites `generateText`, and the main round defaults to `streamOutput=true` and uses `streamText`) ⇒ If not corrected, the round view will always be empty for the real dialogue. See completed record below.
  - **P2-12b Round View** (✅ Merged): footer upgrade + expandable step-by-step + estimated vs true annotation. See completed record below.
  - **P2-12c StatsPage Extension** (by helper/day/purpose/model) (✅ Merged). See completed record below.
  - **P2-12d Arrangement tree page** (parent→child; entrance linked to **statistics page**) (✅ Merged).
  - **Attribution key diameter = time window (revised after 12b verification)**: window = `[this node currentMessage.createdAt, next node currentMessage.createdAt)` (the end node opens the interval), and excludes `TITLE` / `SUGGESTION` according to purpose. ★The original caliber "`[createdAt, finishedAt]` natural window" convection type is not established**: the streaming record is placed in the library after `finishedAt` is covered by the `Finish` block (storing it there will miss the entire default streaming path), and after the `ChatService` round ends, the title/suggestion triggered by `launchAuxJob` falls in the same paragraph. Therefore, the window is closed at the next node + filtered by purpose. Zero schema / zero UIMessage changes.

### P2-13 Budget execution and usage return

- **Target**: Check the summary before dispatching → **Reject dispatch** if it exceeds the limit (structured envelope); after the child runs, the **usage summary will be returned to the parent's tool result**.
- **Drop point**: `SubAgentTools` / `SubAgentEngine`.
- **Red Line**: Zero impact when configured without budget.
- **Acceptance**: Set a small amount → the second distribution is rejected and the model can understand the reason.
- ✅ **MERGED** (2026-10-03, PR **#34** / squash `217df6b7`). Caliber (user ask_user all A):
  ① used = session-level accumulation (`usage_records.parent_run_id = parent session id`, reuse `tokensForParentRun`, **zero DAO changes**);
  ② Envelope reuse `error` + `detail` (`budget_exceeded`, the same shape as the existing flow-limited envelope);
  ③ Return fields = `tokens_in` / `tokens_out` (backfill dead fields) + `calls`;
  ④ The wake-up message of the background run also carries a one-line usage summary. See the end of the article to complete the record.

### P2-14 Cleaning the legacy list (code category)

- **Goal**: Clear out the four items in §9 that **can be closed on the code side** (the rest are installed and tested, and are included separately).
- **Placement**: `SubAgentEngine` (14a cancels race cover / 14c gate explicit), `SubAgentTools` + new `SubAgentRunEncoder` (14b), `OrchestrationTree` + `StatsVM` / `StatsPage` (14d).
- **Red line**: Zero impact when there is no budget configuration; no changes to DAO (zero changes to the ledger test stand-in); `OrchestrationBudget` itself does not change.
- **Acceptance**: Cancel the race condition and no longer leave non-final registry entries; the usage fields of `subagent_list` and `subagent_get` are consistent; the distribution with an upper limit but no session root is left with a warn; the arrangement tree of the statistics page displays "used/budget/remaining".
- ✅ **MERGED** (2026-10-03, PR **#35** / squash `f518a65d`). See the end of the article to complete the record.

### P2-15 §9.2 #7 The second half - the remaining balance will be sent to the distribution envelope (candidate closing)

- **Goal**: Let the **parent model** read the **remaining amount** of the planning budget in the envelope of each distribution, thereby self-throttling in advance (previously, it could only be read from the rejection reason after hitting a wall).
- **Placement**: `SubAgentEngine` (`checkOrchestrationBudget` returns `BudgetGate(refusal, remaining)`; `DispatchResult.Ok` adds `budgetRemaining`), `SubAgentTools` (gives headroom to the encoder), `SubAgentRunEncoder` (`encodeRun` adds optional parameters + condition keys).
- **Caliber**: `remaining = upper limit − distribution time has been spent`, **this run has not been counted yet** (consistent with the gate pre-flight contract D8); **no upper limit ⇒ no key** (unchanged byte by byte); `0` is reported as usual.
- **No closing**: Reject envelope (where remaining is always 0), `subagent_get` / `subagent_list` (registry has no upper limit).
- **Acceptance**: When there is no budget configuration, the distribution envelope is consistent with P2-14 byte by byte; after the upper limit is configured, the distribution return body contains `budget_remaining` and is equal to "upper limit - spent".
- ✅ **MERGED** (2026-10-03, PR **#36** / squash `e394e221`). See the end of the article to complete the record.

### P2-10 (optional, **decision frozen**) recursive guard relaxation

- Depth cap + budget per tier, only if "expert chain relay" is required. **Not available in this period** (D11).
- ★ **2026-10-03 Review conclusion: There is no demand at this stage ⇒ Freeze as "items to be triggered"** (non-remaining defects, not included in the closing list).
  - Basis: The three defaults (all-purpose/hybrid/one parent and multiple children) are all one-layer structures**; §3.2 has verified that "full tool surface + dispatch" zero code is available, and the parent **serial dispatch twice** can replace nesting.
  - The cost is underestimated: instead of adding the `depth` parameter - together with **budget attribution** (P2-13 session-level cumulative caliber) / **cancel propagation** (`executionJob` only passes one level) / **concurrency upper limit** (flat count) / **ledger attribution** (`parentRunId` single chain → tree) is redone everywhere, and it is exactly on the known limit of §9.2.
  - **Trigger conditions** (Card is opened only when any one of them is met): ① The actual installation test has been passed, and "the parent must subcontract, and the parent cannot do it himself" repeatedly appears in actual use; ② The P2-13 budget gate and account book ownership caliber has been installed and verified to be stable.

---

## 5. dependency graph

```
P2-11 (Account) ─┬─────────────→ P2-12 (Display) ──→ P2-13 (Execution)
           └→ (By the way) T-03 Fake agent retest
P2-01 (two single points) ─┬→ P2-02 (tool-by-tool switch)
               ├→ P2-04 (sub-independent surface) ← Requires "Assistant Analysis Single Point" of P2-01
               └→ P2-06 (Expert Definition) ← Requires "Assistant Analysis Single Point" of P2-01
P2-06 → P2-07 (budget) → P2-08 (keep alive)
P2-05 (palette) serves the UI of P2-06
```

---

## 6. Pending (postponed, not in this issue)

> ★ For the complete list of remaining items after the second phase is closed (installation acceptance/known limitations/suspicious points during walkthrough), please see **§9**.

1. Daily cap (D15 post-fix).
2. Recursive Guard Relaxation/Expert Chain Relay - ★ **frozen (D11, reviewed on 2026-10-03)**, to be triggered; see §4 P2-10 for triggering conditions.
3. "This conversation temporarily overwrites the default" (don't do it).
4. T-02 failed path actual measurement.
5. skill-tester / external-automation Actual measurement of two paths (according to "same throat point" accounting).

---

## 7. Critical Path Quick Check

- Warehouse: `wuyhong715/rikkalaw-agent-pure`; master = `f518a65deabb0666d35412127cee1e9ef8b418c3` (after P2-14 merge)
- Container working copy: `/tmp/pure-t01` (`/workspace/vps.sh 'cd /tmp/pure-t01 && …'')
- Module: `app/` (UI·Service·Data) + **`ai/` (AI Core: provider/StreamingChunk/Usage)**
- First issue documents: `/workspace/rikkalaw-pure/` (HANDOFF.md/PLAN.md/PROJECT.md/TASKS.md/TASK_PLAN.md)
- This document in this issue = `PHASE2.md`

---

## 8. schedule

| Card | state | evidence |
|---|---|---|
| **P2-11a** TokenUsage semantic correction + provider completion | ✅ **Merged** | PR **#13**, squash `d11fb4a1`, CI green (assembleDebug + unit tests) |
| **P2-11b** Full provider source field completion (8 producers) | ✅ **Merged** | PR **#14**, squash `2ff65d11`, CI green |
| **P2-11c** Usage ledger storage layer (Room new table + retention period cleaning) | ✅ **Merged** | PR **#15**, squash `9445f178` (★ independent library file `usage_ledger.db`, ​​not merged into AppDatabase) |
| **P2-11c2** Collection single point wiring (provider parsing point + purpose context) | ✅ **Merged** | PR **#16**, squash `147195f9` |
| **P2-11d-1** Cost Calculation + **Freeze on Write** (Price Model + Peak and Valley Window) | ✅ **Merged** | PR **#17**, squash `b1a87761` |
| **P2-11d-2** Ledger export CSV/JSON (`usage_export` tool group, off by default) | ✅ **Merged** | PR **#18**, squash `31aa2fd0` |
| **P2-11d-3** Price list injection entry (`usage_get_prices` / `usage_set_prices` whole table replacement + audit) | ✅ **Merged** | PR **#19**, squash `f8145014` |
| **P2-11d-4** Set page price UI (the 4th tab of the model form "Price") | ✅ **Merged** | PR **#20**, squash `51f56908` |
| **P2-01** Tool surface 6→1 + Assistant parsing single point | ✅ **Merged** | PR **#21**, squash `7a76c2c8`, **CI is green in the first round** (1996 tests / 0 failures, including 17 new single tests) |
| **P2-02** Tool-by-tool switch (`Assistant.disabledLocalTools`) | ✅ **Merged** | PR **#22**, squash `4e68d9b6`, **CI is green in the first round** (2004 tests / 0 failures, including 8 new single tests) |
| **P2-04** Sub-agent independent tool surface + headless bottom line (T-09 semantic upgrade) | ✅ **Merged** | PR **#23**, squash `0526e975`, **CI is green in the first round** (2018 tests / 0 failures, including 26 cases of `SubAgentSurfaceTest`) |
| **P2-06a** Expert Definition Data Layer (`AgentDefinition` library + parser + synthesizer) | ✅ **Merged** | PR **#24**, squash `b0fc4972`, **CI is green in the first round** (2055 tests / 0 failures, including 37 new single tests) |
| **P2-06b** Switch truth source (deprecated `Settings.subAgents`) + expert writing tool (`subagent_create/update/delete`) | ✅ **Merged** | PR **#25**, squash `81b8ad8c`, **CI first round double run all green** (**2060 tests / 0 failures / 0 skipped**, 2055 → +5; local harness `OK (45 tests)`) |
| **P2-06c** Expert library UI completion (tool surface / MCP / skills / namespace selector + D9 UI wiring) | ✅ **Merged** | PR **#26**, squash `7b723fca`, **CI first round double run all green** (**2088 tests / 0 failures / 0 skipped**, 2060 → +28; local harness `OK (28 tests)`) |
| **P2-05** Tool Palette (continued from `ToolCatalogSource.LOCAL`) | ✅ **Merged** | PR **#27**, squash `c4d69b74`, **CI first round double run all green** (**2103 tests / 0 failures / 0 skipped**, 2088 → +15; local harness `OK (40 tests)`, including `ToolCatalogTest` regression) |
| **P2-07** Budget settings (assistant level per orchestration token upper limit + expert coverage + concurrent UI) | ✅ **Merged** | PR **#28**, squash `e2aacb1e`, **CI double run all green** (**2118 tests / 0 failures / 0 skipped**, 2103 → +15; local harness `OK (15 tests)`) |
| **P2-08** Keep alive during the scheduling period (the sub-run holds FGS throughout the process) | ✅ **Merged** | PR **#29**, squash `6cb3559b`, **CI three runs all green** (push `37091194979` + PR `37091205626` + master `37091872218`; **2124 tests / 0 failures / 0 skipped**, 2118 → +6; local harness `OK (8 tests)`) |
| **P2-12a** Streaming collection completion (F1: `streamText` entry ledger + streaming point package context) | ✅ **Merged** | PR **#30**, squash `10cd571f`, **CI three runs all green** (push `37093470273` + PR `37093477515` + master `37094247629`; **2129 tests / 0 failures / 0 skipped**, 2124 → +5; local harness `OK (5 tests)`;selfcheck 18/18) |
| **P2-12b** Round view (footer upgrade + expandable step by step + estimation vs real annotation) | ✅ **Merged** | PR **#31**, squash `e2a14cef`, **CI double run all green** (push `37098569754` + PR `37098572227`; **2142 tests / 0 failures / 0 skipped**, 2129 → +13; local harness `OK (13 tests)`; selfcheck 55/55) |
| **P2-12c** Statistics page extension (by assistant/day/purpose/model) | ✅ **Merged** | PR **#32**, squash `4c06a69a`, **CI double run all green** (push `37102306888` + PR `37102309515`; **2164 tests / 0 failures / 0 skipped**, 2142 → +22; local harness `OK (22 tests)`; selfcheck 122/122) |
| **P2-12d** Arrangement tree page (parent→child; entry statistics page) + **child run ownership write** | ✅ **Merged** | PR **#33**, squash `395ac707`, **CI double run all green** (push `37104995022` + PR `37105001462`; **2190 tests / 0 failures / 0 skipped**, 2164 → +26; local harness `OK (26 tests)`; selfcheck 149/149) |
| **P2-13** Budget execution and usage return (check summary before distribution → reject delivery if exceeding limit; return usage summary after sub-run) | ✅ **Merged** | PR **#34**, squash `217df6b7`, **CI three runs all green** (push `37107283538` + PR `37107291788` + master `37108064782`; **2206 tests / 0 failures / 0 skipped**, 2190 → +16; local harness `OK (16 tests)`;selfcheck 67/67) |
| **P2-14** Clean up the remaining list (cancel the bottom line / list usage / make the gate explicit / budget footer) | ✅ **Merged** | PR **#35**, squash `f518a65d`, **CI three runs all green** (push `37110355416` + PR `37110360533` + master `37111117701`; **2217 tests / 0 failures / 0 skipped**, 2206 → +11; local harness `OK (33 tests)`;selfcheck 67/67) |
| **P2-15** §9.2 #7 Second half (the remaining balance will be sent to the distribution envelope) | ✅ **Merged** | PR **#36**, ​​squash `e394e221`, **CI double run all green** (push `37113278363` + PR `37113286116`; **2223 tests / 0 failures / 0 skipped**, 2217 → +6; local harness `OK (15 tests)`; selfcheck 43/43) |
| **P2-26** D6 (remainder) statistics page four-dimensional card supplement `tok/s` | ✅ **Merged** | PR **#47**, squash `e45e383c`, **CI double run all green** (push `37144065910` + PR `37144070287`; **2245 tests / 0 failures / 0 skipped**; local harness `OK (35 tests)`; selfcheck 12/12) |
| **P2-27** D3 Audio/Video Input (Inlet + Transport + Subagent) | ✅ **Merged** | PR **#48**, squash `100f226e`, **CI double run all green** (push `37145532436` + PR `37145539595`; **2260 tests / 0 failures / 0 skipped**; local harness `OK (10 tests)`; selfcheck 20/20) |
| **P2-28** D4 (grouped half) four protocol level switches are removed into the "Advanced/Experimental Function" card | ✅ **Merged** | PR **#49**, squash `664bba35`, **CI double run all green** (push `37147889428` + PR `37147894187`); selfcheck 13/13 (no new single test, pure UI shift + trilingual 2 strings) |
| **P2-29** D5 (residual) `mcp_update` retains the original state when `enabled` is omitted | ✅ **Merged** | PR **#50**, squash `695778a3`, **CI double run all green** (push `37148688416` + PR `37148690107`); selfcheck 8/8 (no new single test, tool description + default value correction) |

> ★ **2026-10-03~04 Acceptance repair batch (ACCEPT-FIX) + follow-up card** (original = `ACCEPT-FIX.md`, only the registration number and sha are registered here): P2-16 `13d518c0` · P2-17 `7a09b759` · P2-18 `b3436497` · P2-19 `bafddbe2` · P2-20 `44a5db0b` · P2-21 `1dec9d2d` · P2-22 `9ff6821c` · P2-23 `84e2a288` · P2-24 `8ef376bb` · P2-25 `5a591ed2` · P2-26 `e45e383c` · P2-27 `100f226e` —— Corresponds to D11 · D8/D9 · D6 · D1 · D12 · D4 · D5 · D7 · D10 · D6 (remaining) · D3 **Close all**.
> ★ **2026-10-04 Final two cards**: P2-28 `664bba35` (D4 half group) + P2-29 `695778a3` (remaining D5 `mcp_update`) - **D4 / D5 are now fully closed** (i18n is released by P2-20, installation class release is by P2-22).
> **Current master=`695778a3`, 50 PRs are all merged, 0 open PR / 0 open issue. **

**P2-11a Delivery**:
- `ai/core/Usage.kt` added `cachedTokensReported` / `cacheMissTokens` / `reasoningTokens` (all default = **not reported**); `cachedTokens` retains old semantics (persisted messages + SQL statistics projection `$.usage.cachedTokens` compatible).
- `merge()` retains the total** reported by **provider, and only falls back to summation when missing - **has been verified to be no-op** for all 10 recording streams (`total == prompt + completion`, inconsistency number 0).
- `ChatCompletionsAPI.parseTokenUsage` fills in the source field for OpenAI compatible dialects (OpenAI nested / Moonshot top-level / DeepSeek `prompt_cache_hit_tokens` + `prompt_cache_miss_tokens`).
- Tests: `UsageTest` +6, `ChatCompletionsUsageParsingTest` +1.
- **Zero behavioral changes** to the default path (no production code to populate new fields except for OpenAI compatible parsers).

**P2-11b delivery**: All 8 producers complete the source fields (Google streaming + non-streaming / ChatCompletions streaming / Responses streaming + non-streaming / Claude streaming + Provider); `TokenUsage` adds `cacheWriteTokens` (Anthropic cache write, originally parsed and discarded); `ClaudeProvider.sum()` no longer loses fields and costs; Claude Streaming decoder no longer throws exception when encountering explicit `null`; 3 new test files.

**Next step = P2-11c**: ① Collection layer single point (`ai/ui/StreamChunkHandler.kt:338`) + `purpose` classification; ② `UsageRecord` table (Room + migration). After **P2-11d**: Export and price list.

### P2-11c usage ledger storage layer ✅ Merged (2026-10-02, PR #15 / squash `9445f178`)

Delivered: `app/src/main/java/me/rerere/rikkalaw/data/usage/` Five new files + one single test (+396 lines, **zero existing file changes**).

- `UsagePurpose` (12 categories: MAIN/TOOL_LOOP/COMPACTION/TITLE/SUGGESTION/MEMORY_EXTRACT/SUBAGENT/CRON/WORKFLOW/SKILL_TEST/TRANSLATION/UNKNOWN, stored by enumeration name).
- `UsageRecordEntity` (`usage_records`: **one row per model round trip**, only metadata is stored but not message content; with the provenance column of P2-11a, `cached_tokens_reported=false` can separate "not reported" from "reported 0"; the cost column is left blank and frozen when written, waiting for P2-11d price list).
- `UsageRecordDao` (insert / latest / since / count / summary by orchestration root token = P2-13 budget gate input / retention period delete).
- `UsageLedger` (write + cleaning at most once per day for 90 days; `UsageRecordMapper` pure mapping + retention arithmetic, can be tested without Room).
- Single test `UsageRecordMappingTest` 4 examples (column-by-column mapping with nullable provenance / unreported cache remains unreported / purpose round trip / 90-day boundary).

★ **Architecture decision: The independent library file `usage_ledger.db` is not merged into `AppDatabase`**. Reason: `ImportedDatabaseReconciler` hard-binds DB version / Room **identity hash** / fork-only table DDL, and `ImportedDatabaseReconcilerTest` directly compares (version number, identityHash, file name, AppDatabase) from `app/schemas/me.rerere.rikkalaw.data.db.AppDatabase/NN.json` Declared everywhere); and the identity hash **can only be produced by the Room compiler**, there is no local Android SDK and cannot be pre-generated ⇒ Merging into the main library will inevitably burn two rounds of CI, and that path has a crash history of issue #105. Independent library: telemetry will never touch the main library migration chain, and retention period cleaning will not touch user messages; the ledger will not be joined if it has no foreign keys, just read it by id; if the version is stopped at 1, the entire database will be discarded and rebuilt if the shape changes. Cost = Cross-database SQL join is not allowed, statistics/export changes to memory join. **If you want to merge it back to the main database in the future**: two rounds of CI hash exchange + handwriting the new table DDL into the reconciler's table list.

Local verification: Add `room-common-jvm-2.8.4.jar` to the VPS kotlinc tool chain (★ **DAO annotation `@Dao/@Query/@Insert` in the `-jvm` variant; entity annotation `@Entity/@ColumnInfo/@Index/@PrimaryKey` in `room-common`**, the two are not the same thing) → real compilation + `OK (4 tests)`; The defect of `ktest.sh` has been fixed (originally, JUnit will continue to run if the compilation fails, resulting in "class not found" instead of the real cause. Now we first determine whether "class is generated"). CI went green in the first round.

**P2-11c2 (acquisition wiring) to be done**: ★Verified `providerManager.getProviderByType(...)` is the only provider parsing point in the entire app** - `GenerationLoop.kt:509`, `ChatService.kt:2353/2403/2896`, `TranslationHandler.kt:37` All five text generation call points must be used. ⇒ Apply the `Provider` decorator (Kotlin interface delegate) here to **cover the main round/title/suggestion/compression/translation** at once without changing any call points; `purpose` is injected by the environment context (`stepIndex>0` in the main round determines TOOL_LOOP).

### P2-11c2 acquisition single point wiring ✅ Merged (2026-10-02, PR #16 / squash `147195f9`)

**Where to connect**: There are only five call points for text generation in the whole app, all passed through `providerManager.getProviderByType(...)` (`GenerationLoop:509` main loop / `ChatService:2353,2403,2896` title·suggestion·compression/`TranslationHandler:37` translation) ⇒ The decorator is hung at **provider resolution**, with zero call point changes.

- `ai/ProviderManager`: Added optional `providerDecorator: ((Provider<*>) -> Provider<*>)? = null`, hung in the **bottom layer `getProvider`** (⇒ `getProvider` and `getProviderByType` are each covered once, without repeated packaging), default null is returned as is ⇒ The path without decorator remains unchanged byte by byte.
- `app/.../data/usage/UsageRecordingProvider.kt`: The Kotlin interface delegate wraps the provider and only overwrites `generateText`; **Transparent transmission** (delegate result is returned as is), failure to write the library is swallowed and logged - the chat round will never fail due to telemetry failure.
- `UsageCallContext.kt`: Use the coroutine context (`AbstractCoroutineContextElement`) instead of the Provider interface - because the "purpose" is only known by the call point, and a round and its tool continuation share the same provider instance. Undeclared = `UNKNOWN`, **never defaults to MAIN** (unwired paths must be visible).
- `UsageCallRecorder.kt`: The decision-making form is testable - write a line if usage is present / **If usage is not reported at all, do not write it** (writing 0 lines is equal to lying and polluting the mean) / The writing library throws an exception → `Failed` does not affect the call / `CancellationException` is thrown as is (telemetry is not allowed to swallow cancellation) / No context → `UNKNOWN`.
- Purpose annotation: `GenerationLoop` main round `MAIN`, tool continuation `TOOL_LOOP` (`generateInternal` adds `stepIndex: Int = 0` parameter + unique call point parameter); `ChatService` → `TITLE`/`SUGGESTION`/`COMPACTION`; `TranslationHandler` → `TRANSLATION`.
- Single test `UsageCallRecorderTest` 4 examples (fake DAO). **Local real running test `OK (4 tests)`**; CI is green in the first round.

★ Technique: Use **bracket matching scan** (including skipping of brackets within the string) for multi-line call packages instead of relying on string matching; read back with `git diff -U2` after the change (including `withTimeout` where the brackets are embedded).

**P2-11 Remaining: 11d** - Export CSV/JSON + price list (provider level is based on model + peak and valley; agent injection entry requires ALWAYS_ASK + audit + whole table version replacement), cost **frozen when writing** `priceVersionId`/`costMicros` (column is already in the table, to be filled in).

### P2-11d-1 Costing + frozen on write ✅ Merged (2026-10-02, PR #17/squash `b1a87761`)

**The price does not have any built-in numbers** (the hard-coded price list will expire, wrong numbers are worse than no numbers) ⇒ Third-level sources: `Model.pricing` (new, settings page editable) → `Model.pricePromptPerToken/priceCompletionPerToken` (per-token metadata published by the provider, such as OpenRouter `/models`, calculated out of the box) → **If none, null is recorded, never 0**.

**Peak and valley modeling** (according to M09’s verified DeepSeek real caliber: 09:00-12:00 and 14:00-18:00, Beijing time, Monday to Friday are peak hours, the rest are half price ⇒ **Two windows**):
- `PeakWindow(startMinute, endMinute, zoneOffsetMinutes, daysOfWeek)` - **Stores UTC offset but does not store IANA time zone id** ⇒ The parser uses pure integer operations and does not rely on the calendar library; supports **cross-zero window**; ISO Monday is the first day (1970-01-01 Thursday ⇒ +3 shift).
- Partially filled off-peak rows inherit the uncovered peak numbers.

**★ Billing invariant (error-prone) **: Cache hits and cache writes** are counted within `promptTokens`** (P2-11a/b normalization: Claude = input + cacheRead + cacheWrite; OpenAI/DeepSeek details are embedded) ⇒ `Billing input = prompt − cached − cacheWrite`, to avoid repeated billing; the cache read/write price is not set to **return to the input price** (does not fall back to free).

**Freeze while writing**: `UsageRecordingProvider` calculates `costMicros` + `priceVersionId` immediately after the call returns and writes it into the row (editing the price cannot rewrite the history). **The version id is derived from the rate content** (the first 12 digits of SHA-1 of `branch|quad-price`) - only changes when the price is changed, no need for manual bumping, and comes with "full table version" semantics.

**Verification**: Local `OK (18 tests)` (`UsagePriceResolverTest` 13 Examples: inside and outside the window, **boundary exclusive**, weekend filtering and Monday recovery, cross-zero point, partial off-peak inheritance, no price item→null, metadata fallback, cache read does not count, cache write only counts once, no cache price fallback, version id stability and sensitivity; `UsageCallRecorderTest` +1 Example: cost freeze implemented). CI Green (~13 minutes this round).

**11d Remaining**: ① Export CSV/JSON to `/workspace/exports/`; ② Setting page UI (model provider page per model price + peak and valley window + verification); ③ agent injection portal (ALWAYS_ASK + audit + whole table version replacement).

---

## P2-11d-2/d-3/d-4 completed record (2026-10-02)

### 11d-2 Export - PR #18, CI first round green
- New tool `usage_export` + pure logic `UsageExport.kt` (8 single tests): RFC 4180 escaping, column order and header homology, null → empty cell, file name determinism (`usage-ledger-20261002T133000Z.csv`), JSON round-trip still distinguishes `cachedTokensReported=false`.
- Drop point `~/exports/` (`AgentWorkspace.expand` ⇒ `<filesDir>/workspace/exports/`).
- The new tool group `LocalToolOption.UsageLedger` (`@SerialName("usage_ledger")`) is **off by default** and does not plug in schema tokens for each session; add a line of switches (en+zh) to the local tool in the settings page assistant.
- Envelopes: files/rows/truncated_at_limit/window/totals (with `costed_rows`, `unpriced_rows` - ​​unpriced ≠ 0).
- **Deliberately not entering ALWAYS_ASK**: only read the local ledger + only write the agent's own workspace.

### 11d-3 Price Injection Portal - PR #19
- Two tools: `usage_get_prices` (read-only and no approval: the entire table + content derived version number + unpriced model list), `usage_set_prices` (whole table replacement).
- Write path: `replace_all_prices=true` safety catch (returns `confirmation_required` when the model has wrong semantics, does not clear silently) → `UsagePriceTable.validate` → **first** open the `agent_runs` audit (new kind `price_table`) → if there are rejected items, audited `failed` and zero is written → the application is successful `succeeded`.
- Pure logic `UsagePriceTable.kt` (11 single tests): no rate/negative number/non-limited/duplicate key/window out of bounds each with a clear reason; payload↔`ModelPricing` mapping; derivation of the entire table version number content (same as per-call in 12-digit hexadecimal).
- The replacement is positioned by **provider/model UUID**, the provider with the same name will not be priced; the model absent in the table will have `pricing=null` (unpriced) instead of 0.
- ★ **CI first round red**: `UsageTools.kt:434 Unresolved reference 'copy'` - `ProviderSetting` is sealed, `copy(models=…)` does not exist in the parent type. Use the project's existing `ProviderSetting.editModel(model)` instead (replace by model.id). Fixed and running again.
- ★ Lesson: The sealed parent class cannot generalize copy; all models that change provider should use `addModel / editModel / delModel / copyProvider`.

### 11d-4 Set page price list UI - PR #20
- The fourth tab of the model form "Price": 8 rates (input/output/cache read/cache write, plus the same four items for idle periods, switch control) + one line of text during peak hours.
- Number **Save as text and then parse**: The half-finished `2.` will not overwrite the saved rate, and will be written only if the parsing passes; empty = null, do not write 0.
- Peak window text syntax (pure logic `UsagePeakWindowText.kt`, 10 single tests): `1-5 09:00-12:00, 14:00-18:00 @+08:00`; week crossing (`5-1`), zero point crossing (`22:00-02:00`), offset `±HH:MM` Parsing and range verification, integer/sequential number compression, formatting ↔ parsing round trip.
- The verification prompt is the same as `usage_set_prices` (both use `UsagePriceTable.validate`). What the form rejects is exactly what the ledger will reject.
- ★ Lesson: `kotlinx.serialization.json.Json` will be misjudged as existing by the "substring inclusion" check (`...json.Json` ⊂ `...json.JsonObject`) ⇒ The import must match the entire line.
- ★ Lesson: CI is only triggered on `push: master|feat/**` and PR** whose target is master ⇒ Stacked PR must be rebase to master + change base to master, otherwise it will never be triggered.

### Precipitation of work method
- The local kotlinc harness caught 3 true errors in this round (two wrong expectations I wrote + a pure logical dependency missed transmission and no class was produced); **CI first round** caught 1 true error (sealed copy) + 1 self-injury (the resource string only wrote one language).
- Sanka insists on "pure logic is tested locally first, and Compose/Android is tested through CI": a total of **29 new single tests** (8 + 11 + 10) on the pure logic side.

### Close (2026-10-02 16:30 Beijing / 08:30 UTC)

All three cards are merged into master: **11d-2 #18 → `31aa2fd0`**, **11d-3 #19 → `f8145014`**, **11d-4 #20 → `51f56908`**. **Current master = `51f56908`**, P2-11 has been collected so far (a / b / c1 / c2 / d-1 / d-2 / d-3 / d-4 have all landed).

The CIs of the three cards are not green in one go: 11d-2 is green in the first round; 11d-3 is red in the first round (sealed `copy`) → green after repair; 11d-4 is red in the first round (the resource string of a language is omitted, caused by me) → red in the second round (the types of `PeakWindow` and `PriceWindowSpec` do not match) → green in the third round. **Next card: P2-01** (Tool surface assembly 6→1 + assistant parsing single point, pure refactoring with zero behavior changes).

---

## P2-01 completed record (2026-10-02, PR #21 / squash `7a76c2c8`, **CI green in the first round**)

Pure refactoring, zero behavioral changes. Two single points, P2-02 / P2-04 / P2-06 are used.

### ① Tool face assembly 6 → 1

The original six `localTools.getTools(assistant.localTools, …)` call points (WorkflowEngine / CronJobWorker / ChatService fast path / ChatService rerun / ChatService regular round / ChatToolFactory) each have **handwritten** `ToolInvocationContext`. T-04, T-09, `show_image` modal repair requires changing 4~5 literals each time, and if one is missed, it will drift.

- ✨ `data/ai/ToolSurfaceResolver.kt`: `resolve()` is the **only** caller of `LocalTools.getTools` in the whole app; `chatContext` / `fastPathContext` / `headlessContext` / `contextless` is the only entrance to the real call point to construct the context.
- ✨ `data/ai/tools/ToolInvocationContexts.kt`: The only source of context **field values**; **only eats basic types** (does not rely on `Assistant`/`Model`), so it can be tested on a bare JVM.

**grep evidence**: `grep -rn "localTools.getTools(" app` → only 1 hit, within resolver. Three context shapes **Field-by-field reproduction** (with fast-path's `isHeadless=false`, default `modelCanSeeImages=true`, and "model cannot see schema" path without model-derived flag).

### ② Assistant Analysis More → 1

✨ `data/ai/AssistantResolver.kt`: `byId` / `current` / `forConversation` / `forWorkflow`, `forWorkflow` absorbs the "persistent authoringId → scan the first assistant with Workflows" of the workflow engine and returns the `Source` (so the condition of "note the details loudly" is accurately retained).

- `Settings.getCurrentAssistant` / `getAssistantById` / `findAssistantById` Three extensions **changed to delegates** → This alone brings ~40 UI call points into the same implementation.
- The engine side is rerouted one by one: ChatService ×5, ChatList, SubAgentEngine ×2, CronJobWorker, WorkflowEngine, ConversationRoutes ×2, AssistantDetailVM ×2, DoctorChecks.
- ★ The semantic difference is made explicit: `getAssistantById` is nullable, while `getAssistantById(id) ?: getCurrentAssistant()` will **silently change to another assistant**; now this difference is reflected in the API (`byId` vs `forConversation().assistant`) and is no longer an accident at each call point.

### Verification (hard evidence)

- **CI run `36987557848` (push) / `36987647048` (PR) double green, 14 steps full success**.
- Single test report actual pull check (artifact `unit-test-report`): full warehouse **1996 tests / 0 failures / 0 skipped**; three new categories are counted category by category - `ToolSurfaceResolverTest` 5, `AssistantResolverTest` 6, `ToolInvocationContextsTest` 6 (total 17).
- ★ **Local kotlinc harness** (new construction method): Use **faithful stub** (Tool/Model/Assistant/Settings/LocalTools, signature copies the real source code) to compile two real resolver files + three real test files, plus one **harness-only `SmokeCalls.kt`, line by line reproduction of the real call point (Android Coupling, local compilation is not possible) The calling shape** - named arguments and overloading are all included. Result: **17/17 Green, smoke file compiles passed** ⇒ Every parameter name/overload used in the call point does exist.
- ★ Harness caught 1 true error: In `AssistantResolverTest`, I wrote the expectation of `current(assistants, unknown id)` as the second assistant, but it is actually the **first** (secret semantics).

### Intentionally not covered (written in PR)

`ChatService` still has two assembly points in the wide chat surface (workspace/cold-memory/skill/MCP/compaction) overlaid on the local surface. To unify them, four real behavioral differences (search gating, MCP illegal name processing, progressive directory, compaction) need to be parameterized - then it is not a zero-risk refactoring, leaving it to subsequent cards.

### Construction method precipitation

- **stub + smoke compilation method**: Android coupling files (ChatService, etc.) cannot be compiled locally, but by replacing the true dependencies of the **new files** with faithful stubs, and then using a smoke file to copy the calling shape, errors such as "import/overloading/named arguments" can be swept away locally without burning CI rounds.
- **Patcher Discipline**: Use the python script `(file, old, new, count)` + **count assertion** to modify existing files. Read the entire file before modifying it and then write it to disk after modifying it. If there is a mismatch, the entire batch will not be written. This eliminates half-way reconstruction.
- ★ `git push` on VPS: `http.extraHeader` method **does not work** (reports `could not read Username`), must use URL embedded `https://x-access-token:$TOKEN@github.com/...`(TOKEN to read from `/opt/mcp-gw/env` without screen drop).
- ★ There is a pitfall when passing heredoc through `vps.sh`: the single quote `<<'EOF'` cannot appear in the entire string wrapped in local single quotes; multi-line text such as submission information is first written to the local file, base64 uploaded to /tmp, and then `git commit -F`**.

---

## P2-02 completed record (2026-10-02, PR #22 / squash `4e68d9b6`, **CI green in the first round**)

**Target**: `Assistant.disabledLocalTools: Set<String>` (default empty = fallback to status quo); the landing point is the only closing point at the end of `LocalTools.getTools()`; the UI is switched item by item in `AssistantLocalToolPage`. **Red line**: byte-by-byte equivalent when empty set.

### deliver
- **Data model**: `Assistant.disabledLocalTools: Set<String> = emptySet()`, **appended at the end** (this project's "new fields must not move existing field positions" convention).
  - Annotation `@EncodeDefault(EncodeDefault.Mode.NEVER)`: Although `JsonInstant` is `encodeDefaults = true`, the default value of this field is not written → The existing helper persists JSON **unchanged byte by byte**. **Probe actual measurement**: empty default `{"a":1}` (field does not appear) / non-default appears / defaults if missing.
- **Closing point**: `LocalTools.getTools(options, invocationContext, disabledToolNames = emptySet())`, before `needsApproval` mapping `LocalToolFilter.removeDisabled(tools, disabledToolNames)`.
  - **Empty set = No action at all** (No mutate, return the original list directly) ⇒ The tool surface is equivalent byte by byte.
  - **Delete in place** (not a new list): Because `workflow_create` captures the **same list** with the `knownToolNamesProvider = { tools.map { it.name } }` closure in the same method, it must also see the filtered collection (otherwise it will treat the closed tool names as "known tools").
- **Pure logic**: `LocalToolFilter` (no Android dependencies, bare JVM testable); `ToolSurfaceResolver.resolve()` transparently transmits `assistant.disabledLocalTools`.
- **UI**: Add an "Individual tools / tool-by-tool switch" block at the end of `AssistantLocalToolPage`, with one line for each tool Switch; the tool name **comes from the live `LocalTools.getTools(assistant.localTools)` enumeration** (not a hard-coded table) ⇒ and the actual tool surface sent to the model cannot drift**. Added 2 new strings (`values/` + `values-zh/`, other languages ​​fall back to English; the number of strings in each language is not consistent, and there is no consistency check).
- **Single test**: `LocalToolsFilterTest` (6, pure JVM: empty set is the same as instance/delete/preserve order/unknown ignore/all delete empty/survivor identity); `AssistantDisabledToolsSerializationTest` (2: key is not written by default; non-default can be looped). Total +8.

### Verify hard evidence
- CI double run all green: push `36990371044` + PR `36990406189`.
- artifact `unit-test-report`: Full **2004 tests / 0 failures / 0 skipped** (+8 from 1996 in P2-01); `LocalToolsFilterTest` 6/0/0, `AssistantDisabledToolsSerializationTest` 2/0/0.
- Local stub + smoke harness: true `LocalToolFilter.kt` / `ToolSurfaceResolver.kt` + true test compilation passed, **6/6 green**; the named actual parameters `options=/invocationContext=/disabledToolNames=` match the signature.

### Known trade-offs
- This switch only covers **local tools** (`getTools` exit); wider chat surfaces such as MCP / workspace / cold-memory / skill / compaction are not within the scope of this card (the same reason as P2-01 "2 ununified assembly points").
- UI enumeration uses `getTools(assistant.localTools)` (default empty deny-list) to get a **complete** tool list; closed tools still need to be displayed before they can be reopened.

**Next card = P2-04** (sub-agent independent tool library + T-09 semantic upgrade; relies on P2-01's assistant parsing single point).

---

## P2-04 completed record (2026-10-02, PR #23 / squash `0526e975`, **CI green in the first round**)

**Goal**: `SubAgentProfile` brings **its own tool surface** (which can include local tools and MCP that are not enabled by the parent), and upgrades the constraint semantics of the child agent from "child ⊆ parent" to "**headless security bottom line**" - only sequential confirmation/privacy/UI binding tools cannot be run unattended, and the parent-child relationship is no longer the upper limit.

### The three calibers of this round’s decision (confirmed by the user)

| question | Decide |
|---|---|
| Bottom line effective range |  |
| profile field range | Only add `localTools` + `disabledLocalTools` + `mcpServers` (skills/workspace/memory/namespace are left to `AgentDefinition` of P2-06) |
| UI ownership | This card** is pure engine + data + single test, no UI**; the configuration interface is unified by the P2-06 expert library; the real machine test is put into the last in-depth test |

### deliver

- **Data model**: `SubAgentProfile` appends 3 **nullable** fields (at the end, "new fields must not move existing field positions"), `null` = inherit from parent (= today):
  ```kotlin
  @EncodeDefault(EncodeDefault.Mode.NEVER)
  @Serializable(with = LenientLocalToolListSerializer::class)
  val localTools: List<LocalToolOption>? = null,
  @EncodeDefault(EncodeDefault.Mode.NEVER)
  val disabledLocalTools: Set<String>? = null,
  @EncodeDefault(EncodeDefault.Mode.NEVER)
  val mcpServers: Set<Uuid>? = null,
  ```
  `@EncodeDefault(NEVER)` ⇒ Existing profile persists JSON byte-for-byte unchanged (`JsonInstant` is `encodeDefaults = true`). **Probe measurement**: Nullable attributes + custom `KSerializer` can compile and work; when taking the default value, the key is not written out, non-default is written out, and if the key is missing, the default is used for decoding.
- **✨ `subagent/SubAgentSurface.kt` (new)**: `resolveChildAssistant(parent, profile)` - all three fields are null / no profile / no parent assistant ⇒ Return `null` (= inherit the parent assistant as is); otherwise synthesize a child assistant (**id and all non-tool fields inherit the parent**, only overwrite the three tool surface fields). Freeze records moved here from `SubAgentToolSurface` and grew out of `assistant` slot: `FrozenSurface(assistant?, requested?)` + `freeze / release / frozenFor / assistantFor / apply / clearAll`. `apply` runs the bottom line tool by tool.
- **`SubAgentToolSurface.kt` rewritten to pure strategies**: only `UI_BOUND_TOOL_NAMES` / `PRIVACY_SENSITIVE_TOOL_NAMES` / `INTERNAL_TOOL_PREFIX` / `ASK_USER_TOOL_NAME` / `denialReason` / `isDenied` / `safeNames` left. The hit order remains unchanged: `subagent_` prefix → `ask_user` → UI binding class → `NO_ALWAYS_ALLOW` → privacy class.
- **`SubAgentEngine.executeRun`**: Count `parentAssistant` once, and then `childAssistant = SubAgentSurface.resolveChildAssistant(parentAssistant, profile)`; the freezing condition is changed to `freezeToolSurface || childAssistant != null`; `requested` is still **only made by** `enableSubAgentToolSurface` Gating (the schema of that parameter is only described to the model when the switch is turned on); `finally` changes to `SubAgentSurface.release(conv.id)` (no-op when releasing unconditionally and unwritten records).
- **`ChatService` two assembly points** (rerun / regular round): each introduces `val surfaceAssistant = SubAgentSurface.assistantFor(conversationId) ?: assistant`, local tool / workspace / skills / coldMemory / compaction / `toolSurfaceMode` and fully changes to read `surfaceAssistant`; MCP Change **Conditional Overloading** (inherited children continue to use the global current assistant caliber, only explicit children will be parsed according to their own `mcpServers`); change `SubAgentSurface.apply` at the end.
- **`McpManager`**: Extract `private fun availableToolsFor(assistant)`, and add `getAllAvailableTools(assistant: Assistant)` overload; **The parameterless overload behavior remains unchanged byte by byte** (still use `settings.getCurrentAssistant()`). This is a targeted fix for the "MCP filters by global current assistant" quirk that still exists after P2-01, and does not affect existing callers.
- **Single test**: `SubAgentSurfaceTest` **26 cases** (subsurface synthesis 9 + frozen registry 14 + persistence 3); `SubAgentToolSurfaceTest` was reduced from 19 cases to **pure strategy 7 cases** (the entire registry test was moved into `SubAgentSurfaceTest`). Net +14.

### Verify hard evidence

- **CI double run all green**: push `36994667922` + PR `36994695964`, both `BUILD SUCCESSFUL`, `:app:testDebugUnitTest` is listed.
- artifact `unit-test-report` actual pull check: **2018 tests / 0 failures / 0 skipped** across the warehouse (compared to 2004 **+14** in P2-02). Class by class: `SubAgentSurfaceTest` 26/0/0, `SubAgentToolSurfaceTest` 7/0/0 (old 19).
- **Local kotlinc harness** (`p204/harness.py`): true stub + true `SubAgentRun.kt` / `SubAgentToolSurface.kt` / `SubAgentSurface.kt` / `ToolApprovalDefaults.kt` / `Json.kt` + true two test files ⇒ **`OK (33 tests)`**(26 + 7), exit code 0.

### Residual citation checking

- `grep` full position: `SubAgentToolSurface.apply/freeze/release/frozenFor/clearAll/FrozenSurface` **0 hits**; the only remaining policy calls are `SubAgentTools.kt:212/217` (`isDenied` / `denialReason`) and `SubAgentEngine.kt` (`safeNames`).

### Construction method precipitation

- The combination of **`@EncodeDefault(NEVER)` + nullable + custom serializer** uses a one-time probe to run on the VPS before connecting to production (save a round of CI).
- **The patcher anchor point must prevent "substring accidental injury"**: `addAll(createWorkspaceToolsIfReady(...))` appears once at the 8-space and 20-space indentation. Pure substring matching will hit 2 places ⇒ The anchor point has the leading `\n` and the exact indentation. Counting assertions come to the rescue again (`expected 1, found 2` → the entire batch is not written).
- **Three pitfalls of **harness**: ① One file cannot contain two `packages`; ② Compiling `ai/core/Tool.kt` will trigger kotlinx.serialization **Compiler plug-in internal error** (its `execute` uses `UIMessagePart`), the way to stop the loss is to replace it with a stub; ③ Missing stub references will be "unresolved" Reference" is exposed in the form and can be completed one by one.
- ★ Stacked PR trap (inherited from the lessons of P2-11d-4): This card is directly connected to the master, there is no stacking, and the CI is triggered in the first round.

**Next card = P2-06** (Expert definition: `AgentDefinition` Room entity + `subagent_*` management tool + expert library UI; rely on the assistant of P2-01 to parse the single point, and incorporate the three fields of P2-04 into the expert definition).

---

## P2-06 Expert Definition - Card Removal and Caliber (2026-10-02 Final decision)

**Three calibers (user confirmed)**
1. **Library placement**: Independent Room library file `agent_definitions.db` (imitation of P2-11c’s `usage_ledger.db`). Zero `AppDatabase` migration risk (identity hash can only be generated by Room compiler ⇒ CI rounds must be burned when merged into the main library); cost = no chat backup import/restore link. **Note the difference from the ledger: the definition is user data**. If the shape changes, it must be migrated and the database cannot be lost and rebuilt.
2. **Split 3 PRs**:
   - **P2-06a** (merged) data layer + Definition → Helper compositor + name parser - **Pure Addition**
   - **P2-06b** Switch truth source (**Deprecated** DataStore `subAgents`) + `subagent_create/update/delete` + `ALWAYS_ASK` + `agent_runs` Audit (`kind=agent_def_write`)
   - **P2-06c** Expert library UI completion (tool surface / MCP / skills / namespace selector) + D9 namespace wiring
3. **Old profile**: **Directly obsolete** DataStore's `subAgents` key, only recognizes new libraries (old ones need to be rebuilt manually).

## P2-06a completed record (2026-10-02, PR #24 / squash `b0fc4972`, **CI green in the first round**)

**Pure addition**: 8 new files + `DataSourceModule.kt` **+11 lines** (3 `single`). `SubAgentProfile` / `Settings.subAgents` This card does not touch.

### deliver
| document | OK | effect |
|---|---|---|
| `data/agentdef/AgentDefinition.kt` | 117 | `@Entity("agent_definitions")`; `localTools`/`disabledLocalTools`/`mcpServers` follows the **null = inherit parent** of P2-04, and extends to `skills` and D9 `slug`; id always stores **string** (no experimental uuid type is introduced, no serializer is nailed) |
| `data/agentdef/AgentNamespace.kt` | 96 | D9 slug / path pure function |
| `data/agentdef/AgentDefinitionConverters.kt` | 39 | `@TypeConverter`: `List<LocalToolOption>?` / `Set<String>?` ↔ TEXT |
| `data/agentdef/AgentDefinitionDao.kt` | 50 | CRUD; name `COLLATE NOCASE` (same set of "same name" definitions as the parser). ★ DAO methods** cannot take Kotlin default actual parameters** (Room generates override, which cannot be synthesized by `$default` of the interface) |
| `data/agentdef/AgentDefinitionDatabase.kt` | 50 | Standalone library `agent_definitions.db`, ​​version 1, `@TypeConverters` |
| `data/agentdef/AgentDefinitionRepository.kt` | 148 | One cache serves two types of consumers: UI requires `StateFlow`, `LocalTools.getTools` **not suspend** ⇒ `snapshotBlocking()` (precedent = `BrowserPreferences.snapshotBlocking()`). `AppScope` warms up, exceptions during startup only leave the cache empty, and **does not swallow CancellationException** |
| `data/agentdef/AgentDefinitionResolver.kt` | 63 | Ported from `SubAgentProfileResolver`, the contract and failure text remain unchanged |
| `data/agentdef/AgentDefinitionSynthesis.kt` | 53 | `toAssistant(parent)` |

### key decisions
- **Serialization reuse `LenientLocalToolListSerializer`** (the same one as `Assistant.localTools`) ⇒ It is impossible for the two encodings to drift; unknown tool subclasses are **discarded element by element** rather than the entire line being unreadable; `null` (inherited) will never loop back to "null".
- **The synthesizer deliberately does not overwrite** `id` / `systemPrompt` / `chatModelId`: ① `id` - the derived assistant is never dropped into the library, and retaining the parent id allows any mischeck to still hit the real assistant (otherwise, it will silently fall back to the global current assistant); ② `systemPrompt` - the engine has prefixed the expert prompt word to the task (from #36), set it again = repeated delivery; ③ `chatModelId` - priority belongs to `resolveSubAgentModel` (explicit `model_id` > expert > parent), rewriting will result in a second wrong place.
- **slug is the path**: no dots are allowed (`..` cannot be spelled out), no separators are allowed, and the length is limited; **hyphens in the input are separators rather than literals** (otherwise `Deep -- Research` and `Deep - Research` will become two namespaces). The full Chinese name slug is empty ⇒ Return `""` Let the caller ask the user and never compile one (two experts secretly sharing the namespace will pollute each other's memory files).
- `coldMemoryDir = agents/<slug>/memory`, **in the parent's workspace** (workspaceId inheritance), and **completely inert** when the parent does not enable cold memory.

### Verify hard evidence
- **CI double run fully green**: push `36998859171` + PR `36998874929`, **Green in the first round** (KSP accepted entity/DAO/DB, DI assembly was established).
- artifact `unit-test-report`: **2055 tests / 0 failures / 0 skipped** across the warehouse (2018 **+37** for P2-04). Class by class: `AgentDefinitionResolverTest` 9, `AgentNamespaceTest` 10, `AgentDefinitionSynthesisTest` 11, `AgentDefinitionConvertersTest` 7.
- **Local kotlinc harness** (`p206/harness.py`): true 7 main files + `utils/Json.kt` + 4 true tests ⇒ **`OK (37 tests)`**. `AgentDefinitionDatabase.kt` is not in the harness (requires `androidx.room.Room`/`RoomDatabase`/`Context`/`SQLiteConfiguration`), 12 lines of wiring are connected to CI.

### The hole that was repaired by the way
- The real `@SerialName` of `LocalToolOption.TimeInfo` is **`time_info`** (the `time` in the old probe is the stub created by the probe) ⇒ The encoding assertion was written incorrectly at the beginning, and harness caught it.
- `.`** cannot appear in the backtick function name (`` `.. cannot be spelled` `` direct compilation fails).
- The first version of `slugify` treats the `-` in the input as a literal, `"Deep -- Research"` → `deep----research`; it has been changed to "the hyphen is the separator", and 3 assertions have been added.
- `room-common.jar` (/opt/kt/lib) **contains** all required annotations (`Entity/Dao/Query/ColumnInfo/Index/PrimaryKey/Insert/OnConflictStrategy/TypeConverter/Database`); but **does not** `RoomDatabase`/`Room`, so `AgentDefinitionDatabase.kt` cannot be compiled locally.

**Next card = P2-06b** (switch truth source + `subagent_create/update/delete` + `ALWAYS_ASK` + `agent_runs` audit `kind=agent_def_write`).

---

## P2-06b completed record (2026-10-02, PR #25 / squash `81b8ad8c`, **CI first round double run all green**)

**Caliber (user ask_user all A)**: ① roster = **Expand the existing `subagent_list` and add `kind`** (`runs`default/`experts`/`all`), **No new tools**; ② Experts' "own side" = `localTools`/`disabledLocalTools`/`mcpServers` **+ `skills` + D9 `slug`** (namespace takes effect in 06b); ③ Headless writing tools are always refused.

**Changes**: 23 files / **+1547 −630**; 8 full replacement files + `patch.py` 27 surgical patches + 2 en bloc resections + 1 delete. `p206b/{patch,harness}.py|commit.txt|pr_body.md|mkpr.py`.

### A. Truth source switching
- `SubAgentEngine` injects `AgentDefinitionRepository`, `executeRun` uses `resolveByName` (**refresh first and then parse**, no competition with writing); `SubAgentProfileResolver` **delete**.
- **`SubAgentModelResolver` + `resolveSubAgentModel` is extracted from engine into a separate file** (105 lines, not a word of logic has been changed). ★Motivation = Let **pure JVM harness be able to compile parsers and priority functions** without dragging `ChatService` / Koin / `android.util.Log` / the entire engine class. The parameter of `resolveSubAgentModel` is changed from `SubAgentProfile?` to `AgentDefinition?`, whose `modelId` is a canonical Uuid **String** ⇒ Here `Uuid.parse` (parsing fails → degenerates into "inheritance" instead of letting dispatch fail).
- `SubAgentSurface.resolveChildAssistant/hasOwnSurface` changes to `AgentDefinition?`, and the **overlay is given to `toAssistant`** of 06a (it is impossible to drift with the dispatch of the same definition); `hasOwnSurface` is incorporated into `skills` and the **available** slug (`normalizeSlug != null`).
- `SubAgentTools`: dispatch tool list enabled expert; `subagent_list` added `kind`. ★**`kind` OFFER only if "at least one expert exists"** ⇒ The schema sent by installations without experts is the same byte-for-byte as pre-06b; the output of `kind=runs` is also byte-for-byte unchanged.
- `PreferencesStore` has been deleted in 5 places (key/field/import/read/write), and `Settings.subAgents` has disappeared (`Settings` is defined in this file). `DoctorChecks` adds **nullable** `agentDefinitionRepository` (old test path can be compiled), `subAgentProfileStatus(List<AgentDefinition>, providers)`. `SettingSubAgentsPage` mechanical source change (`definitions` StateFlow + suspend written; String↔Uuid converted at ModelSelector). `AppModule` adds `get()` in three places.

### B. Expert writing tools (new file `subagent/AgentDefinitionTools.kt`, line 568)
- `subagent_create/update/delete`: `needsApproval = { true }` + enter `ALWAYS_ASK` (experts can be dispatched as soon as they are dropped into the database. Deletion will change the resolution of all subsequent `agent` names ⇒ and must be reviewed by humans).
- **Every time you write an `agent_runs` (`AgentRunKind.AgentDefWrite`)**, success/failure will be markedTerminal; **Only metadata will be saved** (op/id/change field name), and the prompt text will never be saved in the ledger.
- Duplicate names (case insensitive) are directly rejected in create/update; `update`/`delete` supports id ** or ** name; `update` uses `repository.update` (row does not exist → `unknown_expert`, stale id cannot revive deleted rows).
- `encodeDefinition`: ★**Omission is semantic** - the fields left in the "inherited parent" ** are omitted instead of sending null**, otherwise the model will change "inherited" to "cleared" when the object is read back and written. Set members are sorted (byte-by-byte stable for the same expert).

### C. Strategic aspect
- `AgentRunKind.AgentDefWrite("agent_def_write")`.
- `HeadlessToolApprovalPolicy` Group 4 `EXPERT_WRITE_TOOL_NAMES` + `REFUSED_TOOL_NAMES` four-group union + `refusalDetail` branch (word independent); writing tool **entry self-defense** (`callerContext.isHeadless` → the same structured envelope), direct callers who bypass the gate are also rejected.

### D. Test
- `SubAgentSurfaceTest` rewritten to `AgentDefinition` version; new `SubAgentModelPrecedenceTest`(6); new `AgentDefinitionToolsTest`(11, `encodeDefinition` omitted/sorted/empty array/same vocabulary as `Assistant.localTools` + `findNameClash`); `SubAgentToolSurfaceTest` Explicitly list 3 new writing tool names; `HeadlessToolApprovalPolicyTest` three groups → four groups; `DoctorChecksRefreshTest` / `PreferencesStoreTest` followed by retirement; `SubAgentProfileResolverTest` **Deleted**.
- ★**The `execute` lambda of the writing tool does not do single testing** (requires `SettingsStore` + Room, this module does not have Robolectric) - the same example as the MCP control tool (see `McpDispatchVisibilityTest` KDoc); only the extracted pure functions are tested.

### Verify hard evidence
- **Local harness `p206b/harness.py`**: true `kotlinc` + JUnit4, **11 stubs** (signed copies of true source) + **20 true source files** + 3 true tests ⇒ **`OK (45 tests)`** (= 28 + 6 + 11). `AgentDefinitionDatabase.kt` / `SubAgentEngine.kt` is not in the harness (requires `androidx.room.Room` / ChatService/Koin/Log), please submit it to CI.
- **CI double run first round all green**: push `37006679989` + PR `37006691568`; after merge, master push `37008006217`. artifact `unit-test-report` verified **2060 tests / 0 failures / 0 skipped** (2055 → **+5**); confirmed class by class that `SubAgentProfileResolverTest` is no longer in the report.
- **Real defect caught by harness**: `AgentDefinitionToolsTest` "an expert keeps its own name through an update" Article 2 `assertNull` and Article 3 `assertEquals` are contradictory (`findNameClash` is semantically correct and is a test typo) ⇒ Rewritten into 4 self-consistent assertions. **Save a round of 13 minute CI. **

### New pit/technique
- ★**`grep`/`cut` embedded in the pipeline `vps.sh` (= ssh) will swallow stdin**: `find | while read` The first ssh in the loop eats the remaining input and only uploads 1 file ⇒ Add ` < /dev/null`.
- The `execute` of Kotlin `Tool(...)` must be the **last argument** (trailing lambda syntax, which `tool(name)` in tests relies on).
- The `Assistant` field of the stub in the test file should be given according to the union actually used in the test: `enableSubAgentToolSurface` / `workspaceId` / `coldMemoryDir` / `enabledSkills`, etc.

**Next Card = P2-06c** (Expert Library UI Completed: Toolface/MCP/Skills/Namespace Selector + D9 Namespace UI Wiring).

---

## P2-06c completed record (2026-10-02, PR #26 / squash `7b723fca`, **CI first round double run all green**)

**Caliber (user ask_user all A)**: ① Tool surface = **Group-level switch** (56 `LocalToolOption` groups, reuse assistant page title copy) + tool-by-tool disabled list (the candidate name is taken from the expert's own tool group; when inheriting the parent, the full directory is used as the candidate pool); ② Namespace = **switch + editable text box**, when opened with `slugify(name)` Automatic suggestions, real-time preview of `agents/<slug>/memory`, illegal/duplicate names in red and prohibited from saving; ③ **D9 is only exposed in the expert library** (card badge + edit page preview), the assistant memory page does not move.

**Changes**: 6 files / **+1219 −46**. 2 new files + 1 full replacement + 3 `strings.xml` surgical insertions (en/zh/zh-rTW +23 entries each).

### A. Pure logic (new file `data/agentdef/AgentDefinitionDraft.kt`, line 349)
- **Three-state explicit** (the reason for the existence of this card): The four fields and namespaces in the library are `null = inherit from parent helper`, and the switch/input box cannot express "not set". `ownsLocalTools` etc + `ownX()` / `inheritX()` are the only two conversions, **The own empty set will never collapse to null** (`null` inherits the parent vs `empty` gives nothing, which are two different things).
- `toggleLocalTool` is placed in the order of `LocalToolGroups.all` (**regardless of the click order** - `encodeDefinition` makes the definition JSON visible to the user and should not drift with clicks); the other three `Set<String>` uses `toSortedSet()`.
- Namespaces: `suggestedNamespace()` / `namespaceSlug()` / `namespacePreview()` / `namespaceProblem(others)` (`EMPTY` / `DUPLICATE`) / `nameClash` / `canSave` / `withNamespace(seed)` / `clearNamespace()`. **The original input and the normalized slug are stored separately**: The input box echoes what the user typed (including text that is not yet legal), and the slug is stored in the library.
- `toDefinition()` (trim + slug normalization; **without** `createdAtMs`/`updatedAtMs` - that is a matter of the repository, repeated carrying will only create one more source of errors).
- `SurfaceSummary` + `AgentDefinition.surfaceSummary()`: The only caliber of the card "does it have its own surface/how many groups does it have" (**its own empty surface is also considered its own surface**).
- Pure: no Room, no Android, no `R`, no `Assistant`.

### B. Directory (`LocalToolGroups`, same as file)
- 56 tool groups, order = reading order of the assistant's local tool page; `order()` deduplication + sorting by directory (unknown items are ranked last, manual data modification will not cause the editor to crash).
- **New guardrail test**: Comparison between the nested class (`declaredClasses` + `isAssignableFrom`) of the reflective enumeration `LocalToolOption` and the handwritten directory ⇒ **If you forget to register a new tool group, the test will be red** instead of quietly missing a line in the expert editor.

### C. UI (`SettingSubAgentsPage.kt` full replacement, line 831)
- `useEditState<AgentDefinitionDraft>`; save and go `draft.toDefinition()` → repository `create`/`update` (branch criteria are the same as before); the list is now read as `AgentDefinitionDraft.of(definition)`.
- `SurfaceGroup` = header "Inherit from parent helper ⇄ Custom" + **Only render the selector when customizing** - this is where the three states are visible (empty selectors and "unconfigured" would have looked the same). `PickerRow` is a compact row (label + switch).
- Four sections + namespace section: local tool group (56 lines) / tool-by-tool disabling / MCP server (filtered by `commonOptions.enable`) / skills (`SkillManager.listSkills()` one-time load, run on IO) / namespace (switch + text box + preview + red text + recommended seeding).
- The tool group label goes **exhaustively `when` (without `else`)** and is mapped to the existing `assistant_page_local_tools_*_title` of the assistant page: the new tool group will **compile here** instead of rendering a blank line; the copywriting and the assistant page have the same source, and the two screens have the same name for the same group.
- Candidates for tool-by-tool disabling come from `LocalTools.getTools(...)` (**live factory** ⇒ impossible to match what is actually delivered to the model), `runCatching` says "no tools listed".
- The card adds its own summary line (`Tools n · MCP n · Skills n · agents/<slug>`), assembled using `listOfNotNull` (to avoid calling composable in the inline builder).

### Verify hard evidence
- **CI double run first round all green**: push `37018254760` + PR `37018297063`; after merge, master push `37020031989`.
- Artifact `unit-test-report` verification: full warehouse **2088 tests / 0 failures / 0 skipped** (2060 → **+28**, exactly the number of new tests); confirm `AgentDefinitionDraftTest` **28/0/0** category by category.
- **Local harness `p206c/harness.py`**: true `kotlinc` + JUnit4 ⇒ **`OK (28 tests)`**. ★ `LocalToolOption` stub **generated by parsing the real `LocalTools.kt` (56 groups, if the number of parses is less than 40, it will exit with an error) - therefore the exhaustiveness/serialization assertion is the **real toolset of this build**, not a hand-written copy. Do not compile `SettingSubAgentsPage.kt` (Compose), submit it to CI.
- Static self-check: **99 `R.string` names referenced by the new page all exist**; there are no duplicate key names in triple `strings.xml` (2591 / 2284 / 2210).

### New pit/technique
- ★★**Impotence** of insertion-type patches: When `patch.py` is run for the second time, the anchor point (`..._confirm` line) is still unique**, so the entire 23-line block is **inserted again** ⇒ Duplicate resources, AAPT will fail. Lesson: **Anchor point is unique ≠ Not hit**; insertion patches must additionally assert that "the content to be inserted does not yet exist" and reject it in batches when it hits. The process has been rolled back and re-run (`git checkout -- strings.xml` and then run again), and the guardrails have been written into `patch.py`.
  - By the way, remember: GitHub's `unit-test-report` artifact is **HTML** (`build/reports/tests/`), not XML - the statistics must be extracted from the summary line/category line of `testDebugUnitTest/index.html`.
- There is no need to write new group-level tool copy: `assistant_page_local_tools_*_title` of the assistant page has covered all 56 groups, and `when` can be exhausted (`Shizuku` is not among the 55 items captured by the regular code, and must be filled in separately - its title line is >700 characters away from `LocalToolOption.Shizuku`, and the capture window must be relaxed).

**Next card = P2-05** (Tool palette: connected to `ToolCatalogSource.LOCAL`, for searching/browsing tools when "Associating Experts"; serving the UI of P2-06, and does not change the directory behavior of the default dialog path).

---

## P2-05 completed record (2026-10-02, PR #27 / squash `c4d69b74`, **CI first round double run all green**)

**Caliber (user ask_user all A)**: ① **Not moving at all `ChatService`** - LOCAL source is only connected to the "palette" side, chat's DIRECT / PROGRESSIVE_CATALOG / rerun three assembly paths remain unchanged byte by byte; ② Palette = search box + result line "Tool name · Belonging group · Summary · LOCAL badge", inline switch = This tool's **per-tool disabling** (reuses `toggleDisabledTool` of P2-06c), inline description + "Open this group" shortcut action when the group is not opened; ③ only **expert editing page** (`SettingSubAgentsPage`).

**Reconnaissance conclusion (basis for this card)**: `ToolCatalogSource.LOCAL` **Full warehouse and zero producers** (only `ChatService` creates MCP half directory); local directory = 56 groups / **~182 tool slots** (SSH 8 / Telegram 14 / Files 14 / ScreenAutomation 11 / Keyboard 8 / Termux 8...), while the expert editing page previously only had a tiled list of ~150 tool names (no search, no group, and no summary). The "`ChatService.kt:1924` bypass" written in the card is the line number of the first issue, and today's section is the MCP directory block ⇒ Press caliber A to leave it untouched.

**Changes**: 7 files / **+561 −5** (2 new files = `LocalToolPalette.kt` 152 lines + `LocalToolPaletteTest.kt` 213 lines; `ToolCatalog.kt` 1 place; `SettingSubAgentsPage.kt` 4 places +164; 3 `strings.xml` each +8 items).

### A. Pure logic (new file `data/ai/tools/LocalToolPalette.kt`, line 152)
- **Input**: `List<LocalToolInventory>` (one copy for each group `LocalToolOption → List<Tool>`, the UI uses the live factory to fetch it group by group). **Grouping is the caller's business** (only the caller can construct the factory), **sorting is not**.
- **Sort without overriding**: `search()` / `matchAll()` directly delegates the scorer used by `tool_search` in `ToolCatalog` ⇒ It is impossible for palette hits and "hits to model" to have different opinions on **sorting, parallel breaking, and source**.
- **The only writing point of `ToolCatalogSource.LOCAL`** (this is where this card comes from); `LocalToolPaletteHit.source` is read from the **catalog entry**, and the UI displays it (`LOCAL`), not a label created by the interface.
- Boundary: Tools with the same name are assigned to the group that appears first (the row must point to a specific group, and the order = the reading order of the group list); empty names are discarded (the model cannot be addressed); the group list is sorted by the first occurrence.
- summary = description **first non-blank line + whitespace fold** (the tool description is a `trimIndent()` block for the model to see); **not truncated** - the 180 character hat belongs to the model-oriented `ToolSearchOutcome`, UI relies on ellipsize.
- Completely pure: no Android, no `Context`, no `R`, no coroutines.

### B. Catalog (`ToolCatalog.kt`, 1 position, 13 lines)
- `matchAll`: `private` → `internal`, **The function body has not been changed**. The upper limit of 8 is the **response budget** for the model, not the boundary of the rolling list; use it to sort the palette and set the upper limit yourself (`TOOL_PALETTE_MAX_HITS = 30`). `search`'s 8 caps/scores/tie breaks all as is.

### C. UI(`SettingSubAgentsPage.kt`)
- Added **Palette segment** under the area title: title + description + search box; when **empty query** displays the directory size (`%1$d group · %2$d tools`), when there is a query, the column hits the row (upper limit 30).
- Row = `name` + `LOCAL` badge (`Tag(INFO)`, copy taken from `hit.source.name`) + second line `Group title · Summary` (2 lines ellipsize); inline switch = **same** disabled per tool (palette is the second way to reach the existing state, not the third state).
- The group is not opened: gray text prompt + "Open the group" (`ownLocalTools().toggleLocalTool(group, true)` - this is the group the user wants, do not guess the starting set).
- The directory is fetched by the live factory **group by group** (56 calls, pure object construction, once for each sheet opened). If `runCatching` fails, the entire section will be hidden (the sheet will not be buried with it); the inheritance state has the same agreement as the disabled candidate pool below (`localToolGroups?: all` ⇒ is considered to be fully open).
- New private `ToolPaletteRow` (`PickerRow` is "switch + two lines of text", which cannot accommodate either the badge or the group switch prompt); the existing `localToolFactory` declaration is **raised** to avoid repeated declarations in the same scope.

### Verify hard evidence
- **CI double run first round all green**: push `37023857675` + PR `37023872694`; after merge, master push `37026065794` **success**.
- Artifact `unit-test-report` verification: full warehouse **2103 tests / 0 failures / 0 skipped** (2088 → **+15**, exactly the number of new tests); confirm `LocalToolPaletteTest` **15/0/0** category by category.
- **Local harness `p205/harness.py`**: true `kotlinc` + JUnit4 ⇒ **`OK (40 tests)`** = existing `ToolCatalogTest` 25 (regression) + new 15. ★ `LocalToolOption` stub is still **generated by parsing the real `LocalTools.kt`** (56 groups); this card adds three minimum stubs (`Tool` / `InputSchema` / `UIMessagePart`), and the reasons why they are stubs have been noted in the file header one by one (the `systemPrompt` of the real `Tool.kt` will `provider.Model` + `ui.UIMessage` dragged in). Do not compile `SettingSubAgentsPage.kt` (Compose), submit it to CI.
- Static self-check: triple `strings.xml` key number **2599 / 2292 / 2218** (P2-06c is 2591 / 2284 / 2210, each +8 ✓), three files ** zero duplication of key names **, 8 palette keys in three languages ​​** consistent set **, edit page **107 `R.string` references can all be parsed**.
- `git diff` verification: **`ChatService.kt` is not in the change list** (red line).

### New pit/technique
- ★ **The download target of `artifact.py` should be named according to artifact**: The first version writes all artifacts to the same `/tmp/p205/art.zip`, and the last round of the cycle is 337 MB `apk-debug` ⇒ The statistics script opens the APK, and **silently outputs empty** (not a failure, but "the wrong file was checked"). Lesson: When capturing artifact statistics, filter with `--name` first, and do not reuse the same download path.
- ★ **`vps.sh` + heredoc will still eat stdin**: `sh vps.sh "python3 - <<'EOF' ..."` The `\` escape will be eaten by the outer layer (this time it will report `unexpected character after line continuation character`). All multi-line python files must be downloaded first and then base64 uploaded and executed (`selfcheck.py` / `count.py` is this).
- If the palette wants to "search the entire local directory", it cannot get around the 8-item upper limit of `ToolCatalog.search`; the solution is to move `matchAll` from `private` to `internal`** (one line + comment) instead of writing the score again in the UI - **There is only one sorting home** This discipline is more valuable than "moving one less file".

## P2-07 completed record (2026-10-02, PR #28 / squash `e2aacb1e`, **CI double run all green**)

**Caliber (user ask_user all A)**: ① Add `Assistant.orchestrationTokenBudget: Long? = null` (default is not limited) to the assistant level, and inherit the existing `maxConcurrentSubAgents` (default 3 / upper limit 8, this card supplements the UI), **not** add a subnumber field; ② expert `AgentDefinition.tokenBudget` **Override** the budget of the parent assistant, null = inherit from the parent; ③ UI placement point = Assistant "Basic Settings" page; ④ Expert editing page adds `tokenBudget` input box.

**Changes**: 8 files / **+339 −1** (2 new files = `OrchestrationBudget.kt` + `OrchestrationBudgetTest.kt`; `Assistant.kt` +9; `AssistantBasicPage.kt` +122; `SettingSubAgentsPage.kt` +23; 3 `strings.xml` each +10).

### A. Data (`Assistant.kt`)
- At the end `orchestrationTokenBudget: Long? = null`, marked `@EncodeDefault(NEVER)` ⇒ Assistants that do not touch this setting are **unchanged byte by byte** in the library, and the default is the behavior before P2-07.

### B. Pure logic (new file `data/usage/OrchestrationBudget.kt`)
- `effectiveBudget(assistant, expert)`: If the expert is valuable, use the expert, otherwise use the assistant; both null = no limit (D8).
- `exceeded(used, budget)`: `used >= budget` (**rejected when reached, used by P2-13); null The budget will never be exceeded.
- `remaining(used, budget)`: remaining amount clamp 0; **null ≠ 0** ("unlimited" and "used" cannot be the same shape).
- Pure: No Room/Coroutine/Android. **Reading still returns** `UsageLedger.tokensForOrchestration` + `UsageRecordDao.tokensForParentRun` (P2-11 already exists, this card has not been changed).

### C. UI
- `AssistantBasicPage` New card: `Maximum number of tokens per orchestration` (leave blank = no limit) + `Number of concurrent sub-agents` (out-of-focus commit, clamp 1..8). ★The concurrency field is a knob that has been persistent since Phase 11 but has never been exposed. This card adds it.
- `SettingSubAgentsPage`: `tokenBudget` input box (null = null = inherit from parent assistant). ★This column P2-06a has been reserved, draft / writing tools / warehouse have been fully linked, **only the control is missing**.

### Verify hard evidence
- **CI double run all green**: push `37031657556` + PR `37031663179`; after merging, master push `37033442195` **success**.
- Artifact `unit-test-report` verification: full warehouse **2118 tests / 0 failures / 0 skipped** (2103 → **+15**, exactly the number of new tests); confirm `OrchestrationBudgetTest` **15/0/0** category by category.
- **Local harness `p207/harness.py`**: true kotlinc + JUnit4 ⇒ **`OK (15 tests)`**. ★This card is pure file, **zero stub** (compared to 3 in P2-05).
- Static self-check: triple `strings.xml` key number **2609 / 2302 / 2228** (P2-05 is 2599 / 2292 / 2218, each +10 ✓), three file key names have zero duplication, 10 new keys are trilingual **set consistent**, two pages of `R.string` reference full resolution (AssistantBasicPage 57/ SettingSubAgentsPage 109, 0 missing).
- `git diff` verification: **`ChatService.kt` / `GenerationLoop.kt` is not in the change list** (red line).

### New pit/technique
- ★★**Multiple edits to the same file must be "accumulated"**: The first version of the patcher `pending[path] = body.replace(old, new, 1)` Each round is recalculated based on the **original** body ⇒ The next edit to the same file **overwrites** the previous one (BasicPage's `SubAgentDefaults` import and Sheet's two Compose imports are all lost), and the anchor point / Guard checks **all passed** (each editor looks legal individually). Changed to `originals` (original for guarding) + `pending` (serial superposition) to fix it. **Lesson: Anchor unique ≠ state correct. **
- ★**en strings must escape apostrophes `\'`**: `expert's` / `assistant's` are not escaped in two places ⇒ `mergeDebugResources` fails directly (AAPT2 reports "Invalid unicode escape sequence in string", and the reported line number is **misplaced** 2153, not a real line) - a round of CI in vain. Use `\'` for both strings in the same file. **Scan `'' before changing strings. **
- `assistant_page_orchestration_budget_limit` uses `%1$s` + `budget.toString()` (do not use `%d` with Long to bypass lint's format type check).

**Next card = P2-08** (Keep-alive: FGS during the scheduling period - the front-end service will start when there is an active sub-run, and it will be withdrawn when it ends; red line = **No active run, no service**, cannot become permanent).

## P2-08 completed record (2026-10-03, PR #29 / squash `6cb3559b`, **CI three runs all green**)

**Caliber (user ask_user is all A)**: ① Keep alive** only covers the sub-agent run** (`SubAgentEngine.executeRun` is held throughout the process), and does not change the cron / workflow / Telegram path; ② Notification ** does not add copy**, reuses the existing live-update notification (zero strings side).

**Changes**: 4 files / **+235 −4** (★ **No new files** - there is already `ForegroundWorkTrackerTest.kt` in the upstream, this card **extends** rather than covers: 2 existing use cases remain in the original text + 6 new use cases).

### A. Gap (reconnaissance evidence)

The keepalive mechanism ** already exists ** (`ForegroundWorkTracker` reference count + `ChatGenerationForegroundService`), but ** only the generation task of ChatService holds ** it (4 acquires, all generated by user sessions). The child run runs on `appScope` and does not hold any FGS reference in the whole process. ⇒ After the parent round ends, the child run with `run_in_background=true` is only kept alive by the generated side effects of ChatService during the seconds when it calls LLM by itself. It waits up to 5 minutes before the tool executes/waits for concurrency slots/notifies the parent session. There is no keep-alive during these **gaps**—— It is the window where the platform freezes or recycles the process (`AgentRunBootRecovery` can only record a `process_lost` afterwards).

### B. Wiring

- `SubAgentEngine.executeRun` is split into "take claim → `try { runSubAgentBody(...) } finally { release() }`", **The original body is not moved** ⇒ success/failure/cancellation/timeout/three early returns **all** are covered.
- `ChatService.retainForegroundForActiveRun(): () -> Unit` = **an acquisition of the same tracker**. **No new services, no changes to Manifest, no changes to `ChatGenerationForegroundService`**.
- `ForegroundWorkTracker`: private count `activeCount` → `holders`, add read-only `val activeCount`, add KDoc. **Counting semantics remain unchanged**.

### C. The red line is guaranteed by the reference count itself

The starting point/end point of the service is determined by the same count: the first claim is started and the last claim is stopped ⇒ ① The end of orchestration will not stop the service that is still being generated; ② When the count reaches zero, it will not make the service permanent (the service will be removed when there is no active run).

### Verify hard evidence

- **CI three runs are all green**: push `37091194979` + PR `37091205626`; after merging, master push `37091872218` **success**.
- Artifact `unit-test-report` verification: full warehouse **2124 tests / 0 failures / 0 skipped** (2118 → **+6**, exactly the number of new use cases); confirm category by category `ForegroundWorkTrackerTest` **8/0/0** (2 existing + 6 new).
- **Local harness `p208/harness.py`**: true kotlinc + JUnit4 ⇒ **`OK (8 tests)`** (`ForegroundWorkTracker` only depends on `java.util.concurrent.atomic`: zero stubs, zero Android, zero coroutines).
- **`p208/selfcheck.py` 14/14 PASS**: claim is the only access point, `finally` is the only release point, body split is not moved, run logic is still there (early return / `SubAgentSurface.release` is still there), tracker count is renamed without residue, `ChatService` has no third FGS start point.

### New pit/technique

- ★★ **Before writing the "new file", `ls` target path**: This card originally planned to create a new `ForegroundWorkTrackerTest.kt`, and patch directly ABORT (`refusing to overwrite existing...`) - the upstream actually **already** has this file (2 use cases). Changed to **expand** the existing file (retain the original text + add 6 examples): the diff is smaller and does not eat other people's tests. The guard script's "deny override" actually blocked the accident this time.
- ★ **artifact's `archive_download_url` cannot contain `Authorization`** after redirection (Azure blob directly 401): `urllib` will bring the header all the way to the 302 target; use `curl -sSL` instead (curl automatically strips Authorization across hosts), or take `.../artifacts/{id}/zip` first in two stages.
- ★ `jq` parsing `actions/runs` will directly cause `parse error` because a certain run field contains control characters (the watch script will misfire because of this) ⇒ Use stdlib `json` (`p208/check_ci.py`) for status query.
- This card **zero UI, zero strings, and zero manifest**: acceptance (screen lock/background uninterrupted during programming, end notification disappears) can only be installed and tested, and the document caliber uses "counting semantics + CI full green" as hard evidence.

**Next card = P2-12a** (Ledger ownership and display · 1st sub-card: Streaming collection completion).

## P2-12a completed record (2026-10-03, PR #30 / squash `10cd571f`, **CI three runs all green**)

**Caliber (user ask_user all A)**: ① F1 card must be repaired first; ② Attribution key = time window; ③ Remove 4 subcards; ④ Arrangement tree entry = statistics page.

### Gap (reconnaissance evidence, language-level proof)

The collection decorator `UsageRecordingProvider` of P2-11 is `Provider<T> by delegate`, which only overrides `generateText`**; `streamText` is directly transparently transmitted. The main round **defaults to streaming** (`Assistant.streamOutput = true` → `GenerationLoop` uses `providerImpl.streamText`), and `UsageCallContext` only includes the non-streaming branch ⇒ **Normal chat (including tool round) does not have a line in `usage_records`**; only TITLE/SUGGESTION/COMPACTION/TRANSLATION and Helpers for `streamOutput=false` are documented. P2-11 The premise of document/cold storage annotation ("all paths will eventually adjust generateText") **Convection type is not established**.
★ Additional facts: `ChatCompletionsAPI` has requested `stream_options.include_usage=true`, and the decoder produces `StreamChunk.Usage` ⇒ There will be data after repair.

### Changes (4 files, +229 −11; 2 new files)

- `data/usage/UsageRecordingProvider.kt`: Added `streamText` override → `recordUsageOnce` package stream; **eager** read `UsageCallContext` (stream may not be collected until later/retried); `generateText`/`streamText` converge to the same `recordCall`; non-streaming path `streaming=false`, behavior unchanged byte by byte.
- `data/usage/UsageStreamRecorder.kt` ✨ (Pure): `Flow<T>.recordUsageOnce(select, record)` —— Elements are transparently transmitted as they are; merged according to the same rules as `TokenUsage.merge`; only write one line after normal completion; no usage / failure / cancel ⇒ do not write; repeat collection without repeated writing; `record` Throw the exception and swallow it, throw `CancellationException` as is.
- `data/ai/GenerationLoop.kt`: `UsageCallContext` on streaming callpoint package identical to non-streaming (`stepIndex>0` ⇒ TOOL_LOOP otherwise MAIN; with conversationId/assistantId).
- `test/.../data/usage/UsageStreamRecorderTest.kt` ✨: 5 examples.

### Verify hard evidence

- **CI three runs are all green**: push `37093470273` + PR `37093477515`; after merging, master push `37094247629` **success**.
- Artifact `unit-test-report` verification: full warehouse **2129 tests / 0 failures / 0 skipped** (2124 → **+5**); confirm `UsageStreamRecorderTest` **5/0/0** category by category.
- **Local harness `p212/harness.py`**: true kotlinc + JUnit4 ⇒ **`OK (5 tests)`** (zero stubs; `Usage.kt` only depends on kotlinx.serialization).
- **`p212/selfcheck.py` 18/18 PASS**.

### New pit/technique

- ★ **`merge` is the top-level extension function of `ai.core`. Cross-package must explicitly `import me.rerere.ai.core.merge`** (`TokenUsage?.merge`) - the first round of harness compilation failed (`unresolved reference 'merge'`), and the rest of the logic is correct. Lesson: When calling extension functions from elsewhere, don’t forget to import them too.
- ★ Incidental **Behavioral Spill** (acceptable): The connection test `ProviderConnectionTester` also passes `providerManager.getProviderByType` ⇒ Its streaming half now also remembers a line (purpose=UNKNOWN). Because the non-streaming half is already remembered, it is consistent and non-regressive; UNKNOWN is the design of "unwired paths must be visible".

**Next card = P2-12b** (turn view: footer upgrade + expandable step-by-step + estimated vs real annotation; attribution key = time window).

## P2-12b completed record (2026-10-03, PR #31 / squash `e2a14cef`, **CI double run all green**)

**Caliber (user ask_user all A + one verification revision)**: ① Prioritize the ledger, if there is no record in the window, fall back to the existing `message.usage` (the behavior remains unchanged); ② Inline expansion (`AnimatedVisibility`); ③ Explicit parameter drill-down; ④ Provider self-report cost=real, price list calculation=estimate (`~` prefix); ⑤ All records in the window are included and distinguished by purpose tags; ★⑥ **Window = `[this node createdAt, next node createdAt)` (end node opened interval) + exclude `TITLE`/`SUGGESTION`** by purpose.

### Gap (reconnaissance evidence)
footer only reads `message.usage`, which is merged by **overwriting** of `TokenUsage.merge` of `StreamChunkHandler` ⇒ Rounds containing tool calls display the number of the **last** call (P2-11 Bug A3). Every time a row of the ledger is round-tripped, the round window is summed to read the entire round.

### A. Why the window caliber must be revised (two hard facts)
- ★**Streaming record is later than `finishedAt`**: provider sends `Finish` block first → `StreamChunkHandler` immediately covers `message.finishedAt` at this moment; `recordUsageOnce` is not dropped until after the flow ends. ⇒ Strict `[createdAt, finishedAt]` will **miss all streaming records** (default path). Therefore, the window is closed at `createdAt` of **next node** (the tail is naturally closed and delayed without leaking into the next round).
- ★**Title/Suggestion Mixing**: `ChatService` immediately after the round `launchAuxJob(SUGGESTION)` (each round) / `TITLE` (first round), both have `conversationId` and fall in the same period ⇒ The time window cannot be distinguished and must be excluded by purpose, otherwise it will be counted once per round.
- ★**Refresh timing**: The ledger row is dropped into the database later than `finishedAt` and is persisted ⇒ `turnUsages` In addition to re-checking according to the node timestamp, it is also necessary to check again when `conversationJob` becomes idle (using `combine(conversation, conversationJob)`), otherwise the round that just ended will be stuck in the fallback state until the next message.

### B. Changes (15 files, +676 −2; 3 new files)
- `data/usage/UsageTurnView.kt` ✨ (Pure): `UsageTurnWindow` / `UsageCallView` / `TurnUsageView` (with `estimatedCostOnly`) + `UsageTurnViewFactory` (`windowsFor` window splitting / `isTurnCall` filtering / `aggregate` summing / `map`). Cache hits are only summed on rows with cached fields reported (`cachedTokensReported`); the missing value is always `null`, never 0.
- `UsageRecordDao.forConversation` + `UsageLedger.recordsForConversation`: Bounded reads per session (`QUERY_LIMIT`).
- `ChatVM.turnUsages` ✨: `Message id -> TurnUsageView`; `combine(node ​​timestamp, whether conversationJob is busy)` → `distinctUntilChanged` → `flatMapLatest` Check library → `stateIn(WhileSubscribed(5_000L))`; Failed to read ⇒ Empty map (rollback).
- `ui/.../message/ChatMessageTurnUsageLine.kt` ✨: folded state `N calls` + input (including hit rate)/output/cost + expand arrow; expand the columns one by one (purpose · input→output · cache · cost · time-consuming). The cost is reported by the provider as it is, and the price list is calculated with `~` added.
- `ChatMessageNerdLine` adds optional `turnUsage`: with ledger line → turn view, without → **The original single footer remains unchanged byte by byte** (`turnUsage == null && usage != null` will take the old branch).
- Drill down: `ChatPage` (`vm.turnUsages.collectAsStateWithLifecycle()`) → `ChatList` (two signatures + forwarding) → `ChatMessage` → `ChatMessageNerdLine` (each plus optional parameters, other call points have zero impact).
- `ViewModelModule` injects `usageLedger`; trilingual strings +13 each.
- ★**In conjunction with existing tests**: `UsageRecordDao` added method ⇒ substitute `UsageCallRecorderTest.FakeDao` must be added `forConversation` (CI `compileDebugUnitTestKotlin` will pass).

### C. Verify hard evidence
- **CI double run all green**: push `37098569754` + PR `37098572227`; after merging, master push `37099344046` **success**.
- artifact `unit-test-report` verification: full warehouse **2142 tests / 0 failures / 0 skipped** (2129 → **+13**); confirm `UsageTurnViewTest` **13/0/0** category by category.
- **Local harness `p212b/harness.py`**: true kotlinc + JUnit4 ⇒ **`OK (13 tests)`** (zero stub; `UsageTurnView` only depends on `UsageRecordEntity`(room-common) + `UsagePurpose`).
- **`p212b/selfcheck.py` 55/55 PASS**: The redline file is not moved, the anchor point is unique, the number and collection of trilingual keys, `R.string` reference is fully parsed, **`data.usage`’s import must be able to parse the real statement**.

### New pit/technique
- ★★**File name ≠ Class name**: The new file is called `UsageTurnView.kt`, but the class is `TurnUsageView` ⇒ Written as `import...UsageTurnView` in ChatVM, direct compilation fails (`ChatVM.kt:39 Unresolved reference`). Local harness only compiles pure files, **not covered** ⇒ Added self-check "the import of `data.usage` must resolve to the real statement of the package" (caught immediately this time). Lesson: **The coverage blind spots of local harnesses must be filled with structured self-examination**.
- ★★**Changing the interface requires changing the test double**: After adding methods to `UsageRecordDao`, `UsageCallRecorderTest.FakeDao` did not implement the new method ⇒ `:app:compileDebugUnitTestKotlin FAILED` (the first round of CI only compiled the main source code, and the second round only compiled the test source, so **the same CI exposed the problem twice**). Before changing the DAO/interface, first `grep ": XxxDao"` to find a substitute.
- ★ **amend + force-push to fix the commit of the same card**: `git add -A && git commit --amend --no-edit && git push --force <token-url> <branch>` (single card single commit, the usual practice before squash merging).
- ★ The artifact acquisition method and statistical caliber follow 12a (`curl -sSL` strips Authorization, stdlib json, and filters by name).

## P2-12c completed record (2026-10-03, PR #32 / squash `4c06a69a`, **CI double run all green**)

**Caliber (user ask_user all A)**: ① Add the "Usage Ledger" section, **Existing cards will not move** (the two source windows are different and will never be added); ② Assistant dimension: the row comes with `assistantId` → No, use `conversationId` to check the assistant to which the session belongs → If there is still none, it will be "unknown"; ③ Usage dimension **List all** (inclusive) `TITLE`/`SUGGESTION` - the exclusion of 12b is only for "round attribution"); ④ One card per dimension: Top-N rows + proportion bar + tokens + cost, all can be expanded; ⑤ The window is fixed for **90 days** (= ledger retention window); ⑥ The cost follows 12b (provider self-reported bare value, price list calculation plus `~`).

### Gap (reconnaissance evidence)
The statistics page was previously **read-only `message.usage`** (`MessageNodeDAO.getTokenStats` from `message_node.messages` JSON in `json_extract`), **zero ledger access** ⇒ can count tokens, but cannot answer "who/what day/what purpose/which model spent it".

### A. Three hard facts that determine the caliber
- ★**`assistantId` is only filled in the main round**: `grep UsageCallContext(` The whole position only has `GenerationLoop.kt:1468` (MAIN / TOOL_LOOP) with `assistantId`; the TITLE / SUGGESTION / COMPACTION of `ChatService` only has `conversationId`, `TranslationHandler` has neither ⇒ auxiliary call line `assistant_id` is always null. The ledger and `conversationentity` belong to two DB files and cannot be SQL join ⇒ The assistant falls back and is parsed on the Kotlin side.
- ★**Ledger ≠ Message Table**: The ledger is only 90 days old and has zero records before P2-12a flow. ⇒ Replacing existing cards will cause "digital regression". Therefore, only **new** is added.
- ★**Must have bounded read**: `QUERY_LIMIT=1000` is too small ⇒ New `STATS_QUERY_LIMIT=20000`, and reuse the existing `UsageRecordDao.since` (**No change to DAO ⇒ `UsageCallRecorderTest.FakeDao` substitute zero change**).

### B. Changes (8 files, +899; 2 new files)
- `data/usage/UsageStatsView.kt` ✨ (Pure): `UsageStatBucket` (with `totalTokens` / `cacheHitRate` / `estimatedCostOnly`) + `LedgerStatsView` (4D + `total` + `shareOfTokens`) + `UsageStatsFactory.build(records, zone, assistantOfConversation)` (four-dimensional grouping; unknown key `"unknown"`; cost null inappropriate 0; cache only accumulates rows with `cachedTokensReported`).
- New test `data/usage/UsageStatsViewTest.kt` **22 examples**.
- `UsageLedgerDefaults.STATS_QUERY_LIMIT` + `UsageLedger.recordsSince(sinceMs, limit)` (reuse `dao.since`).
- `StatsVM`: Inject `usageLedger`; new `ledgerStats` (null = not loaded/read failed ⇒ section not rendered) + `assistantNames` (id → name); `loadLedger()` read 90 days + `conversationDAO.getAll().first()` build conversation → assistant mapping (best effort).
- `StatsPage`: New `LedgerStatsSection` + `LedgerBucketCard` + `LedgerBucketRow` (proportion bar) + `ledgerCostText` + `purposeLabelRes`; `formatCost` is reused across packages (same as module `internal`).
- Three language strings +13 each (including `chat_message_usage_purpose_title` / `_suggestion` that fills in 12b).

### C. Verify hard evidence
- **CI double run all green**: push `37102306888` + PR `37102309515` (sha `736c6072`); after merge, master `4c06a69a`.
- Artifact `unit-test-report` verification: full warehouse **2164 tests / 0 failures / 0 skipped** (2142 → **+22**); confirm category by category `UsageStatsViewTest` **22/0/0**.
- **Local harness `p212c/harness.py`**: true kotlinc + JUnit4 ⇒ **`OK (22 tests)`** (zero stubs).
- **`p212c/selfcheck.py` 122/122 PASS**: The red line is not moved, the anchor point is unique, `R.string` is fully parsed, **single file keys are not repeated**, **the import of `data.usage` is resolved to the real statement**.

### New pit/technique
- ★★**Don’t repeat existing lines in string anchors**: When inserting new `title` / `suggestion` in front of `purpose_unknown`, the **existing** `purpose_translation` is written again in the new text. ⇒ Resource merging `Found item String/... more than one time`, `:app:packageDebugResources` will hang in the first round. **Self-examination has been completed** "The keys within a single file are not repeated".
- ★★**After changing the stage file, you must re-put.sh**: you only pushed the modified base64 version to the REPO run-through harness, but forgot to synchronize `/tmp/p212c/files` ⇒ Afterwards, the "reset + replay patch" was overwritten with the old stage, and the **second round of CI** was exposed in `:app:compileDebugUnitTestKotlin`. **stage is the only source of truth. If it is changed, it must be retransmitted**.
- ★ `assertEquals(Float, Float, Double)` has no such overload in JUnit: delta must be written as `1e-6f`. Local kotlinc and CI report this error at the same time (harness could have caught it, but it was missed to CI because the stage was not synchronized as above).
- ★ Inherited: `curl -sSL` strips Authorization, stdlib json (jq will parse error), and artifacts are filtered by name.

## P2-12d completed record (2026-10-03, PR #33 / squash `395ac707`, **CI double run all green**)

**Caliber (user ask_user all A)**: ① The sub-run ownership of this card is written (by the way, P2-13 input is fixed); ② Tree skeleton = `agent_runs` (`kind=subagent`), token/cost is summarized by `run_id`; ③ Entry = embedded "Arrangement Tree" card in the statistics page (parent session grouping, expandable); ④ Scope = the latest 50 runs.

### Gap (reconnaissance evidence)
`usage_records.run_id` / `parent_run_id` exists from P2-11, and the arrangement tree and P2-13 read them, **but `UsageCallContext(...)` is not filled in in any of the 6 places** (GenerationLoop only has conversationId/assistantId; ChatService only has conversationId in three places; TranslationHandler has none) ⇒ Sub-agent When the call is dropped into the library, the two fields are always null: the "parent→child" tree has zero data source, and `tokensForParentRun()` is always 0 (the upper limit set in P2-07 is in vain).

### A. Why is the injection point the registry?
The child agent enters the chat pipeline through `chatService.sendMessage(child session)`, and the generated job runs in `appScope.launch`** ⇒ the dispatcher's `withContext` **cannot pass into that job**. So imitate `HeadlessConversations`: add `UsageRunContexts` (process-level `conversationId → Attribution(runId, parentRunId, purpose)`), which is read when `GenerationLoop` constructs the ambient context.
★ Boundary: TITLE/SUGGESTION/COMPACTION of `ChatService` and `TranslationHandler` **not moving** (red line) ⇒ These auxiliary rows `run_id` are still null and are not included in the arrangement (the budget only counts the sub-run consumption within the arrangement, and the caliber is acceptable).

### B. Changes (11 files, +968 −2; 4 new files)
- `data/usage/UsageRunContexts.kt` ✨ (Pure): `Attribution` + `mark/get/unmarkRun/unmarkConversation/clear`; Default `purpose = SUBAGENT`; **Clean in both directions when overwriting** mapping.
- `data/usage/OrchestrationTree.kt` ✨ (Pure): `OrchestrationNode` / `OrchestrationTree` (`childCount`/`totalTokens`/`providerCostUsd`/`costMicros`/`latestAtMs`/`hasRunningChild`) + `OrchestrationTreeFactory.build(runs, records, maxTrees=20)`; only use `subagent` rows as nodes and group them by `parentRunId`; **Run of rows without ledger still appears** (0 calls); **Missing price is inappropriate 0**; label is parsed from `metadata_json`, and fails to fall back to `domainId.take(8)`.
- New test `UsageRunContextsTest.kt` **8 examples** + `OrchestrationTreeTest.kt` **18 examples**.
- `SubAgentEngine.kt`: `UsageRunContexts.mark(conv.id, runId, parentChatId)` next to `HeadlessConversations.mark`; `unmarkRun(runId)` in `finally` of `executeRun`.
- `GenerationLoop.kt` (**Intentional change**): `val usageAttribution = conversationId?.let { UsageRunContexts.get(...) }` in both streaming + non-streaming, written into `UsageCallContext` (purpose identifies `usageAttribution?.purpose`, runId/parentRunId is also included). Interactive conversation parsing null ⇒ context unchanged byte by byte.
- `StatsVM.kt`: Inject `AgentRunRepository`; `orchestrationTrees` (null=not loaded) + `conversationTitles`; `loadOrchestration()` read the last 50 records run + `recordsSince(min(createdAtMs))` (reuse 12c, **No changes to DAO ⇒ Zero changes to the double**).
- `StatsPage.kt`: `OrchestrationSection` / `OrchestrationTreeCard` / `OrchestrationChildRow` (status point + label + status + number of calls + tokens + cost, expandable).
- +9 each for trilingual strings (`stats_page_orchestration_*`).

### C. Verify hard evidence
- **CI double run all green**: push `37104995022` + PR `37105001462` (sha `708c99e4`); after merge, master `395ac707`.
- Artifact `unit-test-report` verification: full warehouse **2190 tests / 0 failures / 0 skipped** (2164 → **+26**); confirm `OrchestrationTreeTest` **18/0/0**, `UsageRunContextsTest` **8/0/0** category by category.
- **Local harness `p212d/harness.py`**: true kotlinc + JUnit4 (zero stub; compiled `UsageRunContexts` + `OrchestrationTree` + `UsagePurpose` + `UsageRecordEntity` + `AgentRun`) ⇒ **`OK (26 tests)`**.
- **`p212d/selfcheck.py` 149/149 PASS**: The red line is not moved, **Intentional change of assertion** (GenerationLoop/SubAgentEngine must be in touched), unique anchor point, trilingual key set and non-duplication, `R.string` full parsing, **`data.usage`'s import is resolved to the real statement**.

### New pit/technique
- ★★**Bidirectional mapping needs to be cleared on both sides**: `UsageRunContexts.mark` initially only clears the "old session of the new run" side, missing the "reverse mapping of the old run of this session" ⇒ After overwriting, `unmarkRun (old run)` will **delete the new entry by mistake**. The local harness was caught in the first round (26 cases and 1 defeat). Lesson: **Replacement of one-to-many mapping requires maintaining both positive and negative tables**.
- ★ Inherited: **stage is the only source of truth** (change `UsageRunContexts.kt` and re-run `put.sh` and overwrite REPO before running harness); `curl -sSL` strips Authorization; stdlib json (jq will parse error); artifacts are filtered by name.
- ★ This card **intentionally breaks** the "Less Move GenerationLoop" red line: ambient `UsageCallContext` is only constructed at the model call point, where it is in GenerationLoop - if it is not changed, there will be no run ownership.

## P2-13 completed record (2026-10-03, PR #34 / squash `217df6b7`, **CI three runs all green**)

**Caliber (user ask_user all A)**: ① used = **session level accumulation** (`usage_records.parent_run_id = sum of in+out of parent session id`, reuse `tokensForParentRun` ⇒ **zero DAO changes**); ② Reject envelope** reuse `error` + `detail`** (`budget_exceeded`, with existing `global_cap_reached` / `assistant_cap_reached` are of the same shape, detail with three numbers used / budget / excess); ③ Return fields = `tokens_in` / `tokens_out` (backfill dead fields that no one has written since Phase 11) + `calls` (the number of model round trips, different from the tool wheel of `trip_count`); ④ **Background run The wake-up message also comes with a one-line usage summary**.

**Changes**: 8 files / **+390 −0** (4 new files = `OrchestrationGate.kt` 68 + `RunUsageSummary.kt` 59 + two tests 68/92; `SubAgentEngine.kt` +97; `SubAgentRun.kt` / `SubAgentTools.kt` / `AppModule.kt` +2 each).

### A. Gap (reconnaissance evidence)
- `OrchestrationBudget` (P2-07, comes with 15 single tests) has produced **zero call points** since its launch - `dispatch` only does recursive guarding/request verification/concurrency upper limit, and never reads the ledger ⇒ The upper limit is a decoration.
- `SubAgentRun.tokensIn/tokensOut` has existed since Phase 11, `encodeRun` has been encoding, **but no one is written in the whole warehouse** ⇒ The dispatch tool returns to the parent is always `0 / 0`.
- P2-12d After filling in `usage_records.run_id / parent_run_id`, these two places can be repaired for the first time.

### B. Where does the gate fall and why?
`SubAgentEngine.dispatch` is the only choke point (tools/workflows/external automation/future callers go through it), and the envelope channel for `DispatchResult.Reject → errEnv` is readily available. Position=**after request verification and before the concurrency upper limit** (over-budget requests are rejected based on policy, not capacity).
- Ceiling: `OrchestrationBudget.effectiveBudget(parent helper.orchestrationTokenBudget, expert.tokenBudget)` (expert overrides parent, D8).
- **Short-circuit**: The assistant has no upper limit and no expert is named ⇒ **Return directly, even the reading of settings and experts does not occur** ⇒ The installed machine without configured budget returns to today byte by byte.
- `parentChatId == null` (cron/workflow/external automation) ⇒ No orchestration root, **no gate**.
- All reads `runCatching`: ledger/setup jitter ⇒ **downgraded to "no rejection"** (telemetry must not create new failure modes).
- Rejection only applies to **spent** and does not predict the current cost - so "the time when the tree is pushed over the line" is always the **next time** to be rejected (D8 original contract). Reject when reaching the top = `used >= budget`.

### C. Postback: why it must be written before the final state
`SubAgentRun` is frozen once the final state is reached, and the wake-up message reads the same entry ⇒ `attachRunUsage` is called before writing the final state (timed-out / succeeded / throw exception, one in each of the three final state paths).
- Reading = `usageLedger.recordsForConversation(child conv.id)` **Filter by `runId` again** (instead of going through the new DAO query of `run_id`) ⇒ **Zero DAO changes ⇒ `UsageCallRecorderTest.FakeDao` substitute zero changes**.
- It must be filtered by `runId`: the sub-session is still mixed with lines that it has not paid for (the title is generated without a run id - 12d is an intentionally left boundary). If not filtered, each run will be counted as fat.
- Entity's `input_tokens` / `output_tokens` are **Int**, and the aggregated explicit `.toLong()` is widened (each of the two tests has one to keep this).

### D. Verify hard evidence
- **CI three runs are all green**: push `37107283538` + PR `37107291788` (sha `e036b2da`); after merging, master push `37108064782` → `217df6b7`.
- artifact `unit-test-report` verification: full warehouse **2206 tests / 0 failures / 0 skipped** (2190 → **+16**); confirm `OrchestrationGateTest` **9/0/0**, `RunUsageSummaryTest` **7/0/0** by category.
- **Local harness `p213/harness.py`**: true kotlinc + JUnit4 (zero stub; compiled `OrchestrationGate` + `RunUsageSummary` + `OrchestrationBudget` + `UsageRecordEntity` + `UsagePurpose`) ⇒ **`OK (16 tests)`**.
- **`p213/selfcheck.py` 67/67 PASS**: The red line is not moved (`ChatService.kt` / `GenerationLoop.kt` / `UsageRecordDao.kt` / `UsageRecordingProvider.kt` / `UsageCallRecorder.kt` / `OrchestrationBudget.kt` / `strings.xml` None touched), intentionally changed assertions (engine/dispatch/run/Koin), unique anchors, `data.usage` import parses real declarations, no DAO changes ⇒ zero changes to the double.
- This card has **no UI and no strings** (zero changes to `strings.xml`).

### E. New pits/techniques
- ★★ **The "patched" guard of the patcher will hit the text you just inserted**: After inserting `attachRunUsage(runId, conv.id.toString())` at TIMED_OUT, the `already_marker="attachRunUsage"` at SUCCEEDED **immediately becomes true** ⇒ This edit is directly ABORTed. Lesson: **The guard mark should be the entire segment of "will only appear in replay"**, or simply rely on "unique anchor point + this anchor point will only appear in the unpatched state". This time = delete that marker.
- ★ **Half dozen states must be cleaned before replaying**: Before replaying, `git checkout -- . && git clean -fdq` returns to clean master (`git clean -fd` does not contain `-x` and will not touch the build directory).
- ★ Inherited: **stage is the only source of truth** (you must replay `put.sh` after changing `patch.py` and then replay); `curl -sSL` strips Authorization; stdlib json.
- Six steps of standard replay: ① Local change stage → ② `put.sh` → ③ VPS `git checkout -- . && git clean -fdq` → ④ `patch.py` → ⑤ harness + selfcheck → ⑥ push / PR / CI / squash.

**PHASE2 Ten cards (P2-11 with 4 subcards removed + P2-01/02/04/05/06 with 3 subcards removed + P2-07/08/12 with 4 subcards removed + P2-13) are all closed. ** Only P2-10 (optional, recursive guard relaxation) and the first phase T-03 fake agent retest tail (pending real chain requirements) are left.

---

## P2-14 completed record (2026-10-03, PR #35 / squash `f518a65d`, **CI three runs all green**)

Clean the **four code-side entries** in §9; the actual installation test category (§9.1) and the first-phase T-03 fake agent retest are not included in this card.

### A. Four sub-cards

| Daughter card | entry | change |
|---|---|---|
| **14a** | §9.3 #10 | `SubAgentEngine.dispatch` installs `executionJob.invokeOnCompletion`; `markTerminal` removes non-hanging `markTerminalInRegistry` + `SubAgentStatus.toLedgerStatus()` |
| **14b** | §9.4 #8 | Moved two encoders to new plain file `subagent/SubAgentRunEncoder.kt`; `encodeRuns(List<SubAgentRun>)` added `tokens_in` / `tokens_out` / `calls`; `SubAgentTools` deleted the encoder and the useless `addJsonObject` import |
| **14c** | §9.2 #9 | `checkOrchestrationBudget` moves the early return of `parentChatId == null` to after budget parsing**, and releases it after hitting `Log.w` |
| **14d** | §9.4 #11 | `OrchestrationTree` adds `budget` (assistant level upper limit, factory input parameter `budgetOfConversation`) + `hasBudget` / `remaining` / `budgetExceeded`; `StatsVM` provides upper limit; `StatsPage` orchestration tree card rendering footer; adds 3 new language strings `stats_page_orchestration_budget` |

### B. Changes (11 files, +426 −55)

- New: `subagent/SubAgentRunEncoder.kt` (71), `test/.../SubAgentRunEncoderListTest.kt` (87, 5 cases), `test/.../OrchestrationTreeBudgetTest.kt` (121, 6 cases)
- Changed: `SubAgentEngine.kt` (+89), `SubAgentTools.kt` (−39), `OrchestrationTree.kt` (+31), `StatsPage.kt` (+20), `StatsVM.kt` (+20), three copies of `strings.xml` (+1 each)
- **Do not touch**: `OrchestrationBudget.kt` (only called, not changed), `SubAgentRegistry.kt`, `SubAgentRun.kt`, `AppModule.kt`, all ledger/DAO red line files.

### C. Determined by three calibers

1. **14a falls in `invokeOnCompletion` instead of `executeRun`'s finally**: §9.3 The original suggestion was to add some protection to `executeRun`, but when "the coroutine is canceled before it is started", the function body of `executeRun` is not executed at all, and finally does not run - only the completion callback can cover this grid, and it also covers the suspension point before try.
2. **14a is only written in non-final states**: `markTerminal` is unconditionally overwritten, and the final states of success/failure/timeout that have already been written cannot be downgraded. ⇒ Read `registry.get(runId)?.status` first and then decide. Registry rollover synchronization (`StateFlow.update`), only ledger image requires `appScope.launch`.
3. **14c Select "Log" instead of "Reject"**: No session root ⇒ There is no orchestration root to summize. Rejection will turn "missing anchor point" into a new failure mode for the path; release + warn both maintains zero impact and leaves traces. Today the only caller of `dispatch` is `subagent_dispatch` (always with chat id), the actual impact is still zero.

### D. Verify hard evidence

- push `37110355416` / PR `37110360533` / master `37111117701`, **Three runs are all green**.
- artifact core: **2217 tests / 0 failures / 0 skipped** (2206 → +11).
- Local harness: `OK (33 tests)` (including 18 cases of existing `OrchestrationTreeTest` + 4 cases of regression of `SubAgentToolsEncodeRunTest`).
- `selfcheck.py` 67/67.

### E. New pits/techniques

1. ★ **The `already_marker` of the patcher will explode when encountering the "deleted class" editor**: treat the original text to be deleted as already_marker, and hit itself on the first run (the mirror of the pit in P2-13). Delete type editing and use **anchor counting** instead (reset anchor to zero after changing it ⇒ replay natural ABORT); only "new text" is equipped with already_marker.
2. ★ **"Insert after existing line" editing must have already_marker**: If the anchor point of a string is still inserted after the anchor point is inserted, it will be replayed into two lines without guards.
3. **harness To compile `SubAgentRun.kt`, you must have T-04’s `SubAgentContextDigest`**: Drag this file into `me.rerere.ai.ui` (Compose), which has nothing to do with the card. ⇒ Use 5 lines of sentinel objects (same as `MAX_TURNS = 10`) to keep pure logic testable, and it is the only stub in the whole card.

---

## P2-15 completed record (2026-10-03, PR #36 / squash `e394e221`, **CI double run all green**)

**Nature** = §9.2 #7 (Article 2) closed, not a new function card. **Changed side 4 files / +121 −15** (1 new file). CI: push `37113278363` + PR `37113286116` double run all green; **2223 tests / 0 failures / 0 skipped** (2217 → +6); local harness **OK (15 tests)**; selfcheck **43/43**. **Current master=`e394e221`**.

### A. Notch and caliber
The parent can see **spent** (`tokens_in` / `tokens_out` / `calls` of P2-13) and **upper limit** (statistics page of P2-14d), but **cannot see the remaining** ⇒ It can only read from the rejection reason after hitting the wall, and cannot self-throttle in advance.

Caliber: `remaining = upper limit − distribution time has been spent` (`OrchestrationBudget.remaining`, clamp 0); **This run has not yet been counted** (it has not run yet, the cost is unknown) - consistent with the gate pre-flight contract (D8), so "the number read by the model" = "the number used for the next determination".

### B. Why did you bring out the reading of Gate instead of reading it again?
`checkOrchestrationBudget` is used to determine that **this has** been read "upper limit + spent". Change the return value `Reject?` → `BudgetGate(refusal, remaining)`, **determination word has not changed** (same `OrchestrationGate.decide` / same reject envelope / same no-root warn / same short route). `DispatchResult.Ok` adds `budgetRemaining: Long? = null` (default null ⇒ existing construction point semantics unchanged); `encodeRun` adds an optional parameter with the same name, **only when there is an upper limit** `put("budget_remaining", …)`.

### C. Deliberately not doing it
① Do not add to the rejected envelope (remaining is always 0, the detail has explained how much is exceeded); ② Do not add to `subagent_get` / `subagent_list` (the registry has no upper limit, and there is no remaining to report).

### D. Verify hard evidence
- Local harness: New `SubAgentRunEncoderBudgetTest` 6 examples ("No upper limit ⇒ key does not exist" red line assertion / "0 reported as usual" / "Do not disturb run's own count" / "encodeRuns never carried").
- selfcheck 43/43: The judgment statement has not changed + two Oks contain remaining + three allow-and-forget return empty gate + `subagent_get` still adjusts the parameterless encoder + ten redline files remain unchanged.
- CI artifact: `testDebugUnitTest` **2223/0/0**, new class 6/0/0.

### E. New pits/techniques
1. **The anchor point is unique ≠ Not hit** (P2-06c reappearance of the old pit): The comment block of `BudgetGate` is inserted before `sealed class DispatchResult {`, the anchor replay still exists ⇒ must have `already_marker='private data class BudgetGate('`; and "replacement" editing (signature, `return null` → `return BudgetGate(null, null)`) is naturally guarded by "anchor disappearance".
2. **`Ok(...)` Two construction points are of the same shape** (one for backend and one foreground) ⇒ The anchor points must have context (the former has a comment line, the latter has `}\n }`) to be unique.

---

## P2-26 completed record (2026-10-04, PR #47 / squash `e45e383c`, **CI double run all green**)

**Property**=The remaining parts of D6 are closed (SQL/DAO is not changed). **Changed side 8 files / +121 −8**. CI: push `37144065910` + PR `37144070287` dual run all green; **2245 tests / 0 failures / 0 skipped**; local harness **OK (35 tests)**; selfcheck **12/12**.

### A. Gap
`ACCEPT-FIX.md` clearly states: P2-19 only adds tok/s to the **message page footer**, and the four dimension cards of the statistics page (by day/by use/by model/by assistant) are not done** because `UsageStatBucket` does not aggregate delays. The ledger `usage_records.latency_ms` has already been stored in the database ⇒ only aggregation is missing.

### B. Delivery
`UsageStatBucket` adds `measuredOutputTokens` / `generationMs` (**no default value**, forcing the compiler to name all construction points) + calculated attribute `tokensPerSecond: Double?`; `UsageStatsFactory.Acc` only accumulates two items for **reported delay** lines at the same time; `UsagePurposeGroups.sum` When merging groups, the two items are summed (group rate = total output of the group / total duration of the group, not the average of each row rate); `LedgerStatsView.EMPTY` is filled with 0; `StatsPage.LedgerBucketRow` displays + `formatRate` (one decimal place); trilingual `stats_page_ledger_tok_per_sec`.

### C. Caliber (same as P2-19)
Numerator = sum of `output_tokens` of rows with reported delays, denominator = sum of `latency_ms` of rows in the same batch ⇒ Unreported calls **None of the numerator and denominator are involved** (not falsely high or diluted); no one reports ⇒ `null` (not displayed), reported but the sum is 0 ⇒ Same `null` (prevent division by zero). **Never making this up 0**.

### D. New pit/technique
1. **Fields with no default value are used as "compiler checklist"**: Add `val` with **no default value** to the data class. Kotlin will report all construction points (4 in this example), which is more reliable than grep.
2. ★ The uploaded script of **`put.sh` greps the VPS side `/opt/mcp-gw/env`** - running `python3 p226/check_ci.py` directly in the **local** workspace will cause `KeyError: workflow_runs` because the token is empty; CI scripts are always executed on the VPS through `/workspace/vps.sh`.

---

## P2-27 completed record (2026-10-04, PR #48 / squash `100f226e`, **CI double run all green**)

**Property**=D3 closing (user decision: Scope **B**=entry+transmission+sub-agent; gate control **A**=extended `Modality`, no Boolean field). **Changed side 18 files / +514 −8** (2 new files). CI: push `37145532436` + PR `37145539595` double run all green; **2260 tests / 0 failures / 0 skipped**; local harness **OK (10 tests)**; selfcheck **20/20**.

### A. Root cause (two levels, one is indispensable)
1. `FilesPicker` hard gates audio and video buttons in `provider is ProviderSetting.Google` ⇒ DeepSeek/DashScope users **cannot see the buttons**.
2. The `when(part)` of the OpenAI compatible channel `ChatCompletionsAPI.addNonAssistantMessage` only has Text/Image, and the rest `else -> {}` is **silently discarded**; `isOnlyTextPart()` only counts Text+Image as the "part to be sent" ⇒ `[Audio, Text]` is collapsed into plain text. **Only `GoogleProvider` will serialize Video/Audio. **

### B. Delivery
- **Enumeration**: `Modality` adds `AUDIO` / `VIDEO` (exhaustive `when` only 4 places, two files, all synchronized).
- **Entry**: picker gate control = `provider is Google || Modality.
- **Transfer**: New pure file `ai/.../openai/OpenAIMultimodalParts.kt` (`input_audio{data,format}` / `video_url{url}` + placeholder constant); byte encoding remains in `FileEncoder`, injected with `encode: () -> String?` ⇒ **Not read once when the model is not supported**, and the block shape can be tested without device.
- 
- **Tests**: `OpenAIMultimodalPartsTest` 10 examples (CI run) + `SubAgentContextDigestTest` + 5 examples.

### C. Deliberately not doing it
- 
- **OpenAI Responses API** (`ResponseAPI.kt`) does not add audio and video - user dashscope uses ChatCompletions (known gap: `addUserItems` of ResponseAPI only filters Text|Image, and the entire user message with only audio and video will be lost, which has been recorded in the PR description).
- **Claude / Google not moving**; `ModelRegistry`’s `input()/output()` still only produces TEXT/IMAGE (new modal is manually selected by the editor).

### D. New pit/technique
1. ★ **Word-for-word identical `when` branches must be distinguished by the "function tail"**: `addAssistantMessageJson` and `addNonAssistantMessage` each have a **word-for-word** Image branch (including indentation). The anchor point must be brought all the way to `})\n }` (the former is followed by `// tool_calls`) to be unique - just bringing `else -> {}` will hit two places.
2. ★ **The "read file action" must have an assertion to prove that it did not happen**: the placeholder path must **determine the mode first and then call `encode`**. The test uses lambda with `var read = false` to assert that "the unsupported model has not read the disk once."
3. **Exhaustion of enumeration added values ​​`when` list must be grep** before starting work: `grep -rn "Modality" --include=*.kt . | grep -v "/build/"` List all at once (in this example, there are only 2 files and 4 places, and they are all in the app module).
4. **`--check` dry running mode**: Change patch.py ​​to "prefer all anchor points are unique before dropping the knife". 33 anchor points can be passed through at once to avoid half a dozen states of going back and forth with `git checkout`.

---

## P2-28 completed record (2026-10-04, PR #49 / squash `664bba35`, **CI double run all green**)

**Property**=D4 **Group half** closing (i18n half is completed by P2-20). **Changed side 4 files / +97 −69** (no new files, no new single tests). CI: push `37147889428` + PR `37147894187` double run all green; selfcheck **13/13**.

### A. Gap
`ACCEPT-FIX.md` is clearly stated: P2-20 only adds the zh / zh-rTW strings of four groups of capability switches, **"grouping into advanced/experimental function groups" is not done** - `AssistantBasicPage.kt` is a **flat `FormItem` list** without group headers**, four protocol-level switches (model self-compression/progressive MCP directory/sub-agent context reference/ Freeze the subagent tool surface) and common settings like temperature, tool result budget, etc. are squeezed into the same big card.

### B. Delivery (User decision A: Separate card removed within the page)
The four switches (and their 3 internal `HorizontalDividers`) are **literally** moved out of the big card and put into a new card: the card starts with the title **"Advanced/Experimental Features"** + the subtitle **"Protocol Level/Experimental Switches, all off by default..."** (risk warning + off-by-default annotation), immediately after the big card (before the background card). No changes to the switch body. Added 2 strings × trilingual: `assistant_page_advanced_section` / `_desc`.

### C. Technique/Trap
1. ★ **"Delete + Re-insert in place" reuses the entire section with the same Python variable**: The four switch text `SWITCH_BLOCK` is written only once, Edit1 (delete from the big card) = `old=SWITCH_BLOCK, new=""`, Edit2 (insert new card) = new card = title + `SWITCH_BLOCK` - the indentation is exactly the same (all 12 in the card) spaces), verbatim.
2. ★ **`already_marker` is necessary in the "shift" scenario**: after deleting and inserting again, the `SWITCH_BLOCK` count is still 1, **rerunning will delete the copy in the new card by mistake** - both Edits are marked with `P2-28 (D4)`, and the rerun will abort.
3. ★ **"Eat the closed `}`" Lesson**: Edit2's `old` starts from the closed `}` of the big card (`GRADIENT_HEAD`). If `new` does not start with `}`, the new card will be **embedded into the big card** - the brackets can still be balanced but the semantics are wrong (nested cards). `--check` cannot be caught (the anchor point is the only one), **must be seen by human eyes**. Correction: `ADVANCED_CARD` first line added ` }`.

---

## P2-29 completed record (2026-10-04, PR #50 / squash `695778a3`, **CI double run all green**)

**Properties**=D5 **residue** closing. **Changed 1 file / +21 −4** (no new files, no new single tests). CI: push `37148688416` + PR `37148690107` double run all green; selfcheck **8/8**.

### A. Gap
P2-22 (#43) changed the installation tools to "release + product default disabled" (`mcp_add` defaults to `enabled=false`, `skill_install_*` is no longer automatically enabled), the PR clearly states the remaining: **`mcp_update` omits `enabled` and still defaults to `true`** - editing a disabled server will **silently re-enable** it, exactly D5 "Making a product live without the user's consent" should be eliminated.

### B. Delivery (user decision A: keep the original status)
"Update ≠ Installation": `enabled` of `mcp_update` **changed to read `old` before parsing**, when omitted, the default is **`old.commonOptions.enable`** (retaining the current state), the explicit value still takes precedence. By the way, the missing document in P2-22 is corrected: the prose and schema of `mcp_add` are still written as *default true* → change *default false*; the `enabled` parameter of `mcp_update` originally **does not even have a description** → add "Omit to retain the current state".

### C. Technique/Trap
1. ★ **When the default value is to read "existing entities", the evaluation order must be moved down**: the original `enabled` is calculated before `old`, and it must be `val old = all.firstOrNull{…} ?: return errEnv(...)` before changing to `?: old.commonOptions.enable`. The anchor point replaces the entire segment (`rawName…rawUrl…enabled…headers…timeout…all…old`) together to ensure uniqueness.
2. 
3. **Document debt is also a debt**: P2-22 changed the behavior but did not change the "Defaults to true" copy. The tool description read by the model was contrary to the actual one ⇒ Fixed it in the same batch (prose + schema).

---

## 9. Remaining list (second phase closing review, 2026-10-03)

> Review method: GitHub API actual inspection **36 PRs are all `merged`** (0 open PR / 0 open issue) + the CI double run of master **`e394e221`** (after P2-15) is all green + §8 table is aligned with the completion records of each card one by one. The following are the gaps that were checked.
>
> ★ **2026-10-04 Supplement**: **D4 (grouped half, P2-28 `664bba35`) and D5 (`mcp_update` residual, P2-29 `695778a3`) have been closed** ⇒ Among the 13 questions in the second phase of acceptance so far, **8 in the second phase Articles (D1/D5/D6/D7/D8/D9/D10/D11) are all cleared**; outside the second phase** only D2 (workspace)/D13 (backup migration) remain in the product pool** (D3 has been closed by P2-27, D12 has been closed by P2-17, and D4 this time). Current master=`695778a3`, **50 PR are all merged**.
>
> ★ **2026-10-03 P2-14 Cleanup**: Four strips on the code side (#8 / #9 / #10 / #11) have been closed (PR #35 / `f518a65d`). §9.3 / §9.4 The entire section has been cleared (archived).
>
> ★ **2026-10-03 P2-15 closed**: §9.2 **#7 The second half** has been closed (PR #36 / `e394e221`) - Distribution envelopes now contain `budget_remaining`. **Remaining = Three categories of actual installed equipment** (1 / 2 / 3 of §9.1, **4 acceptance items of P2-14 itself + 1 item of P2-15** have been added)** and the three existing caliber statements (#4~#6) in §9.2**.

### 9.1 Must do (there are clear acceptance conditions, but it has not yet been installed and verified)

> ★ **Item-by-item check list**: `/workspace/rikkalaw-pure/QA-PHASE2.md` (A = 15 items in the second phase / B = 3 T-03 fake agent retests in the first phase / C = §6 pending 4/5; including pre-preparation, evidence collection commands and result summary table).
1. ✅ **The overall installation test of the second phase = completed (passed) on 2026-10-03** - User conclusion: "**The functions of the second phase are basically realized, and there are no obvious vicious bugs**" (15 items in Group A are considered passed). The process found **13 problems** all recorded in `QA-PHASE2.md` **§D**: **8 in the second phase are not malignant** (the only confirmed code defect =**D11** `OrchestrationTree.build` uses `run.id` to check `usageByRun`, the key should be `run.domainId`, 1 row can be repaired, affecting the area arrangement tree display); **5 outside the second period Article ** remains in the product improvement pool. ★ **Not yet run**: Group B (Phone T-03 fake agent retest), Group C (§6 pending 4/5). The following is the original item-by-item acceptance list (archived):
   - **P2-02**: Close a tool → the model receives `tool_not_found`; reopen it to recover.
   - **P2-04**: The child agent can use local tools that the parent **has not enabled**; frozen tools (device UI/sequential confirmation/`subagent_*`) are always rejected and the envelope is readable.
   - **P2-05**: The palette in the expert editor can list local tool directories with the `source=LOCAL` badge.
   - **P2-06**: Create an expert → the list is visible → dispatched successfully; **the killing process is still there after restart** (including `SubAgentProfile` migration).
   - **P2-07**: Upper limit/concurrency setting persistence; concurrency clamp 1..8.
   - **P2-08**: During the arrangement period, the screen will be locked/cut to the background without interruption; the end notification disappears (★ and there is no active run and the service will not be available).
   - **P2-12a**: Run a round of **streaming** dialogue with tools → `usage_records` appears N records (N = actual number of round trips).
   - **P2-12b/c**: The footer's "N calls" are consistent with the ledger; the "usage ledger" on the statistics page has a four-dimensional card count.
   - **P2-12d**: The parent → child node appears in the "Arrangement Tree" of the statistics page, and the tokens are summarized by run (no longer 0).
   - **P2-13**: **Set a small amount → The first distribution is issued, the second time is rejected, and the model can understand the reason for `budget_exceeded`**.
   - **P2-14a** (★ New addition): `/stop` or `subagent_cancel` interrupts a sub-run that has just been dispatched and is still in PENDING → `subagent_get` **does not block RUNNING**, and the concurrent slot is released (no remaining non-final entries in the registry).
   - **P2-14b** (★ New addition): Each entry in `subagent_list` contains `tokens_in` / `tokens_out` / `calls`, which have the same name and the same value as `subagent_get`.
   - **P2-14c** (★ New supplementary registration): When the assistant-level budget limit is set but no session root is distributed → logcat can see warn, and the behavior remains unchanged (still allowed).
   - **P2-14d** (★ New addition): The footer of the statistics page layout tree displays "Used/Budget/Remaining", which is consistent with the ledger (all three languages ​​are normal).
   - **P2-15** (★ New addition): **Without budget**, the distribution return body is consistent with P2-14 byte by byte (no `budget_remaining` key); **With small amount**, the distribution return body is successfully distributed and contains `budget_remaining`, and the value = upper limit - the arrangement has been spent.
2. **Issue T-03 fake proxy retest** (Prefix caching: a mechanism to point the provider base URL to a self-built proxy to capture the full request body and locate 2% hits). The real machine conclusion (serious loss) has been reached on 2026-10-02. What is missing is the positioning of the mechanism. ★ The ledger of P2-11 can now be used as a source of evidence for the same retest (double use for one retest).
3. §6 Pending 4: **T-02 failed path actual test**; Pending 5: **skill-tester / external-automation two paths actual test** (according to "same choke point" accounting).

### 9.2 Known caliber statement (design decision, not a defect, needs to be stated clearly; #4~#6 are existing, #7 has been closed by P2-15)
4. **The budget only counts "sent out child agents"**, and does not include the consumption of the parent's own round (Q1=A) - a parent round of 100,000 tokens has no impact on the budget.
5. **used is a session-level accumulation and will never be reset** (subject to the 90-day retention window of the ledger) ⇒ Long-lived sessions will naturally reach the top, and the upper limit can only be raised manually. If you want to "reset every round" in the future, you will need a new time anchor point.
6. **Concurrency fanout exists race**: N dispatches read the same `used` almost at the same time ⇒ They can pass the gate together and collectively exceed the quota by a certain amount (worst ≈ number of simultaneous dispatches × single cost). This is the inevitable result of "refuse to only look at what has been spent and not predict this cost". The upper limit = assistant concurrency cap (3..8). To close it, you have to change it to "reserved amount".
7. **The parent cannot see the remaining balance** (Caliber A only returns `tokens_in` / `tokens_out` / `calls`, but does not return `remaining`) ⇒ The model cannot self-throttle in advance and can only read the rejection reason after hitting the wall.
   → ⚠ **P2-14d is only half solved**: The statistics page **shows to others** has been solved, but "the parent model cannot see the remaining balance" is still there (that is the diameter of the tool result envelope, not the scope of this card).
   → ✅ **P2-15 closed** (2026-10-03, PR #36 / `e394e221`): Distribution envelopes now contain `budget_remaining` (= upper limit − distribution time has been spent; without upper limit, no key is added). Only move the `SubAgentEngine` gate return value + `SubAgentTools` envelope + `SubAgentRunEncoder`, ** unchanged DAO / gate decision / `OrchestrationBudget` / `OrchestrationGate`**.
8. `subagent_list`'s `encodeRuns` still does not take tokens/calls (only `subagent_get`'s `encodeRun` does).
   → ✅ **P2-14b Fixed**: List entries are completed `tokens_in` / `tokens_out` / `calls`, which have the same name and semantics as `subagent_get` (the encoder is moved to a pure file, and the harness is testable).
9. Gate dispatching with `parentChatId == null` does not take effect**. Today `engine.dispatch` has only one caller of the `subagent_dispatch` tool (proven by grep), and the actual impact is zero; but this is a pitfall for **future** callers (workflow/external automation directly constructs `SubAgentRequest`).
   → ✅ **P2-14c has been closed**: When there is an upper limit but no session root, it will be released after warning (the behavior remains unchanged), and it will no longer be silently bypassed.

### 9.3 Code walkthrough suspicious points → ✅ **All closed** (P2-14 / `f518a65d`, archived)
10. ★ **Canceling a subrun that was started earlier will be stuck in a non-terminal state**: `executeRun` only `markTerminal` within the `try/catch` of `runSubAgentBody`, and `runSubAgentBody` has a suspension point (`agentRunRepo.setStatus(running)`) before entering the try **. If `requestCancel` (`cancelAllForParent` of `subagent_cancel` tool/user `/stop`) is canceled before the coroutine actually starts or at the suspension point, **There is no `invokeOnCompletion` for the entire link** (grep: subagent path nowhere) ⇒ registry entry stops at PENDING/RUNNING: Occupying the concurrency slot (`globalActiveCount` PENDING is also considered active), `subagent_get` always displays RUNNING; `AgentRunBootRecovery` only saves the **ledger row** (you have to wait for a restart), and the registry one will never heal itself.
    - Impact area: existing since Phase 11, **not introduced in P2-13**; the trigger window is narrow (race condition), but both `/stop` and model active `subagent_cancel` can be stepped on.
    - Suggested modification: `executeRun` adds `catch (CancellationException)` / `finally` to cover the whole situation, **only write `CANCELLED` when the run has not yet finalized** (`markTerminal` is an unconditional override, and the current status must be read first before deciding whether to write or not).
    - → ✅ **P2-14a has been revised** (Same purpose, but falls in `executionJob.invokeOnCompletion` of `dispatch` - `finally` of `executeRun` is invalid for "the coroutine was canceled before it was started", only `invokeOnCompletion` can cover this box).

### 9.4 Hygiene items (not blocked) → ✅ **All mouths have been closed** (P2-14 / `f518a65d`, archived)
11. `OrchestrationBudget.remaining()` (P2-07 is reserved for "Ledger UI displays remaining balance") **No production caller** so far** (grep: only its own single test) - P2-12c/12d does not use it, P2-13 uses `overByTokens`/`refusalDetail`. Either connect to the statistics page (by the way, unblock §9.2 Item 7 "The parent cannot see the remaining balance"), or delete it.
    → ✅ **P2-14d has been closed**: Connected to the statistics page orchestration tree (`OrchestrationTree.remaining`), there is now a production caller.
    → ⚠ §9.2 Article 7 **Only half solved at the time**: When looking at the statistics page, "the parent model cannot see the remaining balance" is still there (that is the diameter of the tool result envelope, not the scope of this card). → ✅ **P2-15 has been filled with the other half** (the distribution envelope contains `budget_remaining`).
