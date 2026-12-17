# Design notes

> Why this fork exists, the rules it holds itself to, and how the work was sequenced.
> For the feature detail see [PURE-FEATURES.md](PURE-FEATURES.md); for the per-change
> engineering logs see [`docs/engineering/`](engineering/).

## Why another fork

```
rikkalaw/rikkalaw                      the original native Android LLM chat client
   └─ ExTV/rikkalaw-agent              adds the agent layer: device tools, workflows,
        │                              Shizuku/Termux shells, sub-agents, Telegram bot…
        └─ wuyhong715/rikkalaw-agent-pure   ★ this repo — the "Pure" hardening pass
```

Upstream's agent layer was built feature-first: the goal was to *add capabilities*, not to
make a long unattended run survive its own output. Six things got in the way:

| Symptom | In upstream |
|---|---|
| Every enabled tool's schema is injected every turn | no on-demand tool loading |
| Compaction only fires on a token threshold | the model can't compress on its own |
| One `logcat` dump can flood the context | tool results were unbounded |
| Sub-agents receive only a bare `task` string | no context hand-off |
| Tokens were counted, but never attributed | no per-purpose ledger, no cost, no cap |
| Headless paths (cron, workflows) auto-approved everything | the approval floor could be bypassed |

Pure does not remove features. It keeps the whole upstream surface and adds a layer that
answers one question: **can this run for hours without blowing up the context or the bill?**

## The rules it holds itself to

These are not aspirations — they are enforced on every change.

1. **Off by default, and unchanged when off.** Every switch this fork adds defaults to off,
   and with the switch off the default path behaves as before. Several paths are literally
   *byte-for-byte* identical when disabled. *(Default path = the upstream all-in-one route.)*
2. **New files over edits to the hot paths.** Change `ChatService.kt` and
   `GenerationLoop.kt` as little as possible, so upstream stays mergeable.
3. **One branch, one PR, CI-gated.** Nothing merges unless `assembleDebug` *and*
   `testDebugUnitTest` are green.
4. **The ledger stores metadata only** — tokens, cost, ids. **Never message content.**
5. **Unknown ≠ zero.** A field the provider did not report stays `null`; it is never counted
   as `0` in statistics.
6. **A budget overrun is a structured envelope, not a silent failure.** The model gets a
   machine-readable reason it can act on.
7. **AGPL-3.0**, inherited from upstream.

## The three execution strengths

The original design question was *"should the parent always run with a thin tool surface?"*
We decided **no** — and rejected a mutually-exclusive mode enum. Instead the behaviour is
built from **orthogonal knobs**, which combine into three common shapes without being
defined by them:

| Shape | Parent tools | Sub-agents | Typical use |
|---|---|---|---|
| **All-in-one** | full | none | one long task, one context |
| **Hybrid** | full | a few, on demand | the parent debugs while helpers fetch |
| **One-parent-many-children** | can be thin | parallel fan-out | "research these five things at once" |

The knobs: parent tool surface · whether to dispatch at all · where children come from
(named experts vs. ad-hoc) · orchestration budget · keep-alive.

## How the work was sequenced

Two phases, one PR at a time, each verified by CI before the next began.

**Phase 1 — the capabilities** (12 cards). Tool-result token limiting · model-initiated
compaction · progressive tool exposure · sub-agent context hand-off · sub-agent tool-surface
freezing · execution-level retry · cold memory · workflow data-flow and secrets · and three
headless-safety fixes. The first card was CI itself: without a build gate, every later card
would have stalled at "does this even compile?".

**Phase 2 — the ledger and the team** (17 cards + an acceptance-fix batch). A metered usage
ledger (capture → storage → cost freezing → export → price table) · collapsing the tool
surface to a single assembly point · per-tool switches · the tool palette · orchestration
budgets and keep-alive · the expert library · the statistics page and orchestration tree ·
and the fixes found by installing the build on a real device.

Every card was cut as *one branch, one PR*, gated by the same CI. The complete log, per card,
is in [`docs/engineering/PHASE2.md`](engineering/PHASE2.md).

## Deliberately not done

- **No mode enum.** Execution strength is knobs, not a radio button.
- **No relaxed recursion guard.** Orchestration stays one level deep, all of it brokered
  through the parent, until a real chained requirement shows up.
- **Media forwarding is scoped.** Images are not forwarded into sub-agents, and the media
  work deliberately left the Responses API, Claude and Google paths untouched.
- **Video generation stays a thin protocol layer.** The retired `videogen` module sketched a
  much wider capability model (last frame, reference image/video/audio, document and web-page
  input, callback URLs, seed/watermark/audio knobs, usage accounting). Those stay
  unimplemented until a real call for them shows up — see
  [VIDEO-GENERATION.md](VIDEO-GENERATION.md).
- **No daily spend cap (yet).** The per-orchestration ceiling shipped; a calendar-day cap
  was deferred.

## Verification

There is **one gate: CI.** `assembleDebug` plus `testDebugUnitTest` — currently
**2,260+ unit tests, 0 failures**. There is no lint job. Device-only behaviour (Compose,
Room, OkHttp, Keystore) is confirmed by installing the CI artifact and exercising it, and
the findings from that pass are kept in
[`docs/engineering/QA-PHASE2.md`](engineering/QA-PHASE2.md).

---

## Chinese description

### Why fork again

Lineage: `rikkalaw/rikkalaw` → `ExTV/rikkalaw-agent` → this warehouse. The upstream agent layer is built with **function first** and does not cover the "output of the long task itself", so there are six stuck points: the tool schema is fully injected in each round/compression can only rely on thresholds/the tool results have no upper limit/the sub-agent only accepts a `task` string/the token is counted but not attributed/the headless path is fully automatically approved.

"Purification" **without deleting functions**: retain all the capabilities of the upstream, only add one layer, and answer one question - can it run for a few hours without blowing up the context or wallet? **

### Seven self-restraints (each one is really implemented on the change of mind)

1. **Off by default, it is equivalent to no change** (several paths are the same byte by byte).
2. Change **Priority to new files**, and less changes to `ChatService.kt` / `GenerationLoop.kt` to ensure sustainable merging.
3. **One branch, one PR**, `assembleDebug` + `testDebugUnitTest` must be all green to combine.
4. The ledger only stores metadata, never message content.
5. **Unknown ≠ 0**: Fields not reported by the provider are recorded as `null` and are not counted as 0.
6. **Over budget reply structured envelope** (machine readable), does not fail silently.
7. AGPL-3.0.

### Three execution strengths

It is not a mutually exclusive mode, but three common forms combined by **orthogonal knobs**:

| form | parent tool surface | sub-agent | Typical scenario |
|---|---|---|---|
| **Almighty** | Fully open | Not sending | One long task, one context |
| **mix** | Fully open | Send as many as needed | The father is debugging, and the assistant goes to pick up materials. |
| **One father, many sons** | Can be narrowed | Parallel fan-out | "Check these five things at the same time" |

Knobs: Parent Tool · Dispatch or Not · Child Source (Expert vs Ad Hoc) · Budgeting · Keep Alive.

### How to arrange work

**Issue = Capabilities** (12 cards): Tool result throttling · Active model compression · Progressive tool exposure · Sub-agent context handover · Tool face freeze · Execution-level retries · Cold memory · Workflow data flow and keys · Three headless security fixes. The first card is the CI itself - without building access control, every subsequent card will be stuck at "I don't know if it can be compiled after the changes."

**Phase 2 = Ledger and Team** (17 cards + acceptance repair batch): Usage ledger (collection→storage→cost freeze→export→price list) · Tool surface assembly and harvesting single point · Tool-by-tool switch · Tool palette · Arrangement budget and keep-alive · Expert library · Statistics page and arrangement tree · As well as repairs discovered after the real machine is installed.

### Deliberately not doing it

No mutually exclusive mode enumeration · No relaxation of the recursion guard (one level of orchestration is maintained, everything is transferred through the parent, pending actual chain requirements) · Pictures do not enter the child agent, and media transformation does not touch Responses/Claude/Google · The daily consumption limit is set later.

### verify

**The only access control is CI**: `assembleDebug` + `testDebugUnitTest` (**2260+ single test all green**, no lint job). The behaviors (Compose / Room / OkHttp / Keystore) that can only be verified by real machines are measured by installing CI products, and the conclusions are recorded in [`docs/engineering/QA-PHASE2.md`](engineering/QA-PHASE2.md).
