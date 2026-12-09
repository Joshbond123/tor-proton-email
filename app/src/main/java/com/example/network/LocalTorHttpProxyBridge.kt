package com.example.network

import com.example.tor.TorManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Process-scoped fail-closed loopback TCP bridge for Proton Rust Core.
 *
 * Proton's UniFFI `createMailSession` initializes global Rust logging and can only be invoked
 * once per process. Binding a single local loopback ServerSocket allows `MailSession` to keep
 * a constant proxy URL (`http://127.0.0.1:<port>`) across Tor bridge switches and reconnects,
 * while strictly forwarding only to Tor's current `HTTPTunnelPort` when Tor is `CONNECTED` and
 * closing/refusing all sockets immediately whenever Tor disconnects.
 */
class LocalTorHttpProxyBridge(
    private val torManager: TorManager
) : Closeable {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val started = AtomicBoolean(false)
    private val closed = AtomicBoolean(false)
    private val activeSockets: MutableSet<Socket> = Collections.synchronizedSet(mutableSetOf())

    @Volatile
    private var serverSocket: ServerSocket? = null

    val proxyUrl: String?
        get() = serverSocket?.localPort?.takeIf { it > 0 }?.let { "http://127.0.0.1:$it" }

    fun ensureStarted(): String {
        proxyUrl?.let { return it }
        synchronized(this) {
            proxyUrl?.let { return it }
            val loopback = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
            val srv = ServerSocket(0, 64, loopback)
            serverSocket = srv
            if (started.compareAndSet(false, true)) {
                scope.launch { acceptLoop(srv) }
            }
            return "http://127.0.0.1:${srv.localPort}"
        }
    }

    fun closeAllActiveTunnels() {
        val snapshot = synchronized(activeSockets) { activeSockets.toList() }
        snapshot.forEach { sock -> runCatching { sock.close() } }
    }

    private fun acceptLoop(srv: ServerSocket) {
        while (!closed.get() && !srv.isClosed) {
            val client = runCatching { srv.accept() }.getOrNull() ?: break
            scope.launch { handleClient(client) }
        }
    }

    private fun handleClient(client: Socket) {
        val snap = torManager.state.value
        val targetPort = snap.httpTunnelPort
        if (!snap.status.allowsProtonTraffic || targetPort == null || targetPort <= 0) {
            torManager.recordBlockedDirectRequest("Rust core tunnel rejected (Tor=${snap.status.label})")
            runCatching { client.close() }
            return
        }

        val loopback = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
        val upstream = runCatching {
            Socket(loopback, targetPort)
        }.getOrElse {
            runCatching { client.close() }
            return
        }

        activeSockets.add(client)
        activeSockets.add(upstream)
        try {
            val c2u = scope.launch {
                pipe(client.getInputStream(), upstream.getOutputStream())
                runCatching { upstream.shutdownOutput() }
            }
            pipe(upstream.getInputStream(), client.getOutputStream())
            runCatching { client.shutdownOutput() }
            runCatching {
                val waitStart = System.currentTimeMillis()
                while (c2u.isActive && System.currentTimeMillis() - waitStart < 1_000L) {
                    Thread.sleep(10)
                }
            }
        } finally {
            activeSockets.remove(client)
            activeSockets.remove(upstream)
            runCatching { client.close() }
            runCatching { upstream.close() }
        }
    }

    private fun pipe(input: InputStream, output: OutputStream) {
        val buf = ByteArray(16 * 1024)
        runCatching {
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                output.write(buf, 0, read)
                output.flush()
            }
        }
    }

    override fun close() {
        closed.set(true)
        closeAllActiveTunnels()
        runCatching { serverSocket?.close() }
        serverSocket = null
    }
}
