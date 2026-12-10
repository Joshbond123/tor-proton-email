package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.network.LocalTorHttpProxyBridge
import com.example.network.TorFailClosedDnsResolver
import com.example.network.TorHttpClient
import com.example.network.TorPlaceholderDns
import com.example.network.TorSocks5SocketFactory
import com.example.tor.TorDiagnosticsSnapshot
import com.example.tor.TorManager
import com.example.tor.TorSettingsStore
import com.example.tor.TorStatus
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uniffi.mail_uniffi.IpAddr
import uniffi.mail_uniffi.ResolverException
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TorNetworkFailClosedTest {

    private fun createIsolatedTorManager(): TorManager {
        val context = ApplicationProvider.getApplicationContext<Context>()
        return TorManager(context, TorSettingsStore(context))
    }

    @Test
    fun `fail closed DNS rejects external hosts when Tor is disconnected`() = runBlocking {
        val torManager = createIsolatedTorManager()
        torManager.setTestSnapshotForUnitTest(
            TorDiagnosticsSnapshot(status = TorStatus.DISCONNECTED, dnsPort = null)
        )
        val resolver = TorFailClosedDnsResolver(torManager)

        try {
            resolver.resolve("mail-api.proton.me")
            fail("Expected ResolverException when Tor is disconnected")
        } catch (ex: ResolverException) {
            assertTrue(ex.message.orEmpty().contains("Fail-closed"))
        }

        assertEquals(1, torManager.state.value.blockedSystemDnsLeakCount)
    }

    @Test
    fun `DNS resolver routes external query through local Tor UDP DNSPort and parses IPv4 A record`() = runBlocking {
        val torManager = createIsolatedTorManager()
        val udpServer = DatagramSocket(0, InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)))
        val dnsPort = udpServer.localPort
        var receivedQueryBytes: ByteArray? = null

        val responderThread = thread {
            try {
                val buf = ByteArray(512)
                val req = DatagramPacket(buf, buf.size)
                udpServer.receive(req)
                receivedQueryBytes = buf.copyOf(req.length)

                // Build minimal valid DNS response with 1 A-record pointing to 185.70.42.12
                val resp = ByteArrayOutputStream()
                resp.write(buf[0].toInt() and 0xFF) // TxId hi
                resp.write(buf[1].toInt() and 0xFF) // TxId lo
                resp.write(0x81) // Response, RD
                resp.write(0x80) // RA
                resp.write(0x00); resp.write(0x01) // QDCOUNT=1
                resp.write(0x00); resp.write(0x01) // ANCOUNT=1
                resp.write(0x00); resp.write(0x00)
                resp.write(0x00); resp.write(0x00)
                // Echo Question section from query (bytes 12..req.length-1)
                resp.write(buf, 12, req.length - 12)
                // Answer: Name pointer 0xC00C, TYPE=A(1), CLASS=IN(1), TTL=60, RDLENGTH=4, 185.70.42.12
                resp.write(0xC0); resp.write(0x0C)
                resp.write(0x00); resp.write(0x01)
                resp.write(0x00); resp.write(0x01)
                resp.write(0x00); resp.write(0x00); resp.write(0x00); resp.write(0x3C)
                resp.write(0x00); resp.write(0x04)
                resp.write(185); resp.write(70); resp.write(42); resp.write(12)

                val respBytes = resp.toByteArray()
                udpServer.send(DatagramPacket(respBytes, respBytes.size, req.address, req.port))
            } finally {
                udpServer.close()
            }
        }

        torManager.setTestSnapshotForUnitTest(
            TorDiagnosticsSnapshot(
                status = TorStatus.CONNECTED,
                socksPort = 9050,
                httpTunnelPort = 8118,
                dnsPort = dnsPort
            )
        )

        val resolver = TorFailClosedDnsResolver(torManager)
        val result = resolver.resolve("mail-api.proton.me")
        responderThread.join(2_000)

        assertEquals(listOf(IpAddr.V4("185.70.42.12")), result)
        assertTrue((receivedQueryBytes?.size ?: 0) > 12)
        assertEquals(1, torManager.state.value.torRoutedDnsQueriesCount)
        assertEquals(0, torManager.state.value.blockedSystemDnsLeakCount)
    }

    @Test
    fun `TorHttpClient blocks both disconnected HTTPS and cleartext HTTP`() {
        val torManager = createIsolatedTorManager()
        val client = TorHttpClient(torManager)

        // Case 1: Disconnected HTTPS blocked
        torManager.setTestSnapshotForUnitTest(TorDiagnosticsSnapshot(status = TorStatus.DISCONNECTED))
        try {
            client.executeSync(Request.Builder().url("https://check.torproject.org/api/ip").build())
            fail("Expected IOException when Tor disconnected")
        } catch (ex: IOException) {
            assertTrue(ex.message.orEmpty().contains("Blocked"))
        }

        // Case 2: Connected cleartext HTTP blocked
        torManager.setTestSnapshotForUnitTest(
            torManager.state.value.copy(
                status = TorStatus.CONNECTED,
                socksPort = 9050,
                httpTunnelPort = 8118
            )
        )
        try {
            client.executeSync(Request.Builder().url("http://example.com").build())
            fail("Expected IOException on cleartext HTTP")
        } catch (ex: IOException) {
            assertTrue(ex.message.orEmpty().contains("cleartext"))
        }
        assertEquals(2, torManager.state.value.blockedDirectRequestsCount)
    }

    @Test
    fun `placeholder mappings remain unique across octet boundaries and never reverse resolve`() {
        val torManager = createIsolatedTorManager()
        torManager.setTestSnapshotForUnitTest(
            TorDiagnosticsSnapshot(status = TorStatus.CONNECTED, socksPort = 9050)
        )
        val dns = TorPlaceholderDns(torManager)
        val entries = (1..300).map { index -> "host$index.example" to dns.lookup("host$index.example").single() }
        assertEquals(entries.size, entries.map { it.second.hostAddress }.toSet().size)
        entries.forEach { (host, address) -> assertEquals(host, dns.resolveOriginalHost(address)) }
        assertEquals("192.0.2.1", dns.resolveOriginalHost(InetAddress.getByAddress(byteArrayOf(192.toByte(), 0, 2, 1))))
        try {
            dns.resolveOriginalHost(InetAddress.getByAddress(byteArrayOf(127, 250.toByte(), 99, 99)))
            fail("Unknown placeholder must fail closed")
        } catch (_: IOException) {
            // Expected: do not resolve it using system DNS.
        }
    }

    @Test
    fun `TorSocks5SocketFactory sends ATYP 0x03 domain name through local SOCKS5 without OS DNS`() {
        val torManager = createIsolatedTorManager()
        val socksServer = ServerSocket(0, 1, InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)))
        val socksPort = socksServer.localPort
        var capturedAtyp = -1
        var capturedHost = ""
        var capturedPort = -1

        val serverThread = thread {
            socksServer.use { srv ->
                srv.accept().use { client ->
                    val input = client.getInputStream()
                    val output = client.getOutputStream()

                    // Greeting: [0x05, 0x01, 0x00]
                    val greeting = ByteArray(3)
                    input.read(greeting)
                    output.write(byteArrayOf(0x05, 0x00))
                    output.flush()

                    // CONNECT: [0x05, 0x01, 0x00, ATYP, LEN, HOST..., PORT_HI, PORT_LO]
                    val hdr = ByteArray(5)
                    input.read(hdr)
                    capturedAtyp = hdr[3].toInt() and 0xFF
                    val hostLen = hdr[4].toInt() and 0xFF
                    val hostAndPort = ByteArray(hostLen + 2)
                    input.read(hostAndPort)
                    capturedHost = String(hostAndPort, 0, hostLen, Charsets.UTF_8)
                    capturedPort = ((hostAndPort[hostLen].toInt() and 0xFF) shl 8) or (hostAndPort[hostLen + 1].toInt() and 0xFF)

                    // Reply success bound to 127.0.0.1:0
                    output.write(byteArrayOf(0x05, 0x00, 0x00, 0x01, 127, 0, 0, 1, 0, 0))
                    output.flush()
                }
            }
        }

        torManager.setTestSnapshotForUnitTest(
            TorDiagnosticsSnapshot(
                status = TorStatus.CONNECTED,
                socksPort = socksPort,
                httpTunnelPort = 8118
            )
        )

        val placeholderDns = TorPlaceholderDns(torManager)
        val placeholderIps = placeholderDns.lookup("nonexistent.onion.internal.test")
        assertEquals(1, placeholderIps.size)
        assertTrue(placeholderIps.first().hostAddress?.startsWith("127.250.") == true)

        val factory = TorSocks5SocketFactory(torManager, placeholderDns)
        factory.createSocket(placeholderIps.first(), 443).use { sock ->
            assertFalse(sock.isClosed)
        }
        serverThread.join(2_000)

        assertEquals(0x03, capturedAtyp)
        assertEquals("nonexistent.onion.internal.test", capturedHost)
        assertEquals(443, capturedPort)
    }

    @Test
    fun `LocalTorHttpProxyBridge fails closed when Tor offline and relays across port changes`() {
        val torManager = createIsolatedTorManager()
        val bridge = LocalTorHttpProxyBridge(torManager)
        try {
            val url = bridge.ensureStarted()
            assertTrue(url.startsWith("http://127.0.0.1:"))
            val bridgePort = url.substringAfterLast(':').toInt()
            val loopback = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))

            // Offline -> rejected fail-closed with immediate EOF
            torManager.setTestSnapshotForUnitTest(TorDiagnosticsSnapshot(status = TorStatus.DISCONNECTED))
            Socket(loopback, bridgePort).use { client ->
                client.soTimeout = 2_000
                assertEquals(-1, client.getInputStream().read())
            }
            assertEquals(1, torManager.state.value.blockedDirectRequestsCount)

            // Connected -> relays cleanly to dynamic httpTunnelPort without changing bridge URL
            val upstreamServer = ServerSocket(0, 1, loopback)
            val tunnelPort = upstreamServer.localPort
            val upstreamThread = thread {
                upstreamServer.use { srv ->
                    srv.accept().use { s ->
                        val buf = ByteArray(64)
                        val n = s.getInputStream().read(buf)
                        s.getOutputStream().write(buf, 0, n)
                        s.getOutputStream().flush()
                    }
                }
            }

            torManager.setTestSnapshotForUnitTest(
                TorDiagnosticsSnapshot(
                    status = TorStatus.CONNECTED,
                    socksPort = 9050,
                    httpTunnelPort = tunnelPort
                )
            )
            Socket(loopback, bridgePort).use { client ->
                client.soTimeout = 2_000
                val payload = "CONNECT mail-api.proton.me:443 HTTP/1.1\r\n\r\n".toByteArray()
                client.getOutputStream().write(payload)
                client.getOutputStream().flush()
                client.shutdownOutput()
                val echoed = client.getInputStream().readBytes()
                assertEquals(String(payload), String(echoed))
            }
            upstreamThread.join(2_000)
        } finally {
            bridge.close()
        }
    }
}
