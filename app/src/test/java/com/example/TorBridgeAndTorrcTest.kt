package com.example

import com.example.tor.ActiveTransportPorts
import com.example.tor.TorBridgeDefaults
import com.example.tor.TorTransportMode
import com.example.tor.TorrcBuilder
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TorBridgeAndTorrcTest {

    @Test
    fun `valid obfs4 bridge line passes validation and builds torrc`() {
        val sample = "obfs4 198.51.100.10:443 0123456789ABCDEF0123456789ABCDEF01234567 cert=abcdefg+hijklmnop iat-mode=0"
        val parsed = TorBridgeDefaults.parseAndValidateBridgeLines(sample, "obfs4")
        assertTrue(parsed.isSuccess)
        val lines = parsed.getOrThrow()

        val torrc = TorrcBuilder.buildConfigText(
            dnsPort = 5453,
            activeTransport = ActiveTransportPorts(
                transport = TorTransportMode.OBFS4,
                socksPort = 47351,
                bridgeLines = lines
            )
        )
        assertTrue(torrc.contains("AvoidDiskWrites 1"))
        assertTrue(torrc.contains("ClientOnly 1"))
        assertTrue(torrc.contains("SafeSocks 1"))
        assertTrue(torrc.contains("DNSPort 127.0.0.1:5453"))
        assertTrue(torrc.contains("UseBridges 1"))
        assertTrue(torrc.contains("ClientTransportPlugin obfs4 socks5 127.0.0.1:47351"))
        assertTrue(torrc.contains("Bridge $sample"))
    }

    @Test
    fun `valid webtunnel bridge line requires url=https`() {
        val valid = "webtunnel [2001:db8::1]:443 0123456789ABCDEF0123456789ABCDEF01234567 url=https://bridge.example.org/secret"
        val missingUrl = "webtunnel 198.51.100.2:443 0123456789ABCDEF0123456789ABCDEF01234567"

        assertTrue(TorBridgeDefaults.parseAndValidateBridgeLines(valid, "webtunnel").isSuccess)
        assertTrue(TorBridgeDefaults.parseAndValidateBridgeLines(missingUrl, "webtunnel").isFailure)
    }

    @Test
    fun `direct torrc explicitly sets UseBridges 0`() {
        val torrc = TorrcBuilder.buildConfigText(dnsPort = 5453, activeTransport = null)
        assertTrue(torrc.contains("UseBridges 0"))
        assertFalse(torrc.contains("ClientTransportPlugin"))
    }

    @Test
    fun `malformed bridge line with bad fingerprint fails validation`() {
        val bad = "obfs4 198.51.100.10:443 NOTHEX cert=abc"
        assertTrue(TorBridgeDefaults.parseAndValidateBridgeLines(bad, "obfs4").isFailure)
    }
}
