package me.rerere.rikkalaw.data.ai.prompts

/**
 * What the file library asks a vision model when it indexes an image.
 *
 * Deliberately not [DEFAULT_OCR_PROMPT], even though the same model answers both. That one exists
 * to hand a chat model the *text* an image the user just sent contains, and it says so ("Extract
 * all visible text…"). This one is asked once per file, with no conversation around it, to produce
 * something that will later be *found* - so it asks for the words a person would search with, and
 * for the language they would search in.
 *
 * Chinese by default, unlike the prompts this app inherited from upstream: the product is
 * Chinese-first, the index is searched in the language its owner types in, and a description in the
 * wrong language is one the embedding model has to translate before it can match anything. The
 * identifiers, error codes and file names are asked for verbatim regardless, because those are
 * exactly the tokens a search matches exactly.
 */
val DEFAULT_LIBRARY_IMAGE_PROMPT =
    """
    Describe the image in a paragraph so that it can be searched later.

    Make it clear what it is and what's in it, using words a person might type when looking for it:
    - What is it (screenshots, photos, diagrams, flow charts, scans, code, error reporting interface...);
    - What application, website, project or file it belongs to;
    - Important text on the picture: title, error message, function name or class name, variable name, file name, buttons and labels on the interface;
    - The subject, scene or noteworthy object in the picture.

    Be specific and straightforward. Please copy the original text for error codes, function names, class names, file names and other identifiers, do not translate or rewrite them.
    Just output the description itself: no hello, no explanation of what you're doing, no comments or pleasantries.
    """.trimIndent()
