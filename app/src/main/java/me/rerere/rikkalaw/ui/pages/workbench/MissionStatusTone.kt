package me.rerere.rikkalaw.ui.pages.workbench

import me.rerere.rikkalaw.data.mission.MissionStatus

/**
 * "Visual tone" of task status.
 *
 * Reason for changing this file: The status color was originally tied directly to the container color of Material - ACTIVE uses primaryContainer,
 * BLOCKED uses errorContainer, REVIEW uses tertiaryContainer, DONE uses **secondaryContainer**,
 * ARCHIVED uses surfaceVariant. There are three questions:
 *
 * 1. `secondary` is the "secondary brand color" of gray green/gray purple in many themes, and has no semantic relationship with "completed".
 * When users see green pills and blue "in progress" side by side, they will think that green means success and blue means process.
 * 2. The container color (*Container) is a light color with low saturation. Use it to draw the color bar and progress bar on the left side. Under the light theme, it is almost
 * Can't see clearly how much progress has been made.
 * 3. In the same card, the left color bar, status pills, and progress bar all use the same container color, which is both repetitive and too light.
 *
 * Now split into two layers: status → tone (this file, pure function, single testable); tone → color (`missionStatusPalette`,
 * A place mapped to the theme color). Dark and light colors and dynamic color selection are still determined by `MaterialTheme.colorScheme`.
 * It’s just that each tone has two levels: **solid color** (accent) and **container color** (container).
 */
internal enum class MissionStatusTone {

    /** Advancing - the main color, meaning "alive". */
    PROGRESS,

    /** Stuck, waiting for someone to deal with it - wrong color, the only red allowed to appear on the same screen. */
    ATTENTION,

    /** After running, wait for user acceptance - the third color is obviously different from the main color, but does not alarm. */
    REVIEW,

    /** Completed - neutral to positive, without emphasis, to avoid competing for attention with the main operation. */
    COMPLETE,

    /** ARCHIVE - Weaker than COMPLETE, recedes into the background. */
    MUTED,
}

/**
 * state → tone. Five states correspond to five moods, one-to-one correspondence, and no two states share the same mood.
 * In this way, "Running" and "Pending Acceptance" will never grow into the same color.
 */
internal fun statusTone(status: MissionStatus): MissionStatusTone = when (status) {
    MissionStatus.ACTIVE -> MissionStatusTone.PROGRESS
    MissionStatus.BLOCKED -> MissionStatusTone.ATTENTION
    MissionStatus.REVIEW -> MissionStatusTone.REVIEW
    MissionStatus.DONE -> MissionStatusTone.COMPLETE
    MissionStatus.ARCHIVED -> MissionStatusTone.MUTED
}

/**
 *Acceptance progress ratio, 0f..1f.
 *
 * Returning null means "this task has no acceptance items", and the caller will **not draw the progress bar** based on this - it was previously
 * `checked.size / criteria.size`, once called on an empty list, it is NaN, and the progress bar will be drawn as a line
 
 */
internal object MissionProgress {

    fun fraction(done: Int, total: Int): Float? {
        if (total <= 0) return null
        return (done.toFloat() / total.toFloat()).coerceIn(0f, 1f)
    }
}
