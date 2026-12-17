# RikkaLaw reference control improvement: implementation record

Date: 2026-10-31
PR branch: `rikkalaw-reference-audit-hardening`, the baseline is the latest `origin/rikkalaw` at that time.

## Target and Baseline Protection

- The review was initially conducted in the `fix/setting-ssh-save-state` workspace, where `ChatInput.kt` had uncommitted changes to the reasoning control. In order to avoid bringing this change or subsequent commits of this branch into the PR, this PR creates an independent branch from the latest `rikkalaw`; this reasoning change already exists in the PR baseline and is not a difference of this PR.
- This PR only contains `RunResumePolicy.kt`, `RunResumePolicyTest.kt` and two review documents.

## change

1. `app/src/main/java/me/rerere/rikkalaw/data/agentrun/RunResumePolicy.kt`
   - Explicitly return `false` for `runId == null` in `missionOwnsRun()`.
   - Mission recovery must now satisfy: mission claim exists, run id exists, status is ACTIVE, executionState is RUNNING, `mission.lastRunId` is exactly the same as the run id.
   - This is a fail-closed fix: the old logic skipped the ownership comparison when the run id was missing, and although the production coordinator currently passes in `run.id`, the default parameter for the pure policy API is null, violating the mission ownership contract.
2. `app/src/test/java/me/rerere/rikkalaw/data/agentrun/RunResumePolicyTest.kt`
   - Added `a mission run without a run id is never resumed`, asserting `NOT_RESUMABLE` when the run id is missing.
3. `docs/comparison-report.md`
   - A new cross-warehouse gap and implementation comparison report has been added, covering Eta, DeepseekHarness-Android, Codex, Kimi Code, DeepSeek Harness and RikkaLaw, listing path evidence, priorities/risks, suspended items and designs that should not be copied.

## Verification results

- `git diff --check`: Passed, no whitespace error.
- User file review: `ChatInput.kt`'s `git hash-object` is still `75bf92da528e9f68a023252073601dc9480445c8`; its diff is the same as when it was started.
- Workspace targeted test: Execute `./gradlew :app:testDebugUnitTest --tests me.rerere.rikkalaw.data.agentrun.RunResumePolicyTest --console=plain`. **Failed to enter test execution**; Project root `build.gradle.kts:2` requires `com.android.application` 9.3.1 Google, Maven Central, and Gradle Plugin Portal in workspace Gradle all failed to resolve.
- Termux targeted test: The device environment has JDK 21, Gradle 9.8.2, and AGP 9.3.1 has been cached. In order to isolate the user changes of the Termux clone, I tried to apply a patch containing only the two code files in the detached temporary worktree and run the same targeted test. The call lasted for more than 600 seconds, and no test results were returned; the temporary worktree has been cleared, and the uncommitted files of the Termux master clone have not been changed. **The test cannot be considered passed**.
- Android UI actual machine verification: not implemented. This change is pure strategy function logic, and the real machine UI is not enough to replace unit testing.

## Unaddressed risks and pending recommendations

- Because the tests were not completed, the results of Kotlin compilation, JUnit execution, and new assertions are still unverified. The directed tests above should be run after the Android Gradle Plugin can be resolved/Gradle build can be completed; do not publish the change as tested until it passes.
- The production coordinator currently passes in a non-empty id through the run entity; this boundary mainly protects against future callers, data/migration exceptions, or direct policy calls. There is no evidence that null will be passed to mission resume online.
- Checking the complete approval priority and Room/Coordinator/Supervisor cross-layer integration has not been extended; it is listed as a follow-up candidate in the reference report. Because the test failed to run and the scope of this requirement is controlled, it will not be expanded into the second behavior change.
- Codex OS sandbox/shell DSL, Kimi Bash AST dangerous command parsing and DeepSeek Harness unified approval event sourcing all involve multi-backend/cross-layer design and have not been ported.

## Verify command and result summary

```text
PASS  git diff --check
BLOCKED ./gradlew :app:testDebugUnitTest --tests me.rerere.rikkalaw.data.agentrun.RunResumePolicyTest --console=plain
       AGP 9.3.1 cannot be resolved in the workspace environment and the test is not started.
TIMEOUT Running the same targeted test on Termux detached-worktree does not return after 600 seconds.
PASS user ChatInput.kt hash is consistent with the initial value, and the diff remains unchanged.
```
