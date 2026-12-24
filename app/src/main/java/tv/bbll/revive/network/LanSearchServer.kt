package tv.bbll.revive.network

import android.content.Context
import android.os.Handler
import android.os.Looper
import tv.bbll.revive.R
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/**
 * Lightweight embedded LAN HTTP server for TV phone-scan search input.
 * Serves res/raw/bilibili_tv_search.html on port 8864 and handles /api/state,
 * /search-submit, /history-delete, and /history-clear.
 */
class LanSearchServer(
    private val context: Context,
    private val getHotWords: () -> List<String>,
    private val getHistory: () -> List<String>,
    private val onSearchSubmit: (String) -> Unit,
    private val onHistoryDelete: (String) -> Unit,
    private val onHistoryClear: () -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    @Volatile
    private var running = false

    private val htmlContent: ByteArray by lazy {
        context.resources.openRawResource(R.raw.bilibili_tv_search).use { it.readBytes() }
    }

    var actualPort: Int = 8864
        private set

    fun start(): String? {
        if (running && serverSocket != null) {
            return buildUrl()
        }
        val sock = runCatching { ServerSocket(8864) }.getOrElse {
            runCatching { ServerSocket(0) }.getOrNull()
        } ?: return null
        serverSocket = sock
        actualPort = sock.localPort
        running = true
        acceptThread = Thread {
            while (running) {
                try {
                    val client = sock.accept()
                    Thread { handleClient(client) }.start()
                } catch (_: Exception) {
                    if (!running) break
                }
            }
        }.apply {
            isDaemon = true
            start()
        }
        return buildUrl()
    }

    fun stop() {
        running = false
        runCatching { serverSocket?.close() }
        serverSocket = null
        acceptThread = null
    }

    fun buildUrl(): String {
        val ip = getLanIpAddress() ?: "127.0.0.1"
        return "http://$ip:$actualPort/search"
    }

    private fun handleClient(socket: Socket) {
        socket.use { s ->
            try {
                s.soTimeout = 5000
                val reader = BufferedReader(InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8))
                val requestLine = reader.readLine() ?: return
                // Drain remaining headers
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                }
                val parts = requestLine.split(" ")
                if (parts.size < 2) return
                val rawTarget = parts[1]
                val qIdx = rawTarget.indexOf('?')
                val path = if (qIdx >= 0) rawTarget.substring(0, qIdx) else rawTarget
                val query = if (qIdx >= 0) rawTarget.substring(qIdx + 1) else ""

                when (path) {
                    "/", "/search", "/search/" -> {
                        writeResponse(s, "200 OK", "text/html; charset=utf-8", htmlContent)
                    }
                    "/api/state" -> {
                        val json = JSONObject().apply {
                            put("hot", JSONArray(getHotWords()))
                            put("history", JSONArray(getHistory()))
                        }
                        writeJson(s, json)
                    }
                    "/search-submit" -> {
                        val kw = parseQueryParam(query, "keyword").trim()
                        if (kw.isNotEmpty()) {
                            mainHandler.post { onSearchSubmit(kw) }
                        }
                        val updatedHistory = if (kw.isNotEmpty()) {
                            (listOf(kw) + getHistory().filter { it != kw }).take(20)
                        } else {
                            getHistory()
                        }
                        val json = JSONObject().apply {
                            put("ok", kw.isNotEmpty())
                            put("history", JSONArray(updatedHistory))
                        }
                        writeJson(s, json)
                    }
                    "/history-delete" -> {
                        val kw = parseQueryParam(query, "keyword").trim()
                        if (kw.isNotEmpty()) {
                            mainHandler.post { onHistoryDelete(kw) }
                        }
                        val updatedHistory = getHistory().filter { it != kw }
                        val json = JSONObject().apply {
                            put("ok", true)
                            put("history", JSONArray(updatedHistory))
                        }
                        writeJson(s, json)
                    }
                    "/history-clear" -> {
                        mainHandler.post { onHistoryClear() }
                        val json = JSONObject().apply {
                            put("ok", true)
                            put("history", JSONArray())
                        }
                        writeJson(s, json)
                    }
                    else -> {
                        writeResponse(
                            s,
                            "404 Not Found",
                            "text/plain; charset=utf-8",
                            "Not Found".toByteArray(StandardCharsets.UTF_8)
                        )
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun parseQueryParam(query: String, key: String): String {
        if (query.isEmpty()) return ""
        for (pair in query.split("&")) {
            val eq = pair.indexOf('=')
            if (eq <= 0) continue
            val k = pair.substring(0, eq)
            if (k == key) {
                return runCatching { URLDecoder.decode(pair.substring(eq + 1), "UTF-8") }.getOrDefault("")
            }
        }
        return ""
    }

    private fun writeJson(socket: Socket, json: JSONObject) {
        writeResponse(
            socket,
            "200 OK",
            "application/json; charset=utf-8",
            json.toString().toByteArray(StandardCharsets.UTF_8)
        )
    }

    private fun writeResponse(socket: Socket, status: String, contentType: String, body: ByteArray) {
        val header = buildString {
            append("HTTP/1.1 ").append(status).append("\r\n")
            append("Content-Type: ").append(contentType).append("\r\n")
            append("Content-Length: ").append(body.size).append("\r\n")
            append("Cache-Control: no-store\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Connection: close\r\n\r\n")
        }.toByteArray(StandardCharsets.UTF_8)
        val out = socket.getOutputStream()
        out.write(header)
        out.write(body)
        out.flush()
    }

    companion object {
        fun getLanIpAddress(): String? {
            return runCatching {
                val candidates = mutableListOf<String>()
                val ifaces = NetworkInterface.getNetworkInterfaces() ?: return null
                for (iface in ifaces.toList()) {
                    if (!iface.isUp || iface.isLoopback) continue
                    for (addr in iface.inetAddresses.toList()) {
                        if (addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress) {
                            addr.hostAddress?.let { candidates.add(it) }
                        }
                    }
                }
                candidates.firstOrNull {
                    it.startsWith("192.168.") || it.startsWith("172.") || it.startsWith("10.")
                } ?: candidates.firstOrNull()
            }.getOrNull()
        }
    }
}
