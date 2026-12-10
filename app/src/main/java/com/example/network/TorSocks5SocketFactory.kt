package com.example.network

import com.example.tor.TorManager
import okhttp3.Dns
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import javax.net.SocketFactory

/**
 * Maps hostnames to synthetic loopback-range IPv4 placeholders (`127.250.x.y`) without ever
 * calling Android's system DNS resolver. [TorSocks5SocketFactory] resolves the synthetic IP back
 * to the original hostname and sends `ATYP=0x03 (DOMAINNAME)` over SOCKS5 to Tor so hostname
 * resolution happens exclusively inside the Tor exit circuit.
 */
class TorPlaceholderDns(
    private val torManager: TorManager
) : Dns {

    private val counter = AtomicInteger(1)
    private val ipToHost = ConcurrentHashMap<String, String>()
    private val hostToIp = ConcurrentHashMap<String, ByteArray>()

    override fun lookup(hostname: String): List<InetAddress> {
        val snap = torManager.state.value
        if (!snap.status.allowsProtonTraffic || snap.socksPort == null) {
            torManager.recordBlockedSystemDnsLeak(hostname)
            throw IOException("Fail-closed Tor policy: blocked DNS/network lookup for $hostname while Tor is not connected.")
        }

        val normalized = hostname.trim().lowercase()
        val addrBytes = hostToIp.computeIfAbsent(normalized) {
            val idx = counter.getAndIncrement()
            if (idx > 0xFFFF) throw IOException("Tor DNS placeholder address space exhausted")
            val b2 = (idx shr 8) and 0xFF
            val b3 = idx and 0xFF
            val bytes = byteArrayOf(127.toByte(), 250.toByte(), b2.toByte(), b3.toByte())
            val key = "127.250.$b2.$b3"
            ipToHost[key] = normalized
            bytes
        }
        return listOf(InetAddress.getByAddress(normalized, addrBytes))
    }

    fun resolveOriginalHost(address: InetAddress): String {
        val hostAddress = address.hostAddress
        if (hostAddress != null) {
            ipToHost[hostAddress]?.let { return it }
        }
        // InetAddress.hostName can perform a reverse system DNS lookup. Never call it here.
        val literal = hostAddress ?: throw IOException("Address has no numeric representation")
        if (literal.startsWith("127.250.")) {
            throw IOException("Unknown Tor DNS placeholder")
        }
        return literal
    }
}

/**
 * RFC 1928 SOCKS5 SocketFactory using `ATYP=0x03 (DOMAINNAME)` against Tor's local `SocksPort`.
 * Fails closed whenever Tor is disconnected or ports are unavailable.
 */
class TorSocks5SocketFactory(
    private val torManager: TorManager,
    private val placeholderDns: TorPlaceholderDns
) : SocketFactory() {

    override fun createSocket(): Socket = TorSocks5Socket(torManager, placeholderDns)

    override fun createSocket(host: String, port: Int): Socket {
        return createSocket().apply {
            connect(InetSocketAddress.createUnresolved(host, port), 30_000)
        }
    }

    override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket {
        return createSocket(host, port)
    }

    override fun createSocket(address: InetAddress, port: Int): Socket {
        val host = placeholderDns.resolveOriginalHost(address)
        return createSocket(host, port)
    }

    override fun createSocket(
        address: InetAddress,
        port: Int,
        localAddress: InetAddress,
        localPort: Int
    ): Socket {
        return createSocket(address, port)
    }
}

private class TorSocks5Socket(
    private val torManager: TorManager,
    private val placeholderDns: TorPlaceholderDns
) : Socket() {

    override fun connect(endpoint: SocketAddress) {
        connect(endpoint, 30_000)
    }

    override fun connect(endpoint: SocketAddress, timeout: Int) {
        val inetEndpoint = endpoint as? InetSocketAddress
            ?: throw IOException("Unsupported SocketAddress type: $endpoint")

        val snap = torManager.state.value
        val socksPort = snap.socksPort
        if (!snap.status.allowsProtonTraffic || socksPort == null || socksPort <= 0) {
            torManager.recordBlockedDirectRequest("Socket connect to ${inetEndpoint.hostString}")
            throw IOException("Fail-closed Tor policy: blocked direct connection while Tor is not connected.")
        }

        val targetHost = inetEndpoint.address?.let { placeholderDns.resolveOriginalHost(it) }
            ?: inetEndpoint.hostString
        val targetPort = inetEndpoint.port

        val loopback = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
        super.connect(InetSocketAddress(loopback, socksPort), timeout.coerceAtLeast(10_000))
        performSocks5DomainHandshake(getInputStream(), getOutputStream(), targetHost, targetPort)
        torManager.recordTorDnsQuery()
    }

    private fun performSocks5DomainHandshake(
        input: InputStream,
        output: OutputStream,
        host: String,
        port: Int
    ) {
        // Greeting: VER=5, NMETHODS=1, METHOD=0x00 (No Auth)
        output.write(byteArrayOf(0x05, 0x01, 0x00))
        output.flush()

        val greetingResp = ByteArray(2)
        readFully(input, greetingResp)
        if (greetingResp[0] != 0x05.toByte() || greetingResp[1] != 0x00.toByte()) {
            throw IOException("SOCKS5 greeting rejected by Tor proxy")
        }

        val hostBytes = host.toByteArray(Charsets.UTF_8)
        if (hostBytes.size > 255) {
            throw IOException("Hostname exceeds SOCKS5 domain limit: $host")
        }

        // CONNECT request: VER=5, CMD=1 (CONNECT), RSV=0, ATYP=3 (DOMAINNAME)
        val req = ByteArray(4 + 1 + hostBytes.size + 2)
        req[0] = 0x05
        req[1] = 0x01
        req[2] = 0x00
        req[3] = 0x03
        req[4] = hostBytes.size.toByte()
        System.arraycopy(hostBytes, 0, req, 5, hostBytes.size)
        req[5 + hostBytes.size] = ((port shr 8) and 0xFF).toByte()
        req[6 + hostBytes.size] = (port and 0xFF).toByte()
        output.write(req)
        output.flush()

        val head = ByteArray(4)
        readFully(input, head)
        if (head[0] != 0x05.toByte() || head[1] != 0x00.toByte()) {
            throw IOException("Tor SOCKS5 CONNECT failed with reply code=${head[1].toInt() and 0xFF}")
        }

        when (head[3].toInt() and 0xFF) {
            0x01 -> readFully(input, ByteArray(4 + 2))
            0x03 -> {
                val lenByte = ByteArray(1)
                readFully(input, lenByte)
                readFully(input, ByteArray((lenByte[0].toInt() and 0xFF) + 2))
            }
            0x04 -> readFully(input, ByteArray(16 + 2))
            else -> throw IOException("Unknown SOCKS5 address type ${head[3]}")
        }
    }

    private fun readFully(input: InputStream, buffer: ByteArray) {
        var offset = 0
        while (offset < buffer.size) {
            val read = input.read(buffer, offset, buffer.size - offset)
            if (read < 0) throw IOException("Unexpected EOF during Tor SOCKS5 handshake")
            offset += read
        }
    }
}
