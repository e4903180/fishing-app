package fishapp.core.api

object BackendUrl {
    private val VALID = Regex("""https?://[^\s/?#:@]+(:\d{1,5})?(/[^\s?#]*)?""", RegexOption.IGNORE_CASE)

    /**
     * Cleans up a backend address typed by hand: trims spaces and trailing slashes, and adds
     * `http://` when the scheme is missing ("192.168.1.10:8000"). Null when it cannot be an address.
     */
    fun normalize(typed: String): String? {
        val text = typed.trim()
        val url = (if ("://" in text) text else "http://$text").trimEnd('/')
        return url.takeIf { VALID.matches(it) }
    }
}
