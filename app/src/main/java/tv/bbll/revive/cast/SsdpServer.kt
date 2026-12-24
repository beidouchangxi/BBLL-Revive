package tv.bbll.revive.cast

import android.content.Context
import android.net.wifi.WifiManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class SsdpServer(
    private val context: Context,
    private val scope: CoroutineScope,
    private val hostIpProvider: () -> String,
    private val portProvider: () -> Int,
    private val uuidProvider: () -> String
) {
    companion object {
        private const val MULTICAST_ADDR = "239.255.255.250"
        private const val MULTICAST_PORT = 1900

        private val SEARCH_TARGETS = listOf(
            "upnp:rootdevice",
            CastXmlTemplates.DEVICE_MEDIA_RENDERER,
            CastXmlTemplates.SERVICE_AV_TRANSPORT,
            CastXmlTemplates.SERVICE_RENDERING,
            CastXmlTemplates.SERVICE_CONNECTION,
            "urn:schemas-dlna-org:device-1-0"
        )
    }

    private var multicastLock: WifiManager.MulticastLock? = null
    private var listenSocket: MulticastSocket? = null
    private var listenJob: Job? = null
    private var notifyJob: Job? = null

    fun start() {
        stop()
        acquireMulticastLock()

        listenJob = scope.launch(Dispatchers.IO) {
            try {
                val group = InetAddress.getByName(MULTICAST_ADDR)
                val socket = MulticastSocket(null).apply {
                    reuseAddress = true
                    bind(InetSocketAddress(MULTICAST_PORT))
                    soTimeout = 3000
                }
                listenSocket = socket

                // Join multicast group on all active IPv4 interfaces (supports Ethernet & Wi-Fi)
                var joinedAny = false
                runCatching {
                    val ifaces = NetworkInterface.getNetworkInterfaces()
                    while (ifaces != null && ifaces.hasMoreElements()) {
                        val ni = ifaces.nextElement()
                        if (ni.isUp && !ni.isLoopback && ni.supportsMulticast()) {
                            runCatching {
                                socket.joinGroup(InetSocketAddress(group, MULTICAST_PORT), ni)
                                joinedAny = true
                            }
                        }
                    }
                }
                if (!joinedAny) {
                    @Suppress("DEPRECATION")
                    socket.joinGroup(group)
                }

                CastDebugLog.log("SSDP", "监听组播 $MULTICAST_ADDR:$MULTICAST_PORT 已启动")

                val buf = ByteArray(2048)
                while (isActive && !socket.isClosed) {
                    val packet = DatagramPacket(buf, buf.size)
                    try {
                        socket.receive(packet)
                    } catch (_: java.net.SocketTimeoutException) {
                        continue
                    } catch (e: Exception) {
                        if (isActive) {
                            CastDebugLog.log("ERR", "SSDP receive: ${e.message}")
                        }
                        break
                    }

                    val senderIp = packet.address?.hostAddress.orEmpty()
                    if (senderIp == hostIpProvider()) continue

                    val text = String(packet.data, packet.offset, packet.length, Charsets.UTF_8)
                    if (text.startsWith("M-SEARCH", ignoreCase = true)) {
                        handleMSearch(text, packet.address, packet.port)
                    }
                }
            } catch (e: Exception) {
                CastDebugLog.log("ERR", "SSDP 启动失败: ${e.message}")
            }
        }

        notifyJob = scope.launch(Dispatchers.IO) {
            delay(600L)
            while (isActive) {
                sendNotifyAll("ssdp:alive")
                delay(30_000L)
            }
        }
    }

    fun stop() {
        listenJob?.cancel()
        listenJob = null
        notifyJob?.cancel()
        notifyJob = null

        val socket = listenSocket
        listenSocket = null
        if (socket != null) {
            runCatching { sendNotifyAll("ssdp:byebye") }
            runCatching { socket.close() }
        }
        releaseMulticastLock()
    }

    private fun handleMSearch(request: String, senderAddr: InetAddress, senderPort: Int) {
        val st = extractHeader(request, "ST").trim()
        if (st.isEmpty()) return

        val uuid = uuidProvider()
        val matchedTargets = when {
            st.equals("ssdp:all", ignoreCase = true) -> SEARCH_TARGETS + "uuid:$uuid"
            st.equals("uuid:$uuid", ignoreCase = true) -> listOf("uuid:$uuid")
            st.startsWith("uuid:", ignoreCase = true) -> emptyList()
            st.equals("upnp:rootdevice", ignoreCase = true) -> listOf("upnp:rootdevice")
            SEARCH_TARGETS.any { it.equals(st, ignoreCase = true) } -> listOf(st)
            else -> emptyList()
        }

        if (matchedTargets.isEmpty()) return

        val count = CastDebugLog.ssdpSearchCount.incrementAndGet()
        CastDebugLog.lastClientIp = senderAddr.hostAddress.orEmpty()
        if (count <= 20 || count % 10 == 0 || st.contains("NirvanaControl", ignoreCase = true)) {
            CastDebugLog.log("SSDP", "收到 M-SEARCH #$count from ${senderAddr.hostAddress}:$senderPort ST=$st -> 回复 ${matchedTargets.size} 项")
        }

        val hostIp = hostIpProvider()
        val port = portProvider()
        if (hostIp.isEmpty() || port <= 0) return

        runCatching {
            DatagramSocket().use { replySocket ->
                for (target in matchedTargets) {
                    val usn = if (target == "uuid:$uuid") "uuid:$uuid" else "uuid:$uuid::$target"
                    val response = buildMSearchResponse(hostIp, port, target, usn)
                    val bytes = response.toByteArray(Charsets.UTF_8)
                    replySocket.send(DatagramPacket(bytes, bytes.size, senderAddr, senderPort))
                }
            }
        }.onFailure { e ->
            CastDebugLog.log("ERR", "SSDP 回复失败: ${e.message}")
        }
    }

    private fun sendNotifyAll(nts: String) {
        val hostIp = hostIpProvider()
        val port = portProvider()
        val uuid = uuidProvider()
        if (hostIp.isEmpty() || port <= 0 || uuid.isEmpty()) return

        runCatching {
            val group = InetAddress.getByName(MULTICAST_ADDR)
            DatagramSocket().use { socket ->
                val targets = SEARCH_TARGETS + "uuid:$uuid"
                for (nt in targets) {
                    val usn = if (nt == "uuid:$uuid") "uuid:$uuid" else "uuid:$uuid::$nt"
                    val msg = buildNotifyMessage(hostIp, port, nt, usn, nts)
                    val bytes = msg.toByteArray(Charsets.UTF_8)
                    socket.send(DatagramPacket(bytes, bytes.size, group, MULTICAST_PORT))
                }
            }
        }
    }

    private fun buildMSearchResponse(hostIp: String, port: Int, st: String, usn: String): String {
        val date = httpDate()
        return "HTTP/1.1 200 OK\r\n" +
            "CACHE-CONTROL: max-age=1800\r\n" +
            "DATE: $date\r\n" +
            "EXT:\r\n" +
            "LOCATION: http://$hostIp:$port/description.xml\r\n" +
            "SERVER: Linux/3.0.0 UPnP/1.0 Platinum/1.0.5.13\r\n" +
            "ST: $st\r\n" +
            "USN: $usn\r\n" +
            "BOOTID.UPNP.ORG: 1\r\n" +
            "CONFIGID.UPNP.ORG: 1\r\n" +
            "\r\n"
    }

    private fun buildNotifyMessage(hostIp: String, port: Int, nt: String, usn: String, nts: String): String {
        return "NOTIFY * HTTP/1.1\r\n" +
            "HOST: $MULTICAST_ADDR:$MULTICAST_PORT\r\n" +
            "CACHE-CONTROL: max-age=1800\r\n" +
            "LOCATION: http://$hostIp:$port/description.xml\r\n" +
            "NT: $nt\r\n" +
            "NTS: $nts\r\n" +
            "SERVER: Linux/3.0.0 UPnP/1.0 Platinum/1.0.5.13\r\n" +
            "USN: $usn\r\n" +
            "BOOTID.UPNP.ORG: 1\r\n" +
            "CONFIGID.UPNP.ORG: 1\r\n" +
            "\r\n"
    }

    private fun extractHeader(raw: String, key: String): String {
        val prefix = "$key:"
        raw.lineSequence().forEach { line ->
            if (line.startsWith(prefix, ignoreCase = true)) {
                return line.substring(prefix.length).trim()
            }
        }
        return ""
    }

    private fun httpDate(): String {
        val fmt = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("GMT")
        return fmt.format(Date())
    }

    private fun acquireMulticastLock() {
        runCatching {
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val lock = wm?.createMulticastLock("bbll_cast_ssdp")?.apply {
                setReferenceCounted(false)
                acquire()
            }
            multicastLock = lock
        }.onFailure {
            CastDebugLog.log("SSDP", "MulticastLock 未获取(${it.message})，继续监听")
        }
    }

    private fun releaseMulticastLock() {
        runCatching {
            if (multicastLock?.isHeld == true) {
                multicastLock?.release()
            }
        }
        multicastLock = null
    }
}
