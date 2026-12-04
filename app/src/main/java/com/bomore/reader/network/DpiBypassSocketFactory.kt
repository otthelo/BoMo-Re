package com.bomore.reader.network

import java.io.FilterOutputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.SocketFactory

/**
 * Custom SocketFactory that fragments the initial TLS ClientHello packet
 * into small TCP segments (with TCP_NODELAY) to bypass passive SNI-based DPI filtering.
 */
class DpiBypassSocketFactory(
    private val enabled: () -> Boolean,
    private val protectSocket: ((Socket) -> Unit)? = null
) : SocketFactory() {

    private val delegate = getDefault()

    override fun createSocket(): Socket = wrap(delegate.createSocket())

    override fun createSocket(host: String, port: Int): Socket =
        wrap(delegate.createSocket(host, port))

    override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket =
        wrap(delegate.createSocket(host, port, localHost, localPort))

    override fun createSocket(host: InetAddress, port: Int): Socket =
        wrap(delegate.createSocket(host, port))

    override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket =
        wrap(delegate.createSocket(address, port, localAddress, localPort))

    private fun wrap(socket: Socket): Socket {
        protectSocket?.invoke(socket)
        if (!enabled()) return socket
        return FragmentingSocket(socket)
    }

    private class FragmentingSocket(private val inner: Socket) : Socket() {
        private val firstPacketSent = AtomicBoolean(false)

        init {
            runCatching { inner.tcpNoDelay = true }
        }

        override fun connect(endpoint: java.net.SocketAddress?) = inner.connect(endpoint)
        override fun connect(endpoint: java.net.SocketAddress?, timeout: Int) = inner.connect(endpoint, timeout)
        override fun bind(bindpoint: java.net.SocketAddress?) = inner.bind(bindpoint)
        override fun getInetAddress(): InetAddress? = inner.inetAddress
        override fun getLocalAddress(): InetAddress = inner.localAddress
        override fun getPort(): Int = inner.port
        override fun getLocalPort(): Int = inner.localPort
        override fun getRemoteSocketAddress() = inner.remoteSocketAddress
        override fun getLocalSocketAddress() = inner.localSocketAddress
        override fun getInputStream() = inner.inputStream
        override fun setTcpNoDelay(on: Boolean) { inner.tcpNoDelay = on }
        override fun getTcpNoDelay(): Boolean = inner.tcpNoDelay
        override fun setSoTimeout(timeout: Int) { inner.soTimeout = timeout }
        override fun getSoTimeout(): Int = inner.soTimeout
        override fun isConnected(): Boolean = inner.isConnected
        override fun isClosed(): Boolean = inner.isClosed
        override fun isBound(): Boolean = inner.isBound
        override fun close() = inner.close()
        override fun shutdownInput() = inner.shutdownInput()
        override fun shutdownOutput() = inner.shutdownOutput()

        override fun getOutputStream(): OutputStream {
            val rawOut = inner.getOutputStream()
            return object : FilterOutputStream(rawOut) {
                override fun write(b: ByteArray, off: Int, len: Int) {
                    // TLS Handshake record starts with 0x16 (ContentType = Handshake)
                    if (firstPacketSent.compareAndSet(false, true) && len > 6 && b[off].toInt() == 0x16) {
                        runCatching { inner.tcpNoDelay = true }
                        // Split the ClientHello into tiny chunks so SNI spans multiple TCP segments
                        val chunkSize = 3
                        var pos = 0
                        while (pos < len) {
                            val toWrite = minOf(chunkSize, len - pos)
                            out.write(b, off + pos, toWrite)
                            out.flush()
                            pos += toWrite
                            if (pos >= 36) {
                                // Send remaining bytes at once after SNI/header area
                                if (pos < len) {
                                    out.write(b, off + pos, len - pos)
                                    out.flush()
                                }
                                break
                            }
                        }
                    } else {
                        out.write(b, off, len)
                    }
                }
            }
        }
    }
}
