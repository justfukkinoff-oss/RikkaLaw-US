# PHASE2 acceptance repair batch (ACCEPT-FIX) · 2026-10-03

> Source: `QA-PHASE2.md` §D Issues discovered during acceptance. The user ordered "one-time solution" and the scope was confirmed.
> The construction method follows the `p2xx/` skeleton: `patch.py` (uniqueness assertion + already_marker guard) → `put.sh` on VPS `/tmp/p2xx` →
> VPS execute patch (repo `/tmp/pure-t01`) → `harness.py` (local kotlinc) → `selfcheck.py` → `push.sh` →
> `mkpr.py` → `check_ci.py` → `merge_pr.py`. **CI is the only access control** (assembleDebug + testDebugUnitTest).

## Scope (user confirmation)
Included: **D11 · D8/D9 · D6 · D1 · D12 · D4 · D5**
Excluded: D7, D10 (the UI is medium, can be followed); D2/D3/D13 (the client capability is missing, separate product cards will be established).

## Card table and status
| Card | entry | root cause | state |
|---|---|---|---|
| P2-16 | D11 | `OrchestrationTree.build` join key `run.id` vs ledger `domainId` | ✅ PR#37 merge `13d518c0` |
| P2-18 | D1 | Statistical card reading `message.usage` (last time) vs ledger (sequential) | ✅ PR#39 Merge `b3436497` |
| P2-17 | D12 | Provider list is not pinned to enabled | ✅ PR#38 merge `7a09b759` |
| P2-19 | D6 | footer is missing tok/s (denominator=generation time)| ✅ PR#40 merge `bafddbe2` |
| P2-20 | D4 | Four capability switches without Chinese (i18n half)| ✅ PR#41 merge `44a5db0b` |
| P2-21 | D8/D9 | Expert inheritance interface UI is invisible/easy to misread | ✅ PR#42 merge `1dec9d2d` |
| P2-22 | D5 | Installation tools are hard to reject → install=download+default disabled | ✅ PR#43 merge `9ff6821c` |

> Numbering sequence = actual start sequence (P2-17 is D12, P2-18 is D1, opposite to the original estimate).

## Key decisions and legacy
- **D6 Denominator**: Using the sum of `usage_records.latency_ms` (delay per call) - one ledger row = one model round trip, tool execution** between round trips ⇒ naturally excludes tool time. The tok/s of the statistics page dimension card **has been closed by P2-26** (PR #47 / squash `e45e383c`, 2026-10-04): `UsageStatBucket` plus `measuredOutputTokens` / `generationMs` / calculated attribute `tokensPerSecond`, all four dimension cards are displayed by day/purpose/model/assistant; if no one reports delay, it will not be displayed.
- **D1 caliber**: The top token card reads the ledger `total` (same source as the lower ledger); the count (dialogue/message/startup) remains in the message library; the old value is rolled back when not loaded.
- **D4 Grouping Half**: `AssistantBasicPage.kt` is a **flat FormItem list** without grouping headers. It is classified into "Advanced/Experimental" and is a full page reconstruction, which is a separate card. This card only adds zh + zh-rTW, a total of 8 i18n.
  → ✅ **P2-28 has been closed (2026-10-04, PR #49 / `664bba35`)**: The four protocol-level switches have been moved **verbatim** into independent cards. The first title of the card is "Advanced/Experimental Functions" + the subtitle "Protocol-level/Experimental Switches, all off by default..." (risk warning + off-by-default mark), fine-tuning position = immediately after the big card. There are no changes to the switch body, and 2 new strings × three languages ​​are added. (User's decision A = separate independent cards within the page, non-independent tabs.)
- **D8/D9 evidence**: The equipment expert library actually checked that all 4 experts have `local_tools=NULL`, and only `slug` have value ⇒ Inherit the entire tool surface of the parent assistant; it is correct at runtime, and the UI honesty is fixed (the badge is always displayed on the card + the editor clearly states "inherit = the complete surface of the parent").
- **D5 Semantics**: Install = drop to disk + disabled by default. `mcp_update` Still defaults to true when `enabled` is omitted (old behavior retained, PR#43 logged).
  → ✅ **P2-29 has been closed (2026-10-04, PR #50 / `695778a3`)**: Use the "Update ≠ Installation" caliber instead - when `enabled` is omitted, the current status of the server will be retained by default (`old.commonOptions.enable`), and the explicit value will still take precedence; by the way, the prose/schema of `mcp_add` will be corrected (*default true* that was missed in P2-22 → *false*) and `mcp_update` missing `enabled` parameter descriptions. (User’s decision A = keep the original status.)

## All this batch has been closed (2026-10-04)
7 cards 7 PR **All merged** (PR #37~#43): P2-16 `13d518c0` / P2-17 `7a09b759` / P2-18 `b3436497` / P2-19 `bafddbe2` / P2-20 `44a5db0b` / P2-21 `1dec9d2d` / P2-22 `9ff6821c`.

## Follow-up cards (remaining acceptance cards other than this batch have been merged)
| Card | entry | deliver | result |
|---|---|---|---|
| P2-23 | D7 (main body)| Sub-agent sessions are archived into **Protected Folder** (`Settings.subAgentArchiveFolders`, protection = is the target and is not empty)| PR#44 `84e2a288` |
| P2-24 | D7 (second entrance)| Assistant settings Basic page source selection folder | PR#45 `8ef376bb` |
| P2-25 | D10 | Statistics page revision: delete the 52-week heat map and add the stacked bar chart of the past 30 days + the number of calls line | PR#46 `5a591ed2` |
| **P2-26** | **D6 (remaining)** | **Statistics page four-dimensional card supplement `tok/s`** | PR#47 `e45e383c` |
| **P2-27** | **D3** | **Audio and video entrance + Chat Completions transmission + sub-agent `attach_media`** | PR#48 `100f226e` |
| **P2-28** | **D4 (Group and Half)** | **Four protocol level switches are detached into the "advanced/experimental function" independent card + trilingual 2 strings** | PR#49 `664bba35` |
| **P2-29** | **D5 (residual)** | **`mcp_update` Retain original status when `enabled` is omitted + document correction** | PR#50 `695778a3` |

**Current master=`695778a3`, 50 PR fully merged, 0 open PR / 0 open issue. ** ★ D4 / D5 So far **all closed** (i18n is released by P2-20, installation type release is released by P2-22).
