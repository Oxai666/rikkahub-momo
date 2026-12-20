package me.rerere.rikkahub.data.ai.net

import okhttp3.Dns
import okhttp3.OkHttpClient
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/**
 * True when this address must never be a tool-driven HTTP target: loopback, link-local,
 * site-local (RFC1918), any-local, multicast, CGNAT (100.64.0.0/10), or IPv6 unique-local
 * (fc00::/7).
 *
 * 169.254.169.254, the cloud metadata address, falls out of the link-local check.
 */
internal fun InetAddress.isBlockedTarget(): Boolean {
    if (isLoopbackAddress || isAnyLocalAddress || isLinkLocalAddress ||
        isSiteLocalAddress || isMulticastAddress
    ) {
        return true
    }
    val bytes = address
    if (this is Inet4Address) return isBlockedIpv4(bytes)
    if (this is Inet6Address) {
        // fc00::/7 (unique-local) is not covered by isSiteLocalAddress, which only matches
        // the deprecated fec0::/10 for Inet6Address.
        val first = bytes[0].toInt() and 0xFF
        if (first and 0xFE == 0xFC) return true
        // ::ffff:a.b.c.d (IPv4-mapped) and ::a.b.c.d (IPv4-compatible) embed an IPv4
        // address in the low 32 bits; Java's Inet6Address.isLoopbackAddress() only sees ::1,
        // so ::ffff:127.0.0.1 / ::ffff:169.254.169.254 would otherwise slip through.
        if (isIpv4Mapped(bytes) || isIpv4Compatible(bytes)) {
            return embeddedIpv4IsBlocked(bytes)
        }
        // 64:ff9b:1::/48 (local-use NAT64): block the whole prefix.
        if (isNat64LocalUse(bytes)) return true
        // 64:ff9b::/96 (well-known NAT64): block if the embedded IPv4 target is blocked.
        if (isNat64WellKnown(bytes)) {
            return embeddedIpv4IsBlocked(bytes)
        }
    }
    return false
}

private fun isBlockedIpv4(b: ByteArray): Boolean {
    val first = b[0].toInt() and 0xFF
    val second = b[1].toInt() and 0xFF
    val third = b[2].toInt() and 0xFF
    // 100.64.0.0/10 CGNAT is not covered by isSiteLocalAddress.
    if (first == 100 && second in 64..127) return true
    // 192.0.0.0/24 (IETF protocol assignments) and 198.18.0.0/15 (benchmarking)
    if (first == 192 && second == 0 && third == 0) return true
    if (first == 198 && second in 18..19) return true
    return false
}

private fun isIpv4Mapped(b: ByteArray): Boolean {
    for (i in 0..9) if (b[i].toInt() != 0) return false
    return (b[10].toInt() and 0xFF) == 0xFF && (b[11].toInt() and 0xFF) == 0xFF
}

private fun isIpv4Compatible(b: ByteArray): Boolean {
    for (i in 0..11) if (b[i].toInt() != 0) return false
    return true
}

private fun isNat64Base(b: ByteArray): Boolean {
    val b0 = b[0].toInt() and 0xFF
    val b1 = b[1].toInt() and 0xFF
    val b2 = b[2].toInt() and 0xFF
    val b3 = b[3].toInt() and 0xFF
    return b0 == 0x00 && b1 == 0x64 && b2 == 0xFF && b3 == 0x9B
}

private fun isNat64LocalUse(b: ByteArray): Boolean =
    isNat64Base(b) && b[4].toInt() == 0x00 && b[5].toInt() == 0x01

private fun isNat64WellKnown(b: ByteArray): Boolean {
    if (!isNat64Base(b)) return false
    for (i in 4..11) if (b[i].toInt() != 0) return false
    return true
}

private fun embeddedIpv4IsBlocked(b: ByteArray): Boolean {
    val v4 = byteArrayOf(b[12], b[13], b[14], b[15])
    return runCatching { InetAddress.getByAddress(v4).isBlockedTarget() }.getOrDefault(true)
}

/**
 * An OkHttp [Dns] that refuses to resolve a hostname to any private or otherwise
 * non-routable address.
 *
 * Guarding here rather than by inspecting the URL string is deliberate: OkHttp resolves
 * every redirect hop through this same [Dns], so a public URL that 302s to
 * `http://127.0.0.1:8080` is blocked without any extra redirect-tracking logic.
 *
 * The entire answer set is rejected if any address in it is unsafe: accepting the safe
 * subset would let a hostile resolver smuggle a private address alongside a public one.
 */
class GuardedDns(
    private val delegate: Dns = Dns.SYSTEM,
    private val allowPrivate: Boolean = false,
) : Dns {

    override fun lookup(hostname: String): List<InetAddress> {
        val addresses = delegate.lookup(hostname)
        if (allowPrivate) return addresses

        val blocked = addresses.firstOrNull { it.isBlockedTarget() }
        if (blocked != null) {
            throw UnknownHostException(
                "blocked_private_address: $hostname resolves to ${blocked.hostAddress}",
            )
        }
        return addresses
    }
}

private val IPV4_LITERAL_RE = Regex("""^\d{1,3}(\.\d{1,3}){3}$""")

/**
 * True when [host] is an IP literal that [isBlockedTarget] refuses. OkHttp routes a
 * literal-IP host straight to the socket without consulting the custom [Dns] (its route
 * selector short-circuits `canParseAsIpAddress`), so [GuardedDns] never sees it; a caller
 * uses this to reject such a host before dialing.
 *
 * A host counts as a literal when it is an IPv4 dotted-quad or contains ':' (an OkHttp
 * `HttpUrl.host` for IPv6 is bracket-free, and a real hostname never contains ':'). Only
 * literals are inspected, so no DNS query happens here; a hostname returns false. A literal
 * that fails to parse is refused (fail closed) rather than throwing.
 */
internal fun hostIsBlockedLiteral(host: String): Boolean {
    val isLiteral = IPV4_LITERAL_RE.matches(host) || host.contains(':')
    if (!isLiteral) return false
    return try {
        // No DNS lookup happens for an IP literal; getByName just parses it.
        InetAddress.getByName(host).isBlockedTarget()
    } catch (e: UnknownHostException) {
        true
    }
}

/**
 * Wrap [this] client so tool-driven requests cannot reach a private target by either name or
 * literal. The [GuardedDns] wrapper covers hostname resolution on every hop; the network
 * interceptor covers literal-IP hosts, which OkHttp routes without consulting [Dns]. A
 * caller-side [hostIsBlockedLiteral] pre-check on the initial URL makes that case
 * deterministic, while this interceptor still guards literal-IP redirect hops.
 *
 * Also sets a 30 s [OkHttpClient.Builder.callTimeout] bounding the entire call, including
 * trickling reads: a coroutine `withTimeoutOrNull` around a blocking `execute()` has no
 * suspension point to interrupt, so it cannot enforce a caller-side timeout on its own.
 */
internal fun OkHttpClient.withEgressGuard(allowPrivate: Boolean = false): OkHttpClient =
    newBuilder()
        .dns(GuardedDns(Dns.SYSTEM, allowPrivate))
        .callTimeout(30, TimeUnit.SECONDS)
        .addNetworkInterceptor { chain ->
            val host = chain.request().url.host
            if (!allowPrivate && hostIsBlockedLiteral(host)) {
                throw UnknownHostException("blocked_private_address: $host")
            }
            chain.proceed(chain.request())
        }
        .build()
