package me.rerere.rikkalaw.ui.pages.chat

/**
 * Pure logic state machine that "automatically follows to the bottom during streaming output".
 *
 * Why can't we judge "is it close to the bottom": Compose's dragging and inertial sliding are two independent scrolling sessions
 * (Use `coroutineScope.launch` in `onDragStopped` to start fling), between when the finger is lifted and when fling starts
 * There is a gap of one frame `isScrollInProgress == false`. When sliding quickly, the drag distance is very short, and the frame list is still there.
 * Near the bottom ⇒ The "near the bottom" criterion passes as usual, so `requestScrollToItem` is triggered; and
 * `requestScrollToItem` will internally `scroll {}` (same priority as fling) cancel the ongoing scroll ⇒
 * **Not only drags the list back to the bottom, but also cuts off the entire inertial sliding on the spot**. What the user sees is "quickly sliding back to the bottom".
 *
 * So the criterion must be "we are following and the user has not taken over the scrolling": once the scrolling is observed
 * (drag/fling/program scroll) will pause following and will only resume when the list actually stops at the end.
 */
internal data class AutoFollowSample(
    /** Driving scrolling: dragging, coasting, `scrollToItem`, volume keys to turn pages, input method push-up all count. */
    val scrolling: Boolean,
    /** Is there any content below the list (`LazyListState.canScrollForward`). */
    val canScrollForward: Boolean,
    /** Number of list items: Used to exclude false `canScrollForward` that are always false when "have not been measured yet". */
    val itemCount: Int,
    /** Whether streaming replies are being generated. */
    val loading: Boolean,
)

internal enum class AutoFollowAction {
    /** Do nothing. */
    NONE,

    /** Pause to follow: The user takes over the scrolling. */
    PAUSE,

    /** Resume following: The list really comes back to the end. */
    RESUME,

    /** Keep following along: new content coming at the end. */
    FOLLOW,
}

internal fun autoFollowAction(sample: AutoFollowSample, following: Boolean): AutoFollowAction = when {
    // 1) Pause following as soon as any scroll starts. Must be sorted before at-bottom: the list is still at the bottom when the user first starts.
    sample.scrolling -> AutoFollowAction.PAUSE
    // 2) Only resume following when it truly stops at the end (and has been measured).
    !sample.canScrollForward && sample.itemCount > 0 -> AutoFollowAction.RESUME
    // 3) I was already following, but new content came at the bottom (streaming increment, new message, error card...) ⇒ Continue to follow.
    following && sample.loading -> AutoFollowAction.FOLLOW
    else -> AutoFollowAction.NONE
}
