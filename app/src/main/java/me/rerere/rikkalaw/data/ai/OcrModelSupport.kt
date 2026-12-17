package me.rerere.rikkalaw.data.ai

import me.rerere.ai.provider.Modality
import me.rerere.ai.provider.Model
import me.rerere.ai.registry.ModelRegistry

/**
 * A copy of this model with image input enabled, for OCR and image-description calls.
 *
 * OCR always sends an image, so the provider must serialize `image_url` parts even when the
 * stored model metadata is stale (for example a model added before the registry knew it was
 * vision-capable, or a bare model returned by a discovery endpoint).
 */
fun Model.withImageInput(): Model =
    if (Modality.IMAGE in inputModalities) {
        this
    } else {
        copy(inputModalities = (inputModalities + Modality.IMAGE).distinct())
    }

/**
 * Whether this model can accept an image, falling back to the built-in registry when the stored
 * modalities are only the default `[TEXT]`. An explicit multimodal list or a non-text modality
 * always wins; the fallback only rescues stale text-only metadata for known vision models.
 */
fun Model.acceptsImageInput(): Boolean =
    Modality.IMAGE in inputModalities ||
        (inputModalities.none { it != Modality.TEXT } &&
            Modality.IMAGE in ModelRegistry.MODEL_INPUT_MODALITIES.getData(modelId))
