package com.vincitikus.emulationstore.data.util

/** Removes anything secret from text before it is written to the app log. */
object Redact {
    const val Hidden = "<hidden>"

    /** scheme://[user:password@]host/path[?query][#fragment] */
    private val Url = Regex("""\b([a-zA-Z][a-zA-Z0-9+.-]*://)([^\s/?#"'<>]*@)?([^\s?#"'<>]*)(\?[^\s#"'<>]*)?(#[^\s"'<>]*)?""")
    private val Header = Regex("""(?i)\b((?:proxy-)?authorization|(?:set-)?cookie|x-api-key)("?\s*[:=]\s*)[^\r\n]*""")
    private val Scheme = Regex("""(?i)\b(bearer|basic)\s+[A-Za-z0-9._~+/=-]{6,}""")
    private val KeyValue = Regex(
        """(?i)([\w-]*(?:password|passwd|pwd|secret|token|api[_-]?key|pairing[_ -]?code|pair[_-]?code))("?\s*[:=]\s*"?)([^\s"&,;]+)""",
    )

    /**
     * Returns [text] without passwords, tokens, pairing codes or Authorization headers, and with
     * the sign-in part and the query string cut from every address.
     */
    fun redact(text: String): String {
        if (text.isEmpty()) return text
        var out = Url.replace(text) { m -> m.groupValues[1] + m.groupValues[3] }
        out = Header.replace(out) { m -> m.groupValues[1] + m.groupValues[2] + Hidden }
        out = Scheme.replace(out) { m -> m.groupValues[1] + " " + Hidden }
        out = KeyValue.replace(out) { m -> m.groupValues[1] + m.groupValues[2] + Hidden }
        return out
    }
}

/** Shorthand for [Redact.redact]. */
fun redact(text: String): String = Redact.redact(text)
