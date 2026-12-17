/**
 * Animation scale - the same set as the Android version `ui/theme/Motion.kt`.
 *
 * There are only three durations, corresponding to three uses:
 * - `enter` (160ms): Content appears. Must be shorter than the perception delay of finger lift.
 * - `emphasis` (240ms): Container deformation (panel expansion, input bar lengthening, drawer sliding in).
 * - `exit` (120ms): Content disappears - faster than appearing, disappearance does not need to be seen clearly.
 *
 * Unify easing to a material-like standard curve (fast out, slow in). Previously I mixed the default ease everywhere with
 * `ease-in-out`, when two curves are superimposed on the same screen, one element has stopped and the other is still floating, which looks like a dropped frame.
 *
 * CSS variables (`--motion-enter`, etc.) are defined in `:root` of `app/app.css`,
 * In this way, Tailwind's arbitrary value writing method `duration-[var(--motion-emphasis)]` can also use the same set of scales.
 */
export const motion = {
  /** The content appears. */
  enter: 160,
  /** Container deformation. */
  emphasis: 240,
  /** The content disappears. */
  exit: 120,
  /** Standard curve: fast start, stable landing point. */
  ease: "cubic-bezier(0.2, 0, 0, 1)",
} as const;

/**
 * CSS variables for use with Tailwind arbitrary values.
 *
 * The reason for using variables instead of literals: animation duration is a cross-component consistency constraint, which will appear when written in the component.
 * "200ms for this panel, 300ms for that panel" and no one counts them.
 */
export const motionVar = {
  enter: "var(--motion-enter)",
  emphasis: "var(--motion-emphasis)",
  exit: "var(--motion-exit)",
  ease: "var(--motion-ease)",
} as const;
