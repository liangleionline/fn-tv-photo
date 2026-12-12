package com.tvphoto.data

/**
 * Maps full-width characters a Chinese IME readily produces for an address.
 *
 * Typing `10.0.2.2` with a Chinese keyboard can yield ideographic full stops
 * (`。`), and the same applies to full-width digits and colons. Relying on the URL
 * stack's IDN nameprep to fold these back is incidental and hides what the user
 * actually entered, so they are normalised explicitly here.
 */
internal fun foldFullWidth(input: String): String = buildString(input.length) {
    for (ch in input) {
        append(
            when (ch) {
                '\u3002', '\uFF0E', '\uFF61' -> '.'   // 。 ． ｡
                '\uFF1A' -> ':'                        // ：
                '\uFF0F' -> '/'                        // ／
                '\uFF0D', '\u2010', '\u2013' -> '-'    // － ‐ –
                in '\uFF10'..'\uFF19' -> ch - 0xFEE0   // full-width digits
                in '\uFF21'..'\uFF3A' -> ch - 0xFEE0   // full-width uppercase
                in '\uFF41'..'\uFF5A' -> ch - 0xFEE0   // full-width lowercase
                else -> ch
            },
        )
    }
}

/** The fnOS secure web port, used when an address asks for https with no port. */
private const val DEFAULT_HTTPS_PORT = 5667

/** The fnOS cleartext web port, used when an address asks for http with no port. */
private const val DEFAULT_HTTP_PORT = 5666

/**
 * Normalises whatever the user typed into a base URL, without a trailing slash.
 *
 * **Both schemes are supported, and the one the user typed is the one used.** fnOS serves
 * the same API over the secure port (5667 by default) and the cleartext one (5666), and a
 * LAN whose NAS has HTTPS turned off has always been answerable over the second — so an
 * address that says `http://192.168.1.4:8080` is honoured exactly as written rather than
 * being rewritten to https, which used to fail the handshake and read on screen as
 * "cannot connect".
 *
 * An address with **no** scheme still defaults to https on 5667, because that is what the
 * app used to do and what a NAS configured the usual way expects. The one exception is the
 * cleartext default port itself: `192.168.1.4:5666` can only have meant http.
 *
 * A LAN address typed with another port and no scheme (`192.168.1.4:8080`) stays https
 * here; [com.tvphoto.data.SessionRepository] retries it over cleartext when the TLS
 * handshake is the thing that failed, so the common "my NAS runs plain HTTP on 8080" case
 * works without anybody having to know the difference.
 */
fun normalizeBaseUrl(input: String): String {
    val trimmed = foldFullWidth(input).trim()
    if (trimmed.isEmpty()) return ""

    val lower = trimmed.lowercase()
    val typedScheme = when {
        lower.startsWith("https://") -> "https"
        lower.startsWith("http://") -> "http"
        else -> null
    }

    // Strip the scheme before touching trailing slashes: trimming "/" off the end of
    // "https://" would otherwise leave the bare string "https:".
    val rest = trimmed
        .substringAfter("://", trimmed)
        .substringBefore('/')
        .trim()
    if (rest.isBlank()) return ""

    val port = portOf(rest)

    val scheme = typedScheme ?: when {
        // The cleartext default is unambiguous; everything else keeps the old https default.
        port == DEFAULT_HTTP_PORT.toString() -> "http"
        else -> "https"
    }

    val hostWithPort = when {
        port != null -> rest
        scheme == "http" -> "$rest:$DEFAULT_HTTP_PORT"
        else -> "$rest:$DEFAULT_HTTPS_PORT"
    }
    return "$scheme://$hostWithPort"
}

/** The port at the end of `host:port` / `[v6]:port`, or null when none was typed. */
internal fun portOf(rest: String): String? {
    val afterHost = if (rest.startsWith("[")) {
        // IPv6 literal, e.g. [fd00::1]:5667 — only the colon outside the brackets counts.
        rest.substringAfter("]", "").removePrefix(":")
    } else {
        if (!rest.contains(':')) return null
        rest.substringAfterLast(':')
    }
    return afterHost.takeIf { it.isNotBlank() && it.all(Char::isDigit) }
}

/** The scheme of an already-normalised base URL. */
fun schemeOf(baseUrl: String): String =
    baseUrl.substringBefore("://", "").ifBlank { "https" }

/** The `host:port` form shown in the UI, without a scheme. */
fun displayHost(baseUrl: String): String =
    baseUrl.substringAfter("://", baseUrl).trimEnd('/')

/**
 * Whether [baseUrl] points at a machine on this network rather than on the internet.
 *
 * Only used to decide whether a failed TLS handshake is worth retrying over cleartext:
 * downgrading a public address behind the user's back is not something this app should
 * ever do, while a NAS on the LAN is a box the user can see and touch.
 */
fun isLocalAddress(baseUrl: String): Boolean {
    val host = displayHost(baseUrl).substringBefore(':').trim().lowercase()
        .removePrefix("[").removeSuffix("]")
    if (host.isEmpty()) return false
    if (host == "localhost" || host == "::1" || host.endsWith(".local")) return true
    if (!host.matches(Regex("^\\d{1,3}(\\.\\d{1,3}){3}$"))) return false
    val parts = host.split('.').mapNotNull { it.toIntOrNull() }
    if (parts.size != 4 || parts.any { it !in 0..255 }) return false
    val a = parts[0]
    val b = parts[1]
    return a == 10 ||
        a == 127 ||
        (a == 192 && b == 168) ||
        (a == 172 && b in 16..31) ||
        (a == 169 && b == 254)
}

/**
 * The same address over cleartext, or null when it is already cleartext.
 *
 * 5666 and 5667 are the pair fnOS itself uses, so an https address on either default maps
 * to the cleartext port; any other port is assumed to be the same service on the same
 * number, which is what a NAS listening on one custom port does.
 */
fun cleartextVariantOf(baseUrl: String): String? {
    if (!baseUrl.startsWith("https://")) return null
    val rest = baseUrl.removePrefix("https://")
    val port = portOf(rest)
    val host = if (port != null) rest.substringBeforeLast(':') else rest
    val cleartextPort = when (port) {
        null, DEFAULT_HTTP_PORT.toString(), DEFAULT_HTTPS_PORT.toString() -> DEFAULT_HTTP_PORT
        else -> port
    }
    return "http://$host:$cleartextPort"
}