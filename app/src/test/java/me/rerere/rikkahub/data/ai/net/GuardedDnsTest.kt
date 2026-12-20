package me.rerere.rikkahub.data.ai.net

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class GuardedDnsTest {

    private fun blocked(host: String): Boolean = InetAddress.getByName(host).isBlockedTarget()

    @Test
    fun `blocks private and loopback IPv4 and IPv6`() {
        assertTrue(blocked("127.0.0.1"))
        assertTrue(blocked("10.0.0.1"))
        assertTrue(blocked("192.168.1.1"))
        assertTrue(blocked("169.254.169.254"))
        assertTrue(blocked("100.64.0.1"))
        assertTrue(blocked("::1"))
        assertTrue(blocked("fc00::1"))
        assertFalse(blocked("8.8.8.8"))
        assertFalse(blocked("2001:4860:4860::8888"))
    }

    @Test
    fun `blocks IPv4-mapped IPv6 loopback and private targets`() {
        for (host in listOf(
            "::ffff:127.0.0.1",
            "::ffff:10.0.0.1",
            "::ffff:192.168.1.1",
            "::ffff:169.254.169.254",
        )) {
            assertTrue("$host should be blocked", hostIsBlockedLiteral(host))
        }
        assertFalse(hostIsBlockedLiteral("::ffff:8.8.8.8"))
    }

    @Test
    fun `blocks NAT64 embedded private targets`() {
        assertTrue(hostIsBlockedLiteral("64:ff9b::7f00:1"))
        assertTrue(hostIsBlockedLiteral("64:ff9b::a00:1"))
        assertTrue(hostIsBlockedLiteral("64:ff9b::a9fe:a9fe"))
        assertFalse(hostIsBlockedLiteral("64:ff9b::808:808"))
        assertTrue(blocked("64:ff9b:1::1"))
    }

    @Test
    fun `blocks IPv4-compatible IPv6 private targets`() {
        assertTrue(hostIsBlockedLiteral("::127.0.0.1"))
        assertTrue(hostIsBlockedLiteral("::169.254.169.254"))
    }

    @Test
    fun `hostnames are not treated as literals`() {
        assertFalse(hostIsBlockedLiteral("example.com"))
    }
}
