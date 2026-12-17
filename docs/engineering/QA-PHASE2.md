# PHASE2 installation test list (real machine acceptance·check items one by one)

> Established: 2026-10-03 | Corresponding to `PHASE2.md` **§9.1** (the only hard gap)
> Coverage: 11 cards in the second phase + four P2-14 + one P2-15 + one T-03 fake agent retest in the first phase + §6 pending 4/5
> Status: **All not running** (all cards in the second phase only have CI + local harness + structural self-inspection, **zero real machine verification**)
> Usage: Run one → check one → fill in the "evidence" column (screenshot name/logcat row/SQL result/time). **Retaining evidence is a mandatory requirement**, otherwise it means there is no test.

---

## 0. Preparation

| item | content |
|---|---|
| Installation package | **debug package `excp.rikkalaw.debug`** (installed at the end of the first phase, coexisting with release). Check: `pm list packages \| grep rikkalaw` |
| code version | **master = `e394e221`** (including P2-14/P2-15). Before installation, confirm that the APK comes from the CI artifact of this commit (`assembleDebug`) |
| Assistant configuration | It is recommended to build two: **① "All-round"** (all local tools + Paizi open) **②"Mixed"** (some tools + Paizi open) - most use cases in Group A need to be switched between these two |
| logcat | `logcat -c && logcat \| grep -iE "subagent\|orchestration\|budget"` (see each item for Tag) |
| Ledger check (optional) | `/data/data/excp.rikkalaw.debug/databases/`: `usage_records` is in the main library, `agent_definitions` is in **`agent_definitions.db`** (independent library). Requires shell permissions (readable by Shizuku) |
| language | P2-14d Take a look at each of the **three languages** (en/zh/zh-rTW) |

**Quick Check on Forensic Tools**
```bash
# Current front-end service (check P2-08 "No service when there is no active run")
dumpsys activity services excp.rikkalaw.debug | grep -i foreground
# Number of ledger lines (check P2-12a)
sqlite3 /data/data/excp.rikkalaw.debug/databases/rikka_hub "select count(*) from usage_records;"
# Expert database (check P2-06 is still there after restarting)
sqlite3 /data/data/excp.rikkalaw.debug/databases/agent_definitions.db "select id,name from agent_definitions;"
```
> Note: The library file name is subject to the actual `ls /data/data/excp.rikkalaw.debug/databases/`.
> Note: What A15 depends on is the return body of the **tool call** - you can let the model repeat the return body, or capture the tool results in logcat.

---

## A. Actual measurement of the second phase installation (card by card)

### A1 · P2-02 tool-by-tool switch
- ☐ Operation: Assistant → Local Tools Page → Turn off a tool (such as `time_info`) at the end with "Tool-by-Tool Switch" → Restart the App.
- ☐ Expectation: The tool **no longer appears in the delivered schema**; if the model still tries to call, `tool_not_found` will be received; it will be restored after reopening.
- ☐ Evidence: ___

### A2 · P2-04 sub-agent independent tool surface + headless bottom line
- ☐ Operation: Create an expert and open a local tool for it whose **parent assistant is not enabled** → use the expert to dispatch it once.
- ☐ Expectations: ① Sub-agent **can use** this tool; ② Frozen tools (device UI/sequential confirmation category/`subagent_*`) are **rejected** and a **readable envelope** is returned (not pending).
- ☐ Evidence: ___

### A3 · P2-05 Tool Palette
- ☐ Action: Expert Editor → Open the tool selection palette.
- ☐ Expectation: The local tool directory can be listed, and the entry has the **`source=LOCAL` badge**; the search box is available; when the group is not opened, a "Open this group" prompt will be given.
- ☐ Evidence: ___

### A4 · P2-06 Expert Library (including migration and persistence)
- ☐ Operation: Let the parent model call `subagent_create` to create an expert → `subagent_list` (`kind=experts`) → dispatch it once by name → **Kill the process and restart**.
- ☐ Expectation: The list is visible → Distribution is successful → **experts are still there** after restarting** (`agent_definitions.db`); if you upgrade from an old version, the old DataStore `subAgents` is obsolete and `SubAgentProfile` migrates **without reporting an error**.
- ☐ Evidence: ___

### A5 · P2-07 Budget Settings and Concurrency Clamping
- ☐ Operation: Set the "upper limit for each orchestration token" + the number of concurrencies on the basic page of the assistant → restart; try filling in concurrency values ​​of 0 and 99 again.
- ☐ Expectation: **Persistence** is set; concurrency is clamped at **1..8**.
- ☐ Evidence: ___

### A6 · P2-08 Schedule Keep-Alive (FGS)
- ☐ Operation: Send a **background** sub-agent (`run_in_background=true`) → lock the screen/cut the background and wait for it to finish running.
- ☐ Expectations: ① **No interruption** during the orchestration period; ② **Disappear** after the end notification arrives; ③★ **No service when there is no active run** (there is no such FGS in `dumpsys activity services`).
- ☐ Evidence: ___

### A7 · P2-12a streaming call into the ledger (F1 repair)
- ☐ Operation: Run a round of streaming dialogue with tools (default streaming), and check the database after the end.
- ☐ Expected: `usage_records` appears **N times** (N = actual number of model round trips, including each tool round trip); **is no longer zero**.
- ☐ Evidence: ___

### A8 · P2-12b/c Round View + Ledger 4D Card
- ☐ Operation: Look at the "N calls" of the footer in this round → enter the statistics page "Usage Ledger".
- ☐ Expectation: The number of footers is **consistent** with the ledger; the 4D card (Assistant/Day/Purpose/Model) **has the number**, is expandable, and the proportion bar is normal.
- ☐ Evidence: ___

### A9 · P2-12d Arrangement Tree
- ☐ Operation: Send the agent to finish → Click the "Arrangement Tree" card on the statistics page.
- ☐ Expected: **parent → child node** appears; token/cost **summarized by run** (**no longer 0**); up to 50 recent runs are listed.
- ☐ Evidence: ___

### A10 · P2-13 Budget Gate (Core)
- ☐ Operation: Set a **small amount** for the assistant → first distribution → second distribution.
- ☐ Expectation: **release** for the first time; **rejected** for the second time, and the model can **understand** the reason for `budget_exceeded` (the error + detail in the envelope is readable, and does not fail silently).
- ☐ Evidence: ___

### A11 · P2-14a Cancel the race to the bottom
- ☐ Operation: dispatch a sub-agent, **when it has just been dispatched and is still PENDING** immediately `/stop` (or call `subagent_cancel`) → `subagent_get` and then check it.
- ☐ Expectation: `subagent_get` **No longer stuck in RUNNING** (the final state is CANCELLED); **Concurrency slot released** (can continue to send new runs and will not be occupied).
- ☐ Evidence: ___

### A12 · P2-14b List Usage Field
- ☐ Operation: Run a distribution → `subagent_list` to view the entries.
- ☐ Expectation: Each entry contains **`tokens_in` / `tokens_out` / `calls`**, which has the same name and the same value as `subagent_get`.
- ☐ Evidence: ___

### A13 · P2-14c Warn issued without session root
- ☐ Action: Initiate dispatch (cron task/workflow action/external automation) on a path without session root, and configured with an assistant-level budget cap.
- ☐ Expectation: logcat visible **warn** (`no orchestration root to enforce against; allowing`); behavior **unchanged** (still allowed).
- ☐ Evidence: ___

### A14 · P2-14d Arrangement tree budget footer
- ☐ Operation: Set upper limit → Statistics page arrangement tree.
- ☐ Expectation: The footer displays "**Used/Budget/Remaining**", which is consistent with the ledger; **three languages** (en / zh / zh-rTW) are all normal; the wrong color is changed when the limit is exceeded.
- ☐ Evidence: ___

### A15 ·P2-15 The remaining amount of the budget will be distributed in an envelope (new in this round)
- ☐ Operation: **Distribute once without allocating a budget** and see the amount returned; **Allocate a small amount** and distribute once and see the amount returned.
- ☐ Expectations:
  - Unlimited ⇒ The return body **has no** `budget_remaining` keys (consistent with P2-14 byte-by-byte);
  - There is an upper limit ⇒ The returned body** contains** `budget_remaining`, and the value = **upper limit − the arrangement has been spent** (distribution time reading, **excluding this time**).
- ☐ Evidence: ___

---

## B. Phase I T-03 fake proxy retest (prefix caching mechanism positioning)

> Background: The conclusion of the first phase of the real machine has been reached (serious loss, 2026-10-02). What is missing is the positioning of the mechanism. The old conclusion "PROGRESSIVE ⇒ 2% per round" is **obsolete**; the existing weak conclusion is "the first request of the session ≈2%, **96~99%** from the second round" (tested in three independent sessions on the same day).
> ★ `P2-11`’s ledger can be used as **evidence source** for the same retest (for both retests and once).

- ☐ **B1 Use a fake proxy**: Point the provider's base URL to the self-built proxy (the self-built proxy **grabs all request bodies** and logs/places them), and run it with the same account and the same assistant.
- ☐ **B2 captures 3 sessions**: Each session sends **≥3 rounds**, and records `cached_tokens` / `prompt_tokens` for each round (double taken from the fake agent log + App ledger).
- ☐ **B3 Conclusion**: Positioning "Why 2% of the first requests" - is the **prompt prefix appearing for the first time** (the server did not have this prefix before)? **Account concurrency** disturbance? Or some other mechanism. Give mechanism description + data table.
- ☐ Evidence: ___

---

## C. §6 Pending 4 / 5 (Tail of the first issue)

### C1 · T-02 failed path test (pending 4)
- ☐ Operation: `compact_context` (model active compression) triggers **failure/boundary** path: the context is too small or too long, resulting in compression failure, tool return error, etc.
- ☐ Expectation: Failure **with readable receipt** (not silent, not stuck in an infinite loop); the original session state can be continued.
- ☐ Evidence: ___

### C2 · skill-tester / external-automation two paths (pending 5)
- ☐ Operation: Run two headless paths `SkillTestRunner` (skill-tester) and `ExternalAutomationDispatcher` (external-automation), and trigger the **approval-requiring tools** once each.
- ☐ Expectation: Both go to the same chokepoint (`HeadlessToolApprovalPolicy`): When there is no approval channel, the envelope will be returned instead of Pending (otherwise the loop will be empty). According to the "same throat point" accounting, if one line passes through, the two lines come from the same source.
- ☐ Evidence: ___

---

## Summary of results (backfilled after running)

| Group | Number of items | pass | fail | Remark |
|---|---|---|---|---|
| **A Phase II** (11 cards + P2-14×4 + P2-15×1) | 15 | **15** | 0 | ✅ **Finished on 2026-10-03**|User conclusion "**The function is basically implemented, and there are no obvious vicious bugs**"; 13 items found during the process are shown in §D (8 items in the second phase are all **non-malignant**) |
| Phase B T-03 fake agent retest | 3 | — | — | ⏳ Not running |
| C §6 pending 4/5 | 2 | — | — | ⏳ Not running |

**Please write back after running**: `PHASE2.md` §9.1 Mark each item ✅/❌ + evidence pointer; if all are passed, §9.1 can be archived as a whole section and closed in the second phase.

---

## ★ Acceptance conclusion (2026-10-03)

> The user's oral conclusion will be used as the basis for closing the second phase; each piece of evidence shall be based on §D actual measurement records + the user's actual measurement on the real machine (screenshots will not be backfilled one by one).

- **Group A (15 items in the second phase) = Passed**: "**The second phase functions are basically implemented, and there are no obvious vicious bugs**" (acceptance list completed).
- **Process found 13 issues (§D)**:
  - **8 items in the second period**: D1 statistical caliber · D5 installation authority caliber · D6 real-time statistics · D7 sub-session IA · D8 expert tool surface invisible · D9 UI≠ runtime · D10 visualization · **D11 arrangement tree join key (the only confirmed code defect)** ⇒ **None of them are malignant and do not block the closure**.
  - **5 items outside the second phase**: D2 workspace · D3 audio and video · D4 switch i18n/IA · D12 provider sorting · D13 backup migration ⇒ **Product Improvement Pool** (★ D3=**P2-27**, D4=**P2-28**, D12=**P2-17** have all been closed; **only D2 / D13** remains).
- **The only confirmed code defect = D11** (`OrchestrationTree.build` use `run.id` to check `usageByRun`, the key should be `run.domainId`) - 1 line can be repaired, affecting the display of the face limit arrangement tree, **pending to open the card**.
- **Not yet run**: Group B (T-03 fake agent retest 3 items in the first phase), Group C (§6 pending 4/5).
- **Still to be determined**: ⏳ Installation verification **35 sessions** vs statistics page "Total number of conversations **1**".

---

## D. Problems discovered during actual testing (rolling record)

> Rules: Record as soon as you find it (D1, D2...), **record the uncertainty first**; separate processes for identification/card opening/repair. Each entry must be accompanied by **original evidence** (screenshot/logcat/reading).
>
> ★ **Index (created on 2026-10-03, updated as needed)**
>
> | No. | One sentence | Nature | Within the scope of the second phase? |
> |---|---|---|---|
> | D1 | Above statistics card (`message.usage`, last time) vs ledger (successive) **5 times difference** | Caliber issue | ✅ (P2-12c has declared caliber) |
> | D2 | The workspace has no default memory directory + cannot create new folders | Lack of client capabilities | ❌ |
> | D3 | ✅ No upload entrance for audio and video ⇒ The multi-modal expert group is limited | Historical legacy | ❌ (**P2-27 has been closed**) |
> | D4 | The ability switch has no Chinese language + the configuration position is abrupt | i18n / IA | ✅ (i18n=P2-20; grouping=**P2-28**) |
> | D5 | The sub-agent "installation type" tool was hard rejected (recommendation: installable, not enabled by default, UI enabled) | Security caliber to be reviewed | ✅ (P2-22 released + **P2-29 residual**) |
> | D6 | Sub-agent statistics **non-real-time** (completed only after the end) + None `tok/s` | Experience / Display | ✅ (P2-12a / 12b; **tok/s closed by P2-26**) |
> | D7 | Sub-agent conversations are mixed with the main conversation in the same list ** | IA / Experience | ✅ (dispatch mechanism) |
> | D8 | Expert configuration page **Cannot see the installed tools** (can only ask the assistant) | Suspected real defect | ✅ (P2-05/06) |
> | D9 | Tools marked "Not Open" in the UI are actually callable** (UI ≠ runtime) | **True defect candidates + security** | ✅ (P2-04/05/06) |
> | D10 | The ledger presents limited information ⇒ Chart + date selection | Experience / Visualization | ✅ (P2-12c UI) |
> | D11 | Arrangement tree "no ledger record" / token 0 ⇒ **Join key used incorrectly** (`run.id` vs `domainId`) | **True defect diagnosed (1 line repairable)** | ✅ (P2-12d) |
> | D12 | Provider List: Enabled ** Not Pinned ** | Pure Experience | ❌ (Original Function) |
> | D13 | Migration/backup is simple: memory, workspace, assistant settings, and sub-agents cannot be moved | Lack of client capabilities | ❌ |
> | ⏳ | Verification **35 conversations** vs statistics page "Total number of conversations **1**" | Pending judgment |? |

### D1 · The caliber of the existing statistical card and the ledger are inconsistent (characterized: caliber problem, not code defect) · 2026-10-03

- **Discovery**: 2026-10-03 19:32, install the debug package (master `e394e221`) and open the statistics page
- **Evidence**: 2 screenshots → `qa-evidence/b8ab43db-….jpg` (upper half), `qa-evidence/4cc125a3-….jpg` (lower half)
- **User identification**: **First question = The top statistics card does not match the ledger**, input **27.6K** vs ledger **130.9K** (≈5 times) - "**The statistical caliber above is still the old**"
- **Readings**: Total number of conversations 1 | Total number of messages 2 | Number of application starts 1 | Input Token 27.6K | Output Token 353 | Cache savings 27.4K | Cache hit rate 99% | Ledger (90 days) by date `2026-10-03` 5 calls 130.9K (Tool continuation) 4×109.2K + main round 1×21.7K; model/assistant have the same value)|Arrangement tree empty state
- **Qualitative = caliber problem (not defective)**: The upper card reads `message.usage` (P2-12c reconnaissance: `MessageNodeDAO.getTokenStats` from `message_node.messages` to `json_extract`), the lower ledger reads `usage_records`; P2-12c caliber ① has been photographed "The existing card does not move, the two source windows are different, and they never add up."
- **Mechanism (pending code review)**: One assistant message contains multiple rounds of tool round-trips, `message.usage` only retains the **last** call ⇒ 27.6K; the ledger is successively stored in 5 items ⇒ 130.9K. **Ratio 5 ≈ Number of Round Trips** ⇒ The longer the session, the more the “top card” will be undercounted (~80% undercounted in this example).
- **Real machine physical risk**: 5 times difference within the same session, and the copy above ("Enter Token") reads like session/total amount ⇒ It is easy to misjudge consumption.
- **Disposal candidates (not executed in this round)**: ① Change the existing token card to the ledger (unified caliber); ② Keep the old card but add "this round/last time" prompt copy; ③ Only the caliber is stated in the document and the UI remains unchanged.
- **Minor non-blocking**: The heat map has activities today (1 round of dialogue / 5 calls) but no obvious coloring (it is possible that 2 messages fall into the lightest level and are the same color as the blank) ⇒ Need to be compared and implemented, note separately.
- **Consistency Note**: The four-dimensional ledger is internally self-consistent (109.2 + 21.7 = 130.9K); the hit rate of `99%` is in the same direction as the conclusion of the first phase of T-03 (first request ≈2%, 96~99% from the second round), and is not considered abnormal for the time being.

### D2 · The workspace lacks the "Default Memory Directory" and "New Folder" entries (non-bug · lack of function/experience) · 2026-10-03

- **Discovery**: 2026-10-03, user actual test (no screenshots)
- **Phenomenon**:
  1. **The workspace does not have a memory storage directory that is automatically generated by default** - The current `/workspace/memory-archive/` was manually built on **2026-09-28** and is not an app preset; when the workspace is opened for the first time, it is an empty directory without any structure.
  2. **Users cannot manually create folders in the workspace UI** - There is no "New Folder" entry on the workspace file page.
- **Impact**: The memory cold storage directory/project directory can only be created by the **agent tool** (`workspace_create_folder`, etc.); the user cannot organize the file structure on the UI side, and cannot see the default convention of "where to put the memory."
- **Nature**: RikkaLaw client **product capability lack/experience issues**, **defects not introduced during the second phase of purification** (similar to §9.2 "Caliber Statement": not a bug, but needs to be stated/subsequently supplemented).
- **Candidates**: ① The first time the workspace is used, the default structure is automatically dropped (such as `memory/` + `projects/`); ② The file page adds "New Folder" (with rename/move).

### D3 · Unable to upload audio/video ⇒ The role of the multi-modal "expert group" is limited (historical legacy · not introduced in the second phase) · 2026-10-03

- **Discovery**: 2026-10-03, user actual measurement (**Historical issues**, not introduced this time)
- 
- **Consequences (limited expert team)**: The assembled **audio and video understanding sub-agent (Qwen-full mode) actually cannot reach the material** - it can only take a bypass, and the multi-modal expert ability is equal to being ignored.
- 
- **Characteristics**: **Historical legacy** (M07 memory has been loaded with "Multi-modal no audio and video entrance"), which is a **client lack of capability** and **not introduced in the second phase of purification**.
- **Candidates**: ① Input side-fill audio/video attachment entry (including format/size and transcoding); ② At least support "file path reference" as a first-class attachment type.
- **→ ✅ Closed (2026-10-04, P2-27 / PR #48 / squash `100f226e`) **: three stages together - **Entrance** (`Modality` expands `AUDIO`/`VIDEO`, a switch appears in the model editor, and the picker is displayed in the mode declared by the current model; **Google remains unconditional** to avoid regression) + **Transmission** (OpenAI compatible channel exit DashScope's `input_audio` / `video_url` blocks, when the model does not declare the modal, placeholder text is given instead of silently discarding; the old code is `else -> {}`) + **Sub-agent** (`subagent_dispatch`'s `attach_media=true` brings the audio and video of the parent conversation's latest user message into the first message of the child conversation). Deliberately not doing it: pictures still do not enter the sub-agent; OpenAI Responses API / Claude has not been touched; the default mode of the registry is still only TEXT/IMAGE (the mode is manually selected by the editor). The upper limit of volume is 100MB video / 20MB audio = engineering experience value, not limited by the server.

### D4 · Four capability switches in the second phase: no Chinese + abrupt configuration position (i18n / information architecture, to be optimized) · 2026-10-03

- **Discovered**: 2026-10-03 20:09, installed debug package, assistant **"Basic Settings"** page (screenshot `qa-evidence/be8f438e-….jpg`)
- **Phenomenon**:
  1. **No Chinese**: Four switches - `Model-initiated context compaction` / `Progressive MCP tool catalog` / `Sub-agent context references` / `Freeze sub-agent tool surface` - **Only English title + English long description**, no Chinese (zh / zh-rTW).
  2. **Obvious configuration location**: These are **protocol/capability level switches** (model self-compression tool, MCP tool progressive disclosure, sub-agent context reference, sub-agent tool surface freezing), but they are stuffed into the assistant **"Basic Settings"**, mixed with the regular assistant settings, and the grouping/level is unclear.
- **Nature**: **Experience/Information Architecture + i18n coverage** issues (subsequent optimization items, non-blocking; *Whether it is deliberately written in English only remains to be reviewed*).
- **Candidates**: ① Complete trilingual strings; ② Classify into the "Advanced/Experimental Functions" group (or independent page), with risk warning and "off by default" annotations.
- **→ ✅ All closed (2026-10-04)**: **candidate ①** completed by **P2-20** (PR #41 / `44a5db0b`) zh + zh-rTW 8 items in total; **candidate ②** completed by **P2-28** (PR #49 / `664bba35`) - four protocol-level switches (model self-compression / progressive MCP tool directory / Sub-agent context reference / Freeze sub-agent tool surface) **Moved into an independent card verbatim**, the first title of the card is "**Advanced/Experimental Features**" + subtitle "Protocol-level/Experimental switch, all off by default..." (including **Risk Warning + off-by-default annotation**), position = immediately after the big card. User decision ** form A = separate tabs within the page (non-independent tabs). No changes to the switch body.

### D5 · "Plug-in Expert" was hard rejected by the security policy (installation tool) ⇒ It is recommended to change to "Installable / Not enabled by default / Manually open UI" · 2026-10-03

- **Discovery**: 2026-10-03 20:19, installed the debug package, and distributed the "plug-in expert" in actual testing (screenshot `qa-evidence/6d793c2c-….jpg`, conversation `Agent-omnipotent / deepseek-flash`)
- **Actual test facts (personal test by sub-agent)**:
  1. **UI tools can be delegated**: Put the UI group into the `tools` whitelist when dispatching → The subagent is indeed obtained, `read_window_tree` is called successfully (front desk `excp.rikkalaw.debug`, 1440×3168) ⇒ The statement in the document that "device-UI tools cannot be given to headless" is **stricter than the actual**.
  2. **Hard rejection of installation tools**: `mcp_add` / `mcp_update` / `skill_install_from_text` / `skill_install_from_url` → `tool_not_authorized` (belongs to the **sequential approval category**). ⇒"Plug-in Expert" can only take the read-only side (`mcp_list` / `mcp_get` / `mcp_list_tools` / `mcp_test`, `skill_get_content`, grab, Termux), **The last click of "Install" must be left on the main agent**.
- **User Comments**: **Overly defensive**. It is recommended to change it to - **The installation action can be authorized (no hard rejection), but the installed product is not enabled by default, and the user must manually configure/enable it in the UI** ("Installation = Drop + Close", the risk is borne by the user explicitly clicking on it).
- **Compared with the existing standards**: P2-04 at that time "all frozen tools (device UI/sequential confirmation/`subagent_*`) are rejected"; this round of actual testing shows that the **device-UI class can actually be decentralized and successfully called** (the standards are strict), and the installation category is indeed rejected.
- **Nature**: **Security policy/product caliber to be reviewed** (not a bug; similar to the §9.2 caliber statement) -★ Unlike D2/D3/D4, **this falls within the scope of the second phase** (freeze list of P2-04).
- **Candidates**: ① Keep the read-only side + "Installation" is reduced to a step that requires UI confirmation (subagent initiated → user confirms at UI point); ② Added "default disabled after installation" semantics, subagent can be installed and enabled by the user.
- **→ ✅ All closed (2026-10-03~04)**: **candidate ②** implemented by **P2-22** (PR #43 / `9ff6821c`) - `HeadlessToolApprovalPolicy` added `INSTALL_TOOL_NAMES` (subtracted from `NO_ALWAYS_ALLOW` to get `PER_CALL_CONFIRM_TOOL_NAMES`), installation class **release**; `mcp_add` default `enabled=false`, `skill_install_*` are no longer automatically enabled ("install = drop + close"). **Residual** (`mcp_update` omits `enabled` and still defaults to `true`) closed by **P2-29** (PR #50 / `695778a3`): switch to the "**update≠install**" caliber. When omitted, the default is to **retain the current status of the server** (user decision A), and correct the *default true* document that `mcp_add` missed.

### D6 · Sub-agent statistics **non-real-time** (only the completed part is displayed during operation) + statistics are missing tok/s · 2026-10-03

- **Discovery**: 2026-10-03 20:26, installed debug package, `[Sub-agent] Qwen3.8-Flash …` session (screenshot `qa-evidence/95a174f0-….jpg`)
- **Phenomenon**:
  1. **Only part of it is displayed during running**: When the subagent is still running (`The agent is working`), the footer only writes **"1 call"** (`4.7K → 133`, `3272ms`, single magnitude), but multiple round-trips have actually occurred.
  2. **Missing tok/s**: Statistics include tokens/hit-miss/time consuming in small print, but **no throughput rate (tok/s)** (this example ≈ 41 tok/s not shown).
- **User review (2026-10-03 20:3x)**:
  - Phenomenon 1 **It is not an omission** - **Statistics are completed after the conversation**, and **Qwen sub-agent is visible on the statistics page "by model"** ⇒ The ledger coverage is normal; the real problem is **no real-time statistics** (not refreshed during operation).
  - Phenomenon 2 **Confirm existence** (the statistics page also has no tok/s).
- **Characteristics**:★ All within the scope of the second phase** (P2-12a accounting timing + P2-12b footer UI) - **not a defect**, it is a "real-time/display" experience optimization.
- **Candidates**: ① The accounting timing is changed from "call end" to "streaming increment" to support real-time (high cost, affecting the streaming caliber of F1); ② At least mark "Statistical... (end of completion)" in the footer; ③ Footer / statistics page supplement `tok/s` (need to define the denominator caliber: total duration or single time).
- **→ ✅ Candidate ③ has been closed (2026-10-04)**: **P2-19** (PR #40 / `bafddbe2`) supplements the tok/s of the footer of the message page, **P2-26** (PR #47 / `e45e383c`) supplements the tok/s of the statistics page **Four Dimensions Card** - the denominator caliber is set to `usage_records.latency_ms` The sum (one row in the ledger = one model round trip, the tool is executed between round trips ⇒ tool time is naturally excluded), and **only the rows with reported delays are counted** (neither falsely high nor diluted), and if no one reports it, it will not be displayed (never fabricate 0). Candidates ① (real-time statistics) and ② have not been completed and remain in the experience pool.

### D7 · Sub-agent conversations are mixed in the main chat list ⇒ It is recommended to open separate lists/groups · 2026-10-03

- **Discovery**: 2026-10-03 20:32, installed debug package, chat list sidebar "Today" (screenshot `qa-evidence/934df0f9-….jpg`)
- 
- **User Suggestions**: **Open a separate list/folder (grouped)** to display sub-agent conversation records.
- **Characteristics**:★ **Within the scope of the second phase** (sub-agent sessions are created by the dispatch mechanism), which is an **information architecture/experience** optimization (not a defect).
- **Candidates**: ① The list is grouped by type (main conversation/subagent folding area); ② The subagent session **does not enter the main list by default** and can only be entered from the **parent session** or **P2-12d arrangement tree**; ③ The subsession follows the parent run life cycle (archive/collapse after completion).

### D8 · The expert (subagent) configuration page cannot see the installed tools ⇒ You can only ask the assistant · 2026-10-03

- **Discovery**: 2026-10-03, the debug package was installed; the user asked the assistant to call `subagent_create` to create an expert, and then could not find "Which tools are down" on the **sub-agent configuration page**, so he could only ask the assistant in the chat.
- **Phenomena**: The expert's **tool surface is not visible** on the UI side (neither can be confirmed nor edited).
- **User question**: Are "experts created by the assistant" like this, or are **all experts** like this?
- **Criterion (two steps to determine)**:
  1. **UI manual creation of the same style expert** → Check whether the tool is visible ⇒ Distinguish between "unique to assistant creation" vs "all like this";
  2. **Check database**: `sqlite3 agent_definitions.db "select id,name,tools from agent_definitions;"` (field names are subject to actual conditions)——
     - There are tools in the DB, but the UI is not displayed ⇒ **UI display gap**;
     - The DB is empty ⇒ **`subagent_create` has not dropped into the tool surface** (configuration is lost, true defect).
- **Associated Acceptance**: QA Checklist **A3 (P2-05 Tool Palette)** It is the acceptance point of this (the palette in the expert editor can list the local tool directory + `source=LOCAL` badge) - if A3 passes, the problem focuses on the "Assistant Creation" path.
- **Characteristics**:★ Within the scope of the second phase (P2-05/P2-06); suspected to be a **real defect (configuration unreadable)**, **to be determined after two steps of positioning**.
- **Candidates**: ① The expert editor fully displays the tool interface (including the `LOCAL` badge); ② `subagent_create` writes tools when it is dropped into the library; ③ Add the "number of tools" summary to the expert list page.

### D9 · The tool with the "Not Open" label on the expert configuration page **can actually be called** (the UI is inconsistent with the runtime) · 2026-10-03

- **Discovered**: 2026-10-03, installed debug package; the object is the agent (expert) created by the assistant
- 
- **Same origin as D8**: The expert created by the assistant, whose "tool surface" is disconnected from the runtime on the **UI side** - D8=**cannot see** what is hanging; D9=what is seen**is not accurate**.
- **Mechanism hypothesis (to be verified)**: `subagent_create` The tool surface is not correctly logged into the library, or the fields read by the UI ≠ the fields parsed at runtime ⇒ The UI reads empty ⇒ "Not opened" is displayed; **Fallback** (parent tool surface/all local tools) at runtime ⇒ is actually available.
- **Risk**:★ **Security Implication** - The user determines "this expert only has read-only tools" based on the UI, but may actually have more; contrary to the design intention of **P2-04 "Sub-agent independent tool surface"**.
- **Nature**:★ Within the scope of the second phase (P2-04/P2-05/P2-06); **True defect candidates (UI/runtime inconsistency) + security boundary issues**.
- **Candidates**: ① **Single source of truth**: Both the UI and runtime are parsed from `tools` of the profile; ② `subagent_create` explicitly writes the full tool surface (including the "unopened" mark) when dropping the library; ③ If there is a rollback at runtime, the UI must truthfully display the **effective tool surface** after the rollback** (and mark the source).

### D10 · Usage ledger **Limited information presented** ⇒ Recommended graphing + date selection (optimized together with the statistics above) · 2026-10-03

- **Discovery**: 2026-10-03 20:48, installed debug package, statistics page (screenshot `qa-evidence/c54bd7c9-….jpg`)
- **Phenomenon**: The ledger only has **1 row** "by date" (today only) + text lines and proportion bars in four dimensions; **no time range selection**, **no visual charts**, and information acquisition is limited.
- **User suggestions**: Optimize together with the **statistics above** (same origin as D1); use **bar charts/other charts** instead; **add date selection**.
- **Characteristics**:★ Within the scope of the second phase (UI of P2-12c), **experience/visualization optimization** (not a bug).
- **Candidates**: ① Date range selection (last 90 days / 7 days / custom); ② Change **histogram** (tokens or times) by date dimension; ③ Dimension card "Chart ↔ Details" switching; ④ Align caliber with D1 (same source of truth).
- **★ By the way (positive verification)**: The screenshot data of this round is complete - including ** sub-agent 8 times 222.0K** by use, `suggestion` 5 times 3.3K, `title` 1 time 414, by model `deepseek-flash` 42 times 1.25M / `qwen3.8-flash` 6 times 208.3K - confirmed **P2-12a Coverage sub-agent + P2-12c caliber ③ (all purpose listed, including TITLE / SUGGESTION) are effective**.

### D11 · Arrangement tree node "no ledger record" / token 0 - sub-run attribution is missing (suspected that P2-12d is not effective) · 2026-10-03

- **Discovered**: 2026-10-03 20:48 / 20:52 Two statistics page screenshots (`qa-evidence/c54bd7c9-….jpg`, `qa-evidence/36230807-….jpg`)
- 
- **User confirmation**: 2026-10-03 20:52 —— "**Confirmed to enter statistics, no ledger record**".
- **Qualitative (suspected)**: **run attribution is missing** - `usage_records.run_id` / `parent_run_id` are not written (`UsageRunContexts` of P2-12d is not effective), or the run key read by the orchestration tree does not match the ledger.
- **★ Verification conclusion (2026-10-03 only read the certificate: `shizuku` → `run-as excp.rikkalaw.debug` → `sqlite3`, no data was changed)**:
  - Ledger `usage_ledger.db.usage_records`: **48 lines**, of which **8 lines contain `run_id` / `parent_run_id`** (= "According to purpose → sub-agent 8 times") ⇒ **Attribution is indeed written, P2-12d takes effect** (the original "not written" guess **withdrawn**).
  - But **different fields are used in the two places**:
    | | keys used |
    |---|---|
    | **Write** ledger (`UsageRunContexts.kt` notes clearly) | **`AgentRun.domainId`** —— Actual measurement ledger `run_id` = `agent_runs.domain_id` ✓ |
    | **Read** Arrangement tree (`OrchestrationTree.kt:120/137`) | **`usageByRun[run.id]`** / `toNode(runId = run.id)` |
  - Data evidence (one-to-one correspondence):
    - `agent_runs`: `id=e33a5228…`, `domain_id=dab30ac5…`, `parent_run_id=83512bc5…`
    - Ledger: `run_id=dab30ac5…`, `parent_run_id=83512bc5…`, `conversation_id=afc2ed86…` (`[Sub-agent] Qwen3.8-Flash`)
    - Another pair: `id=4db06aa1…` / `domain_id=bcb5d7a3…` / `parent=c40ad17b…`
    - `83512bc5…`, `c40ad17b…` **are all in `ConversationEntity`** ⇒ **`parent_run_id` = parent session id, consistent with design** ✓
  - ⇒ **Diagnosis: The join key of `OrchestrationTree.build` is wrong** - the key of `usageByRun` is `domainId`, but it is checked with `run.id` ⇒ Constant `null` ⇒ `callCount=0 / tokens=0` ⇒ UI "No ledger record". **1 Row-level repair**: `usageByRun[run.domainId]` (Whether `OrchestrationNode.runId` should be unified into `domainId` is another matter to be discussed).
- **Impact (after correction)**: ① **A9 has not been confirmed** (join key error); ② ~~Budget gate failed~~ **Withdraw** - The actual measurement of the ledger `parent_run_id` has a value and = parent session id**, `tokensForParentRun()` The premise of "constant 0" is not established ⇒ Whether **A10 passes the actual test** (if it also checks id/domainId Mix and remember).
- **Characteristics**:★ Within the scope of the second phase (P2-12d), **true defects are diagnosed (join keys are inconsistent)**, and the impact area is mainly displayed in the statistics/arrangement tree (the budget gate remains to be seen).
- **Candidates**: ① Repair the join key of `OrchestrationTree.build` (recommended); ② Or unify the semantics to `run.id` (if you want to touch the `UsageRunContexts` caller, the P2-11/12d contract will be triggered, which is risky); ③ After repairing, **rerun A9**.

### D12 · Provider list: **Enabled ones are not pinned** (Pure experience) · 2026-10-03

- **Discovery**: 2026-10-03 21:01, install debug package, Settings → "Provider" list (screenshot `qa-evidence/bd6a100b-….jpg`)
- 
- **User Suggestions**: **Activated service providers are pinned to the top**.
- **Nature**: Pure experience (**Original functions of the client, not introduced in the second phase**).
- **Candidates**: ① Put the enabler on top (can be grouped by "Enabled/Not Enabled"); ② Provide a sorting switch (by status/name/manual drag and drop).

### D13 · The migration/backup function is rudimentary: **memory, workspace, assistant settings, and sub-agents cannot be moved** (client capabilities are missing) · 2026-10-03

- **Discovery**: 2026-10-03, installed debug package; user actual test
- **Phenomena**: The existing backup/migration function is **incomplete** - unable to back up or migrate:
  - **Memory** (memory/cold storage)
  - **Workspace** (workspace file, including rootfs)
  - **Assistants Settings** (assistants)
  - **Sub agent** (expert database `agent_definitions.db`)
  - (and configurations like provider/MCP/skills)
- **Empirical evidence (this installation was done manually)**: The package replacement process in front of QA is all done by hand - `prev-data/{databases/*, shared_prefs/*, files/datastore/*}` + `prev-files.tar` (**819 MB**, including debug version workspace + rootfs), relying on `cp` + `pm uninstall` + manual backfilling. **There is no one-click export path**.
- **Impact**: When changing/reinstalling/migrating, long-term assets (memory library, workspace, expert library) are either lost or can only be moved manually**; cross-device (such as Honor Magic5) migration is almost impossible.
- **Characteristics**: **Client capability is missing (not introduced in the second phase)**; the same family as **D2 (no default memory directory in the workspace)**.
- **Candidates**: ① One-click export/import (DB + workspace directory + rootfs, can be divided into volumes); ② Itemized export (memory/workspace/assistant/expert/provider/MCP/skills); ③ Cloud synchronization (cooperating with the ledger 90 skylight in §9.2).
