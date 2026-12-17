# UI/Interaction Optimization Change Description (2026-10-27)

Branch `feat/ui-interaction-polish-rikkalaw`, based on `origin/rikkalaw` @ `d3ef96913`.
The audit question number corresponds to [`UI-AUDIT-2026-10-27.md`](./UI-AUDIT-2026-10-27.md).

## List of changes

| # | document | What has been changed | Why |
|---|---|---|---|
| 1 | `ui/pages/workbench/MissionDetailPage.kt` | The task description in the Hero card is folded into 3 lines by default, and "expand all/collapse" appears when it overflows. | The task description is often a whole paragraph of prompt words, which will squeeze the status, progress, and operation control out of the first screen (P0) |
| 2 | `ui/components/ai/ChatInput.kt` | `loading` When the draft is not empty, an independent "Stop" button is permanently located on the left side of the send key; `ActionIconButton` adds the `size` parameter | It turns out that the send button only changes to "stop" when the "draft is empty", and once you type, you can't stop (P1) |
| 3 | `ui/pages/chat/ChatDrawer.kt` | `DrawerAction` was changed from "circular icon + long press Tooltip" to "circular icon + permanent text label"; `label` parameters were changed from `@Composable () -> Unit` to `String` | The drawer is the only global navigation, the 5 entrances only have icons, and the two gears are indistinguishable (P1) |
| 4 | `ui/pages/workbench/CreateMissionSheet.kt` | The content area is changed to scrollable + "Create" is fixed at the bottom (`Column` + `weight(1f, fill=false)` + `verticalScroll`) | The main operation in the long form was originally at the end of the scroll, and it was harder to find it after the keyboard popped up (P1) |
| 5 | `ui/pages/workbench/WorkbenchComponents.kt` | The task card acceptance progress is added with a 4dp fine progress bar (the color follows the task status color) | Long tasks only have `0/6 Acceptance` numbers and no progress visual (P2) |
| 6 | `app/src/main/res/values/strings.xml`, `values-zh/strings.xml` | Added `mission_detail_description_expand/_collapse`, `chat_drawer_nav_assistant/_more` | New copy; other languages ​​fall back to English defaults |

> The original plan of "enlarging the message operation icon to 48dp" was **withdrawn** after review and testing: the other message size was 49×59dp, which was already up to standard, and the change was just unnecessary padding (Audit #8).

## behavioral compatibility

- Only the layout and copywriting of Compose have been changed, without touching: model calling, task engine (`MissionDetailVM` / `WorkbenchVM`), billing, permissions, database, routing table (`Screen` / `RouteActivity` unchanged).
- All onClick callback signatures are consistent with the original implementation, and the navigation target remains unchanged; the workbench is still a full-screen page + the rocket entrance in the upper right.
- Newly added strings follow the Android resource system; untranslated languages ​​fall back to `values/` (English) by system default.
- The submission logic (`MissionDraft` structure) of `CreateMissionSheet` is kept as it is, except that the button is moved out of the scroll container; the file has about 320 lines of **pure indentation** changes, and `git diff -w` can be used to see the semantic differences (13 lines) during review.

## verify

See [`UI-VERIFY-2026-10-27.md`](./UI-VERIFY-2026-10-27.md): compilation commands, results, uncovered items.

## rollback

```bash
cd /workspace/wt-ui
git checkout -- app/src/main # Discard all source code/resource changes in this round
git clean -f docs/engineering/UI-AUDIT-2026-10-27.md docs/engineering/UI-CHANGES-2026-10-27.md
# Or roll back the entire branch
git checkout d3ef96913 -- .
```

The branch itself can be deleted as a whole: `git worktree remove /workspace/wt-ui` (first confirm that there are no required local changes).
