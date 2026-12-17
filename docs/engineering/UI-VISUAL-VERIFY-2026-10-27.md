# Visual optimization verification report (2026-10-27)

Branch `feat/ui-visual-polish-rikkalaw` @ is based on `357ee5c78`, working tree `/workspace/wt-ui-visual`.

---

## 1. Conclusion first

| Hierarchy | state | illustrate |
|---|---|---|
| Grammar (parsing level) | ✅ Pass | `kcheck` for 8 files, **no** `syntax error` / `expecting` class errors (only classpath noise left, see §3.1) |
| Import resolvability | ✅ Pass | `check_symbol_imports.py`: no `me.rerere.rikkalaw.*` unresolved imports (only external library `me.rerere.hugeicons` noise left, see §3.2) |
| Brackets/Structural Balance | ✅ Pass | The brace difference of 7 files is 0; `MissionDetailPage.kt` paren +2 is consistent with the original version of **HEAD** (caused by the brackets in the string), not introduced in this round |
| New logic unit test | ✅ Passed (natively executable) | `MissionStatusTone` + `MissionProgress` Use stub enum to compile and run through all assertions (§3.4) |
| **Tokens file is really compiled** | ✅ **Passed (real Compose compiler + real Material3 jar)** | `UiVisual.kt` uses `kotlin-compiler-embeddable` + `kotlin-compose-compiler-plugin` + compose/material3 jar in gradle cache to compile 4 classes without type errors (§3.6) |
| Gradle compilation / `testRikkaLawDebugUnitTest` | ❌ Not executable on this machine | aarch64 rootfs + x86-64 `aapt2`/`aidl`, and the `material3/material-color-utilities` submodule is not initialized as locally required (§2) |
| Remote CI compilation | ✅ **Passed** | Actions `build` of PR #436: `assembleRikkaLawRelease` succeeds, producing `apk-rikkalaw` (194.7MB); `testRikkaLawReleaseUnitTest` is all green, **`MissionStatusToneTest` 6 cases 0 failed 0 skipped** (§7) |
| Real machine vision returns | ⏸ The user clearly stated that it is not required | User 2026-10-27 19:5x replied "No need to compare with the real machine"; therefore, this round of delivery does not include before and after screenshots of the real machine (§5.2) |

**So the strongest evidence for this round is CI: the entire package `assembleRikkaLawRelease` + `testRikkaLawReleaseUnitTest` actually runs on the x86-64 runner of GitHub Actions (PR #436). The only thing not done is visual regression of the actual machine - which the user clearly stated is not required. **

---

## 2. Native environment hard limits (inherited and reviewed M100)

```
$ uname -m
aarch64
$ file /opt/android-sdk/build-tools/*/aapt2
ELF 64-bit LSB pie executable, x86-64     # cannot execute: Exec format error
$ git submodule status
-4fbc76d… llama-cpp/native/llama.cpp # Not initialized
-6fd88eb… material3/material-color-utilities # Not initialized → :material3 reports Unresolved 'dynamiccolor'
```

The conclusion remains unchanged: `:app`'s `compileRikkaLawDebugKotlin` needs `processResources` (aapt2, x86-64) and R to generate it. This machine does not have qemu and cannot run. Errors of any kind can only be exposed by CI.

---

## 3. actual inspection performed

### 3.1 Parsing-level grammar checking

```
$ /workspace/bin/kcheck UiVisual.kt MissionStatusTone.kt WorkbenchComponents.kt \
      WorkbenchContent.kt MissionDetailPage.kt ChatDrawer.kt ChatPage.kt MissionStatusToneTest.kt
(Output more than 30 lines of error, all of which are "associated noise without classpath")
real 0m12.5s
```

Classify item by item (**none of them are grammatical errors**):

| Output form | Number of items | determination |
|---|---|---|
| `this declaration needs opt-in … ExperimentalStdlibApi` | 13 | Noise: Misjudgment of symbols such as `Dp`/`Color` after `androidx.compose.*` parsing failure |
| `no parameter with name 'maxWidth' / 'minWidth' / 'alpha' / 'assistants' …` | 9 | Noise: The type with the same name is not resolved and the compiler degenerates into other overloads |
| `'when' expression must be exhaustive` | 4 | Noise: Unresolved enum/type by `when` (`MissionStatus`, `MissionStatusTone` not visible without classpath). **The new `when` has listed all 5 enumeration values**, see §3.4 Actual compilation verification |
| `'operator' modifier is required` | 2 | noise |
| `annotation argument must be a compile-time constant` | 1 | Noise (`@OptIn` parameter not resolved) |
| `syntax error` / `expecting '…'` | **0** | ← What we really want to confirm this round |

> Lessons learned from M100: the checker must be `grep -iE "syntax error|expecting '"` (case-insensitive + compatible with `syntax error:` prefix), and reverse-verify sensitivity with known bad samples, otherwise 0 hits does not mean there is a problem.

### 3.2 Import resolvability

```
$ python3 /workspace/bin/check_symbol_imports.py . <8 files>
(Line 46, all me.rerere.hugeicons / me.rerere.hugeicons.stroke.* → package not found)
```

`hugeicons` is an external dependency (not in this repository) and is expected noise.
The 5 new imports in this round all hit the declaration in the warehouse, **None** `package not found`:

| New import | Statement Office | result |
|---|---|---|
| `me.rerere.rikkalaw.ui.theme.GroupCard` | `ui/theme/UiVisual.kt` | ✅ |
| `me.rerere.rikkalaw.ui.theme.SectionHeader` | Same as above | ✅ |
| `me.rerere.rikkalaw.ui.theme.Spacing` | Same as above | ✅ |
| `me.rerere.rikkalaw.ui.theme.Hairline` / `Radius` | Same as above | ✅ |
| `me.rerere.rikkalaw.Screen` | `RouteActivity.kt`(`sealed interface Screen`) | ✅ |

### 3.3 Structural balance

```
UiVisual.kt              brace +0  paren +0
MissionStatusTone.kt     brace +0  paren +0
WorkbenchComponents.kt   brace +0  paren +0
WorkbenchContent.kt      brace +0  paren +0
MissionDetailPage.kt brace +0 paren +2 ← exactly the same as git show HEAD:<file> (the original version is +2)
ChatDrawer.kt            brace +0  paren +0
ChatPage.kt              brace +0  paren +0
```

### 3.4 Added real compilation + execution of pure logic

`MissionStatusTone.kt` and `MissionProgress` do not depend on Compose, so they can **really compile and run**:

```bash
$ mkdir /tmp/vt && cd /tmp/vt
$ cat > Stub.kt <<'EOF'
package stub
enum class MissionStatus(val isTerminal: Boolean) { ACTIVE(false), BLOCKED(false), REVIEW(false), DONE(true), ARCHIVED(true) }
EOF
# Point the package and import of MissionStatusTone.kt to the stub and compile
$ kotlinc Stub.kt Tone.kt Main.kt -include-runtime -d vt.jar
$ java -jar vt.jar
ALL PURE-LOGIC CHECKS PASSED
```

Covered assertions (one-to-one correspondence with `MissionStatusToneTest`):

1. 5 states → 5 moods, `toSet().size == 5` (no reuse);
2. Each state falls on the tone of the document's declaration;
3. `ATTENTION` only corresponds to `BLOCKED`;
4. The tone of `ACTIVE` is different from `REVIEW` (running ≠ pending acceptance);
5. `fraction(0,0) == null`, `fraction(3,-1) == null`; 
6. `fraction` is at 0/6→0, 3/6→0.5, 9/6→1 (clamp), -2/6→0.

> This item is **true compilation + true execution**, but it only covers pure functions that do not depend on Compose. It cannot be inferred that Compose-side code can be compiled.

### 3.5 Visual specification self-examination (diff level)

```
$ git diff | grep -E "^\+" | grep -E "Color\(0x|Color\.(White|Black|…)|\.sp\b|fontSize"
+                                fontSize = 11.sp,
+                                lineHeight = 12.sp,
```

- Added **0** new hardcoded colors; the only new sp was to fix `8.sp → 11.sp` (intentional).
- All new spacings should be `Spacing`; new rounded corners should be all `Radius` (`chip`/`card`).
- No user-visible strings have been added; English resources such as `values-en` have not been changed.

### 3.6 The tokens file is truly compiled (the only “true compiled” Compose code in this round)

Background: `kotlinc` (standalone distribution) cannot compile `@Composable` functions - without the compose plugin, composable with default parameters will throw `ERROR_EXPR 'Default Stub'` in the codegen stage. The solution is to use **embeddable compiler + compose compiler plug-in** instead, and the classpath directly uses the downloaded androidx jar in the gradle cache:

```bash
KC=…/kotlin-compiler-embeddable-2.4.10.jar
PLUGIN=…/kotlin-compose-compiler-plugin-embeddable-2.4.10.jar
SNT=…/kotlin-stdlib-2.4.10.jar ; REFLECT=…/kotlin-reflect-2.4.10.jar
CO=…/kotlinx-coroutines-core-jvm-1.8.0.jar ; AN=…/annotations-23.0.0.jar
CP=$(find ~/.gradle/caches/9.5.0/transforms -name classes.jar | tr '\n' ':')

java -cp "$KC:$SNT:$REFLECT:$CO:$AN" \
  org.jetbrains.kotlin.cli.jvm.K2JVMCompiler \
  -no-stdlib -no-reflect -cp "$CP:$SNT:$AN" \
  -Xplugin="$PLUGIN" -jvm-target 17 -nowarn \
  -d /tmp/uivisual-out app/src/main/java/me/rerere/rikkalaw/ui/theme/UiVisual.kt
# → No output, generate 4 .class
```

This verification covers the most uncertain APIs in this round:

- `Surface(onClick = …)` pointable overload with `border` (`javap` review signature `Surface-o_FOJdg(…BorderStroke…)` exists);
- `colorScheme.surfaceContainerLow` / `outlineVariant` slot exists;
- `Modifier.weight(1f, fill = false)`, `heightIn(min = …)`, `RoundedCornerShape(Dp)`; 
- Forward of `ColumnScope` content lambda (two branches of `GroupCard`).

**Note the boundaries**: Only one file `UiVisual.kt` was compiled this time. `WorkbenchComponents.kt` / `MissionDetailPage.kt` relies on the generated `R` class and the entire module, and still can only rely on CI.

---

## 4. Residual issues (known, not resolved in this round)

| ID | question | reason | suggestion |
|---|---|---|---|
| R1 | No before and after comparison pictures of actual machine | Device lock screen + notification bar expansion; `take_screenshot` → `tool_not_authorized`; new packages need to overwrite the installation authorization | Install the debug package after authorization, or manually install it from the CI product; this round will be replaced by dp/sp source code evidence |
| R2 | No Gradle compilation conclusion | aarch64 cannot execute x86-64 SDK toolchain | Must rely on CI (`assembleRikkaLawRelease` + single test), see §5 |
| ~~R3~~ | ~~"Binding Dialogue" clickable area < 48dp~~ | **Revised this round**: Add `heightIn(min = 48.dp)`; the price is that the height of the Hero card is increased by about 28dp (original row height ≈20dp), in exchange for a link that is truly clickable. | If above-the-fold space continues to be tight, you can go back to 40dp and accept slightly less than the guideline |
| R4 | `StatCell` does not add `Role.Button` semantics | Avoid introducing semantic import for one-cell statistics; `clickable` already provides Click action | If accessibility review is required, please add `.semantics { role = Role.Button }` |
| R5 | The "running" dot inside `MissionCard` + the color bar on the left + the three places of the pill have the same semantics | The three colors have the same origin (`primary`), which is not a conflict, but is indeed redundant. | If you want to simplify it later, you can remove the dots and leave only the text. |
| R6 | `Surface` / `RoundedCornerShape` / `clickable` etc. import may become unused in `WorkbenchContent.kt` | After deleting the Hero card, some imports lose their references (Kotlin only warns and does not report errors) | If CI is opened `allWarningsAsErrors` needs to be cleared, it has not been opened this round. |

---

## 5. Two steps to do but require authorization

### 5.1 Remote CI (compile + unit test) - ✅ Completed

```bash
# Within /workspace/wt-ui-visual
git add -A
git commit -m "feat(ui): set of visual optimizations (visual primitives/workbench summary/task detail level/top bar font size)"
git push -u origin feat/ui-visual-polish-rikkalaw
gh pr create --base rikkalaw --title "feat(ui): complete set of visual optimization" --body-file /tmp/pr-body.md
```
- Impact: Push a **new feature branch** to `wuyhong715/rikkalaw-agent-pure` + open a PR (no merging, no changes to `rikkalaw`).
- Rollback: `git push origin --delete feat/ui-visual-polish-rikkalaw` + close PR; `rikkalaw` branch is not affected.
- Expected output: Actions `build` actually run `assembleRikkaLawRelease` + `testRikkaLawDebugUnitTest` on x86-64 runner, and `MissionStatusToneTest` actually run again.

### 5.2 Real machine visual return - users clearly do not need it (2026-10-27 19:52 "No need for real machine comparison")

- Method A: Manual installation of CI product `app-rikkalaw-release.apk` (**overwrite** the current `com.rikkalaw.agent` 0.8.0, user data is retained in the app private directory, but version rollback is troublesome).
- Method B: Only install within the authorized period, take a screenshot and then install the old package (requires the old package apk).
- **Not** did any of that this round.

---

## 6. Document list

New:

- `app/src/main/java/me/rerere/rikkalaw/ui/theme/UiVisual.kt` (visual tokens + `GroupCard` + `SectionHeader`)
- `app/src/main/java/me/rerere/rikkalaw/ui/pages/workbench/MissionStatusTone.kt` (state mood + `MissionProgress`, pure logic)
- `app/src/test/java/me/rerere/rikkalaw/ui/pages/workbench/MissionStatusToneTest.kt` (6 use cases)
- `docs/engineering/UI-VISUAL-2026-10-27.md`, `docs/engineering/UI-VISUAL-VERIFY-2026-10-27.md`

Revise:

- `ui/pages/workbench/WorkbenchContent.kt` (Hero → `StatStrip`, group title → `SectionHeader`, spacing is token)
- `ui/pages/workbench/WorkbenchComponents.kt` (status mood mapping, `MissionCard` surface and progress color, new `StatStrip`)
- `ui/pages/workbench/MissionDetailPage.kt` (Hero inline acceptance progress, binding dialogue clickable, unified card `GroupCard`, two places `SectionHeader`)
- `ui/pages/chat/ChatPage.kt` (top column subtitle 8sp → 11sp)
- `ui/pages/chat/ChatDrawer.kt` (Add a hairline separation line between the assistant card and the bottom entrance)


---

## 7. CI actual results (PR #436, run 40498880974 / 40498858611)

```
$ curl .../commits/17438fab7…/check-runs
assemble rikkalaw + unit tests   completed  success   (run 40498880974, job 122171226356)
assemble rikkalaw + unit tests   completed  success   (run 40498858611, job 122171151303)

$ curl .../actions/runs/40498880974/artifacts
apk-rikkalaw             194,688,783 B
unit-test-report-rikkalaw    642,097 B
room-schemas-rikkalaw         95,456 B
```

Check the new use cases in this round in the single test report (grep after downloading the artifact):

```
Test results - me.rerere.rikkalaw.ui.pages.workbench.MissionStatusToneTest
  summary: 6 tests, 0 failures, 0 skipped, 0.004s, 100% successful
  blocked is the only attention tone           1 0 0 0s 100%
  each status keeps its documented tone        1 0 0 …
```

That is to say:

- The Compose code of `WorkbenchComponents.kt` / `WorkbenchContent.kt` / `MissionDetailPage.kt` / `ChatPage.kt` / `ChatDrawer.kt` **really compiles and passes** (including `GroupCard`'s `Surface(onClick, border)`, `StatStrip`'s lambda branch, and `Screen.Chat` navigation parameters);
- `MissionStatusToneTest` has been run in the real test task (`testRikkaLawReleaseUnitTest`), it is not "written but not run";
- The entire release APK can be produced, indicating that the resources/Manifest/dependency graph have not been damaged by this round of changes.
