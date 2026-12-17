package me.rerere.rikkalaw.ui.pages.chat

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Automatically follow the judgment table at the bottom. Pure logic, CI and local tooling can run.
 *
 * The key point is `a quick flick is never dragged back to the bottom`: it locks in the core of this restoration——
 * The frame when dragging ends and coasting has not yet started (the list is still close to the bottom, but the user has taken over scrolling) must do nothing.
 */
class ChatAutoFollowTest {

    private fun sample(
        scrolling: Boolean = false,
        canScrollForward: Boolean = false,
        itemCount: Int = 10,
        loading: Boolean = true,
    ) = AutoFollowSample(
        scrolling = scrolling,
        canScrollForward = canScrollForward,
        itemCount = itemCount,
        loading = loading,
    )

    @Test
    fun `streaming at the bottom keeps following`() {
        // New content at the end: scrollable margin reappears below, and we're following ⇒ Keep following
        assertEquals(
            AutoFollowAction.FOLLOW,
            autoFollowAction(sample(canScrollForward = true), following = true),
        )
    }

    @Test
    fun `the first touch pauses the follow even though the list is still at the bottom`() {
        // The moment the user first gets started, the list is still at the bottom, but scrolling has already started ⇒ It must be paused first
        assertEquals(
            AutoFollowAction.PAUSE,
            autoFollowAction(sample(scrolling = true), following = true),
        )
    }

    @Test
    fun `a quick flick is never dragged back to the bottom`() {
        // The frame when dragging ends and fling has not yet started: there is no scrolling anymore, and the field of view is only a little bit away from the bottom
        //(The drag distance is very short when swiping quickly). The old implementation uses "close to the bottom" as the criterion, and this frame will FOLLOW——
        // requestScrollToItem then drags the list back to the bottom and cancels the fling with the same priority.
        val gapFrame = sample(scrolling = false, canScrollForward = true)
        assertEquals(AutoFollowAction.NONE, autoFollowAction(gapFrame, following = false))
    }

    @Test
    fun `the frame between drag and fling is only unsafe if the drag was never observed`() {
        // The reason why the previous frame is safe is that the drag itself must be observed (a real finger slide must cross at least one
        // Snapshot apply), PAUSE has first set following to false. If the entire drag falls in the same frame——
        // It takes <16ms to complete "press → touch slop → lift". Real gestures are impossible. A11y injected
        // swipe also has a lower limit of 50ms - this sample is indistinguishable from "new content at the bottom" in terms of information, so we can only continue to follow conservatively.
        // This is a known boundary, not a regression.
        assertEquals(
            AutoFollowAction.FOLLOW,
            autoFollowAction(sample(scrolling = false, canScrollForward = true), following = true),
        )
    }

    @Test
    fun `scrolling away and stopping does not re-follow`() {
        // After pausing: fling is in progress → PAUSE; fling stops halfway → NONE
        assertEquals(
            AutoFollowAction.PAUSE,
            autoFollowAction(sample(scrolling = true, canScrollForward = true), following = false),
        )
        assertEquals(
            AutoFollowAction.NONE,
            autoFollowAction(sample(canScrollForward = true), following = false),
        )
    }

    @Test
    fun `returning to the bottom resumes the follow`() {
        assertEquals(
            AutoFollowAction.RESUME,
            autoFollowAction(sample(canScrollForward = false), following = false),
        )
        // The next frame increment after recovery follows as usual
        assertEquals(
            AutoFollowAction.FOLLOW,
            autoFollowAction(sample(canScrollForward = true), following = true),
        )
    }

    @Test
    fun `an unmeasured list is not a bottom`() {
        // canScrollForward is always false before the first measurement and cannot be regarded as "the bottom is reached"
        assertEquals(
            AutoFollowAction.NONE,
            autoFollowAction(sample(canScrollForward = false, itemCount = 0), following = false),
        )
    }

    @Test
    fun `nothing happens once the reply is done`() {
        // After the generation is completed, there will be no more actions even if there is content below.
        assertEquals(
            AutoFollowAction.NONE,
            autoFollowAction(sample(canScrollForward = true, loading = false), following = true),
        )
    }

    @Test
    fun `a settled conversation at the bottom resumes without scrolling`() {
        // Idle and stopped at bottom: just resume following state, no scrolling required
        assertEquals(
            AutoFollowAction.RESUME,
            autoFollowAction(sample(canScrollForward = false, loading = false), following = false),
        )
    }
}
