package cz.olda.tasks.widget

/** A share, as the two fields quick-add has: the line to parse and the prose under it. */
data class SharedCapture(val title: String, val note: String)

/**
 * What arrives in the sheet when Olda shares something into this app.
 *
 * A share carries two strings and the rule is which of them is the task. **The text wins**: when
 * Chrome or Gmail share selected text, `EXTRA_SUBJECT` is the page or mail title and `EXTRA_TEXT`
 * is the sentence he picked out, so letting the subject win would name every task after the
 * article and bury his own words in the note. The design's first draft had this backwards and a
 * reviewer caught it.
 *
 * A **bare URL** is the exception, because a task called `https://…` is one he would retype every
 * time: the link goes to the note and the page's title, if the share brought one, becomes the
 * task. A sentence with a link stuck on the end - which is what Chrome sends when a page is
 * shared with a selection - splits at the link, keeping his sentence as the task.
 *
 * Nothing usable is an empty capture rather than a task called "null"; the sheet then opens with
 * the line waiting, exactly as the widget's own tap leaves it.
 */
fun sharedCapture(subject: String?, text: String?): SharedCapture {
    val subjectLine = subject?.trim().orEmpty()
    val shared = text?.trim().orEmpty()
    if (shared.isEmpty()) return SharedCapture(subjectLine, "")

    val link = shared.trailingLink() ?: return SharedCapture(shared, subjectLine)
    val sentence = shared.removeSuffix(link).trim()
    return SharedCapture(if (sentence.isEmpty()) subjectLine else sentence, link)
}

/**
 * The link this text ends with, or null.
 *
 * Deliberately not a regex: a link is recognised by its scheme and by having no whitespace left
 * in it, which is all this needs to decide and is one thing less to get wrong. A link in the
 * *middle* of a sentence is not a trailing link - the words after it are part of what he shared,
 * so the whole thing stays the task's title.
 */
private fun String.trailingLink(): String? {
    val start = maxOf(lastIndexOf("http://"), lastIndexOf("https://"))
    if (start < 0) return null
    val candidate = substring(start)
    return candidate.takeIf { none -> none.none { it.isWhitespace() } }
}
