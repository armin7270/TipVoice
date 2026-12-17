package ir.tipstopnetwork.tipvoice.network

import java.net.URI

/**
 * Enforces transport security rules from SPEC.md:
 * - https:// is allowed for any valid host.
 * - Plain http:// is allowed ONLY for private targets:
 *   localhost, 127.0.0.0/8, ::1, RFC1918 (10.0.0.0/8, 172.16.0.0/12, 192.168.0.0/16),
 *   Tailscale CGNAT (100.64.0.0/10), *.ts.net, and *.local.
 * - Any other host using http:// is refused with a clear message requiring HTTPS.
 */
object UrlPolicy {

    fun validateUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim().trimEnd('/')
        require(trimmed.isNotEmpty()) { "Server URL is empty." }

        val uri = try {
            URI(trimmed)
        } catch (e: Exception) {
            throw IllegalArgumentException("Invalid server URL: ${e.message ?: trimmed}")
        }

        val scheme = uri.scheme?.lowercase()
            ?: throw IllegalArgumentException("Server URL must start with http:// or https://")

        require(scheme == "http" || scheme == "https") {
            "Server URL must start with http:// or https://"
        }

        val host = uri.host?.trim()?.lowercase()
        require(!host.isNullOrEmpty()) { "Server URL must include a valid host." }

        if (scheme == "http" && !isPrivateHttpHost(host)) {
            throw IllegalArgumentException(
                "HTTPS is required for '$host'. Plain HTTP is only allowed for localhost, " +
                    "private LAN ranges, Tailscale (100.64.0.0/10, *.ts.net), or *.local."
            )
        }

        return trimmed
    }

    fun isPrivateHttpHost(rawHost: String): Boolean {
        val host = rawHost.trim().lowercase().removePrefix("[").removeSuffix("]")
        if (host.isEmpty()) return false

        if (host == "localhost" || host == "::1") return true

        if (host.endsWith(".ts.net") && host.length > ".ts.net".length) return true
        if (host.endsWith(".local") && host.length > ".local".length) return true

        val octets = parseIpv4(host) ?: return false
        val a = octets[0]
        val b = octets[1]

        return when {
            a == 127 -> true                          // 127.0.0.0/8 (loopback)
            a == 10 -> true                           // 10.0.0.0/8 (RFC1918)
            a == 172 && b in 16..31 -> true           // 172.16.0.0/12 (RFC1918)
            a == 192 && b == 168 -> true              // 192.168.0.0/16 (RFC1918)
            a == 100 && b in 64..127 -> true          // 100.64.0.0/10 (Tailscale CGNAT)
            else -> false
        }
    }

    private fun parseIpv4(host: String): IntArray? {
        val parts = host.split('.')
        if (parts.size != 4) return null
        val result = IntArray(4)
        for (i in 0 until 4) {
            val part = parts[i]
            if (part.isEmpty() || part.length > 3 || !part.all { it.isDigit() }) return null
            val num = part.toIntOrNull() ?: return null
            if (num !in 0..255) return null
            result[i] = num
        }
        return result
    }
}
