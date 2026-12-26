package com.easeaudio.util

import java.net.URI
import java.net.URLEncoder

object StationLogoResolver {

    private val DOMAIN_REGEX = Regex(
        """\b([a-zA-Z0-9-]+\.(?:com|fm|org|net|fr|de|it|uk|es|nl|ca|be|ch|at|io|tv|radio))\b""",
        RegexOption.IGNORE_CASE
    )

    fun getGoogleFaviconUrl(urlOrDomain: String, size: Int = 128): String {
        val cleanUrl = when {
            urlOrDomain.startsWith("http://") || urlOrDomain.startsWith("https://") -> urlOrDomain
            else -> "https://$urlOrDomain"
        }
        val encoded = try {
            URLEncoder.encode(cleanUrl, "UTF-8")
        } catch (e: Exception) {
            cleanUrl
        }
        return "https://t1.gstatic.com/faviconV2?client=SOCIAL&type=FAVICON&fallback_opts=TYPE,SIZE,URL&url=$encoded&size=$size"
    }

    fun resolveStationLogo(
        name: String,
        favicon: String,
        homepage: String = "",
        tags: String = ""
    ): String {
        val cleanFavicon = favicon.trim()
        val cleanHomepage = homepage.trim()

        // 1. If favicon is provided and valid (not an .ico)
        if (cleanFavicon.startsWith("http://") || cleanFavicon.startsWith("https://")) {
            val isIco = cleanFavicon.contains(".ico", ignoreCase = true)
            if (!isIco) {
                return cleanFavicon
            }
            // If it's an .ico, resolve via Google Favicon CDN
            if (cleanHomepage.startsWith("http://") || cleanHomepage.startsWith("https://")) {
                return getGoogleFaviconUrl(cleanHomepage)
            }
            val domainFromFavicon = extractDomain(cleanFavicon)
            if (domainFromFavicon.isNotBlank()) {
                return getGoogleFaviconUrl(domainFromFavicon)
            }
        }

        // 2. Favicon is blank or invalid, but homepage is available
        if (cleanHomepage.startsWith("http://") || cleanHomepage.startsWith("https://")) {
            return getGoogleFaviconUrl(cleanHomepage)
        }

        // 3. Try to find a domain in the station name
        val domainInName = extractDomainFromStationName(name)
        if (domainInName != null) {
            return getGoogleFaviconUrl(domainInName)
        }

        // 4. Fallback to empty so StationMonogramAvatar renders custom monogram avatar
        return ""
    }

    private fun extractDomain(url: String): String {
        return try {
            val uri = URI(url)
            val host = uri.host ?: ""
            if (host.isNotBlank()) "${uri.scheme ?: "https"}://$host" else ""
        } catch (e: Exception) {
            ""
        }
    }

    private fun extractDomainFromStationName(name: String): String? {
        val match = DOMAIN_REGEX.find(name)
        return match?.value
    }
}
