package com.bomore.reader.network

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import com.bomore.reader.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.InetAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory

/**
 * Local split-tunnel DNS-only VPN service.
 * Intercepts UDP DNS packets sent to 10.10.0.1:53 and resolves them via DNS-over-HTTPS (DoH),
 * bypassing ISP DNS blocks across WebView and HTTP clients without an external VPN server.
 */
class BypassVpnService : VpnService() {

    companion object {
        const val ACTION_START = "com.bomore.reader.VPN_START"
        const val ACTION_STOP = "com.bomore.reader.VPN_STOP"
        private const val CHANNEL_ID = "bomo_bypass_vpn"
        private const val NOTIFICATION_ID = 1001
        private const val TUN_ADDRESS = "10.10.0.2"
        private const val TUN_DNS = "10.10.0.1"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context, BypassVpnService::class.java).apply {
                action = ACTION_START
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, BypassVpnService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }

    private var vpnInterface: ParcelFileDescriptor? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var packetLoopJob: Job? = null

    private val protectedDohClient: OkHttpClient by lazy {
        val protectedSocketFactory = object : SocketFactory() {
            private val base = getDefault()
            private fun protectAndReturn(s: Socket): Socket {
                protect(s)
                return s
            }
            override fun createSocket() = protectAndReturn(base.createSocket())
            override fun createSocket(host: String, port: Int) = protectAndReturn(base.createSocket(host, port))
            override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int) =
                protectAndReturn(base.createSocket(host, port, localHost, localPort))
            override fun createSocket(host: InetAddress, port: Int) = protectAndReturn(base.createSocket(host, port))
            override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int) =
                protectAndReturn(base.createSocket(address, port, localAddress, localPort))
        }
        OkHttpClient.Builder()
            .socketFactory(protectedSocketFactory)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopVpn()
                return START_NOT_STICKY
            }
            else -> {
                startForeground(NOTIFICATION_ID, buildNotification())
                startVpn()
                return START_STICKY
            }
        }
    }

    private fun startVpn() {
        if (vpnInterface != null) return

        val builder = Builder()
            .setSession("BoMo Auto-Bypass DNS")
            .addAddress(TUN_ADDRESS, 32)
            .addDnsServer(TUN_DNS)
            // Route ONLY the virtual DNS IP so normal traffic stays fast
            .addRoute(TUN_DNS, 32)
            .setMtu(1500)

        vpnInterface = builder.establish()
        if (vpnInterface == null) {
            stopSelf()
            return
        }

        _isRunning.value = true
        val fd = vpnInterface!!.fileDescriptor
        val input = FileInputStream(fd)
        val output = FileOutputStream(fd)

        packetLoopJob = serviceScope.launch {
            val buffer = ByteArray(4096)
            while (isActive) {
                val length = try {
                    input.read(buffer)
                } catch (_: Exception) {
                    break
                }
                if (length <= 0) continue

                val packet = buffer.copyOf(length)
                // Handle each DNS query asynchronously
                launch {
                    handleIpPacket(packet, output)
                }
            }
        }
    }

    private fun handleIpPacket(packet: ByteArray, output: FileOutputStream) {
        if (packet.size < 28) return
        val version = (packet[0].toInt() ushr 4) and 0x0F
        if (version != 4) return

        val ihl = (packet[0].toInt() and 0x0F) * 4
        val protocol = packet[9].toInt() and 0xFF
        if (protocol != 17) return // UDP only
        if (packet.size < ihl + 8) return

        val dstPort = ((packet[ihl + 2].toInt() and 0xFF) shl 8) or (packet[ihl + 3].toInt() and 0xFF)
        if (dstPort != 53) return // DNS only

        val udpLength = ((packet[ihl + 4].toInt() and 0xFF) shl 8) or (packet[ihl + 5].toInt() and 0xFF)
        val dnsOffset = ihl + 8
        val dnsLength = minOf(udpLength - 8, packet.size - dnsOffset)
        if (dnsLength <= 0) return

        val dnsQuery = packet.copyOfRange(dnsOffset, dnsOffset + dnsLength)
        val dnsResponse = resolveViaDoh(dnsQuery) ?: return

        val responsePacket = buildUdpResponsePacket(packet, ihl, dnsResponse)
        synchronized(output) {
            runCatching { output.write(responsePacket) }
        }
    }

    private fun resolveViaDoh(dnsQuery: ByteArray): ByteArray? {
        val dohUrl = BypassNetworkClient.currentProvider.url
        val request = Request.Builder()
            .url(dohUrl)
            .post(dnsQuery.toRequestBody("application/dns-message".toMediaType()))
            .header("Accept", "application/dns-message")
            .build()

        return try {
            protectedDohClient.newCall(request).execute().use { resp ->
                if (resp.isSuccessful) resp.body?.bytes() else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun buildUdpResponsePacket(requestPacket: ByteArray, reqIhl: Int, dnsResponse: ByteArray): ByteArray {
        val ipHeaderLen = 20
        val udpHeaderLen = 8
        val totalLen = ipHeaderLen + udpHeaderLen + dnsResponse.size
        val out = ByteArray(totalLen)
        val buf = ByteBuffer.wrap(out)

        // IPv4 Header
        out[0] = 0x45.toByte() // Version 4, IHL 5
        out[1] = 0x00
        buf.putShort(2, totalLen.toShort())
        buf.putShort(4, 0x1234.toShort()) // Identification
        buf.putShort(6, 0x4000.toShort()) // Don't fragment
        out[8] = 64 // TTL
        out[9] = 17 // UDP
        buf.putShort(10, 0) // Checksum placeholder

        // Swap Source IP (bytes 12..15) and Dest IP (bytes 16..19)
        System.arraycopy(requestPacket, 16, out, 12, 4)
        System.arraycopy(requestPacket, 12, out, 16, 4)

        // Compute IPv4 header checksum
        val ipChecksum = computeChecksum(out, 0, ipHeaderLen)
        buf.putShort(10, ipChecksum.toShort())

        // UDP Header: swap ports
        out[20] = requestPacket[reqIhl + 2]
        out[21] = requestPacket[reqIhl + 3]
        out[22] = requestPacket[reqIhl]
        out[23] = requestPacket[reqIhl + 1]
        buf.putShort(24, (udpHeaderLen + dnsResponse.size).toShort())
        buf.putShort(26, 0) // UDP checksum optional in IPv4

        // DNS Payload
        System.arraycopy(dnsResponse, 0, out, ipHeaderLen + udpHeaderLen, dnsResponse.size)
        return out
    }

    private fun computeChecksum(data: ByteArray, offset: Int, length: Int): Int {
        var sum = 0
        var i = offset
        while (i < offset + length - 1) {
            val word = ((data[i].toInt() and 0xFF) shl 8) or (data[i + 1].toInt() and 0xFF)
            sum += word
            if ((sum and -0x10000) != 0) {
                sum = (sum and 0xFFFF) + (sum ushr 16)
            }
            i += 2
        }
        return sum.inv() and 0xFFFF
    }

    private fun buildNotification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "BoMo Auto-VPN Bypass",
                NotificationManager.IMPORTANCE_LOW
            )
            manager.createNotificationChannel(channel)
        }

        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }

        return builder
            .setContentTitle("BoMo Auto-Bypass Aktif")
            .setContentText("DNS-over-HTTPS (${BypassNetworkClient.currentProvider.label}) melindungi koneksi")
            .setSmallIcon(android.R.drawable.stat_sys_vp_phone_call)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .build()
    }

    private fun stopVpn() {
        packetLoopJob?.cancel()
        runCatching { vpnInterface?.close() }
        vpnInterface = null
        _isRunning.value = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        stopVpn()
        serviceScope.cancel()
        super.onDestroy()
    }
}
