package com.example.network

import com.example.tor.TorManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uniffi.mail_uniffi.IpAddr
import uniffi.mail_uniffi.Resolver
import uniffi.mail_uniffi.ResolverException
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.security.SecureRandom

/**
 * Fail-closed DNS resolver for Proton Rust Core (`uniffi.mail_uniffi.Resolver`).
 *
 * - Loopback hosts (`127.0.0.1`, `localhost`) resolve directly to `127.0.0.1` for Tor's local HTTP proxy.
 * - System DNS (`android.net.DnsResolver` / `InetAddress.getByName`) is NEVER invoked.
 * - When Tor is not connected, any external host lookup is rejected immediately.
 * - When Tor is connected, any external host lookup is routed strictly to Tor's local `DNSPort`
 *   on `127.0.0.1` requesting IPv4 A-records only (preventing IPv6 and ISP DNS leaks).
 */
class TorFailClosedDnsResolver(
    private val torManager: TorManager
) : Resolver {

    private val random = SecureRandom()

    @Throws(ResolverException::class)
    override suspend fun resolve(host: String): List<IpAddr>? = withContext(Dispatchers.IO) {
        val normalized = host.trim().lowercase()
        if (normalized == "127.0.0.1" || normalized == "localhost") {
            return@withContext listOf(IpAddr.V4("127.0.0.1"))
        }

        // Literal IPv4 address check without triggering DNS
        if (isIpv4Literal(normalized)) {
            return@withContext listOf(IpAddr.V4(normalized))
        }

        val snap = torManager.state.value
        val dnsPort = snap.dnsPort
        if (!snap.status.allowsProtonTraffic || dnsPort == null || dnsPort <= 0) {
            torManager.recordBlockedSystemDnsLeak(normalized)
            throw ResolverException.Network(
                "Fail-closed DNS policy blocked direct lookup for $normalized while Tor is inactive."
            )
        }

        val resolvedIps = runCatching {
            queryTorDnsPortIpv4(normalized, dnsPort)
        }.getOrElse { err ->
            throw ResolverException.Network(
                "Tor DNS lookup failed for $normalized: ${err.message}"
            )
        }

        if (resolvedIps.isEmpty()) {
            throw ResolverException.Network("Tor DNS returned no IPv4 addresses for $normalized.")
        }

        torManager.recordTorDnsQuery()
        resolvedIps.map { IpAddr.V4(it) }
    }

    private fun queryTorDnsPortIpv4(host: String, dnsPort: Int): List<String> {
        val txId = random.nextInt(0x10000)
        val packetBytes = buildDnsARecordQuery(txId, host)
        val loopback = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))

        DatagramSocket().use { socket ->
            socket.soTimeout = 10_000
            socket.send(DatagramPacket(packetBytes, packetBytes.size, loopback, dnsPort))
            val buffer = ByteArray(1024)
            val response = DatagramPacket(buffer, buffer.size)
            socket.receive(response)
            return parseDnsARecords(buffer, response.length, txId)
        }
    }

    companion object {
        fun isIpv4Literal(host: String): Boolean {
            val parts = host.split(".")
            if (parts.size != 4) return false
            return parts.all { part ->
                val num = part.toIntOrNull() ?: return false
                num in 0..255
            }
        }

        fun buildDnsARecordQuery(txId: Int, host: String): ByteArray {
            val out = ByteArrayOutputStream()
            // Header: ID, Flags (RD=1), QDCOUNT=1, ANCOUNT=0, NSCOUNT=0, ARCOUNT=0
            out.write((txId shr 8) and 0xFF)
            out.write(txId and 0xFF)
            out.write(0x01)
            out.write(0x00)
            out.write(0x00)
            out.write(0x01)
            out.write(0x00)
            out.write(0x00)
            out.write(0x00)
            out.write(0x00)
            out.write(0x00)
            out.write(0x00)

            // QNAME
            host.trimEnd('.').split(".").filter { it.isNotEmpty() }.forEach { label ->
                val bytes = label.toByteArray(Charsets.US_ASCII)
                require(bytes.size <= 63) { "DNS label too long" }
                out.write(bytes.size)
                out.write(bytes)
            }
            out.write(0x00) // Root terminator
            // QTYPE = A (1)
            out.write(0x00)
            out.write(0x01)
            // QCLASS = IN (1)
            out.write(0x00)
            out.write(0x01)
            return out.toByteArray()
        }

        fun parseDnsARecords(data: ByteArray, length: Int, expectedTxId: Int): List<String> {
            if (length < 12) return emptyList()
            val txId = ((data[0].toInt() and 0xFF) shl 8) or (data[1].toInt() and 0xFF)
            if (txId != expectedTxId) return emptyList()

            val qdCount = ((data[4].toInt() and 0xFF) shl 8) or (data[5].toInt() and 0xFF)
            val anCount = ((data[6].toInt() and 0xFF) shl 8) or (data[7].toInt() and 0xFF)

            var offset = 12
            repeat(qdCount) {
                offset = skipDnsName(data, length, offset)
                if (offset < 0 || offset + 4 > length) return emptyList()
                offset += 4 // QTYPE + QCLASS
            }

            val ips = mutableListOf<String>()
            repeat(anCount) {
                offset = skipDnsName(data, length, offset)
                if (offset < 0 || offset + 10 > length) return ips
                val type = ((data[offset].toInt() and 0xFF) shl 8) or (data[offset + 1].toInt() and 0xFF)
                val rdLength = ((data[offset + 8].toInt() and 0xFF) shl 8) or (data[offset + 9].toInt() and 0xFF)
                offset += 10
                if (offset + rdLength > length) return ips
                if (type == 1 && rdLength == 4) {
                    val b0 = data[offset].toInt() and 0xFF
                    val b1 = data[offset + 1].toInt() and 0xFF
                    val b2 = data[offset + 2].toInt() and 0xFF
                    val b3 = data[offset + 3].toInt() and 0xFF
                    ips.add("$b0.$b1.$b2.$b3")
                }
                offset += rdLength
            }
            return ips
        }

        private fun skipDnsName(data: ByteArray, length: Int, startOffset: Int): Int {
            var pos = startOffset
            while (pos < length) {
                val len = data[pos].toInt() and 0xFF
                if (len == 0) return pos + 1
                if ((len and 0xC0) == 0xC0) {
                    return if (pos + 2 <= length) pos + 2 else -1
                }
                pos += 1 + len
            }
            return -1
        }
    }
}
