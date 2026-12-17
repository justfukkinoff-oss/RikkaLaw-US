package me.rerere.rikkalaw.browser

import java.io.File

/**
 * `file://` Fence: Converging the matter of "which local files can be read" into two pure functions.
 *
 * Background: The skill page and the local packaging page of the skill iframe are both `file://` documents, with WebView turned on.
 * `allowFileAccessFromFileURLs` can load audio/pictures/subpages in the same directory. The price is - as long as the current document is
 * `file://`, one time `location.href = 'file:///data/data/<pkg>/shared_prefs/…'` can make the application private
 * The file is read into WebView and then taken out using `browser_get_text`. There are two places where the release is too wide: skills
 * `window.open` return value (RunJsTool) and WebView navigation callback (BrowserView).
 *
 * Neither function touches the Android API - handwritten parsing instead of `Uri.parse` is to be covered in the bare JVM single test.
 */

/** `file://` The path part of the URL; returns null if it is not file://, or if the authority is not local. */
internal fun fileUrlPath(url: String): String? {
    if (!url.startsWith("file:", ignoreCase = true)) return null
    var rest = url.substring("file:".length)
    if (rest.startsWith("//")) {
        rest = rest.substring(2)
        val slash = rest.indexOf('/')
        // file://host/path - only recognizes the local/empty authority; external host names will not be processed as local paths.
        if (slash < 0) return null
        val authority = rest.substring(0, slash)
        if (authority.isNotEmpty() && !authority.equals("localhost", ignoreCase = true)) return null
        rest = rest.substring(slash)
    }
    val path = rest.substringBefore('?').substringBefore('#')
    return path.ifEmpty { null }
}

/**
 * Whether [path] falls within [roots] (including the root itself).
 *
 * Use canonicalPath to compare prefixes. `../`, `./`, and symbolic links are all decrypted first and then judged, to avoid the "spelling of string prefixes"
 * Old problem with `/skills-evil` impersonating `/skills`.
 */
internal fun isWithinAnyRoot(path: String?, roots: List<File>): Boolean {
    if (path.isNullOrBlank()) return false
    val target = runCatching { File(path).canonicalPath }.getOrNull() ?: return false
    return roots.any { root ->
        val rootCanonical = runCatching { root.canonicalPath }.getOrNull() ?: return@any false
        target == rootCanonical || target.startsWith(rootCanonical + File.separator)
    }
}
