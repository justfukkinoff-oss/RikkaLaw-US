package me.rerere.rikkalaw.ui.components.message

import me.rerere.ai.ui.UIMessagePart

/**
 * Does this Text part display nothing on the interface?
 *
 * When streaming, TextStart will first insert an empty Text, retry due to network jitter, change the model to continue writing, or the model is before the tool is called.
 * If you spit out "\n", this kind of blank Text will be sandwiched in the middle of the tool step. It renders just an air bubble, and also
 * The continuous tool steps are cut into several groups, with only two or three steps remaining in each group, and the folding head is gone.
 *
 * Only treat it as transparent on the interface and keep it in the data: metadata such as Gemini's thought signature may hang in
 * On empty Text, subsequent requests will bring it back. Text with `rikkalaw.webview` is rendered as a card, not counting white space.
 */
internal fun UIMessagePart.Text.isVisuallyBlank(): Boolean =
    text.isBlank() && metadata?.containsKey("rikkalaw.webview") != true
