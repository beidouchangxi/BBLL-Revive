package tv.bbll.revive.cast

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Locale
import java.util.UUID

class CastTcpServer(
    private val scope: CoroutineScope,
    private val preferredPort: Int = 38589,
    private val hostIpProvider: () -> String,
    private val friendlyNameProvider: () -> String,
    private val uuidProvider: () -> String,
    private val onNvaCommand: (action: String, jsonPayload: String, clientIp: String) -> String,
    private val onSoapAction: (path: String, soapAction: String, body: String, clientIp: String) -> String
) {
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null

    val boundPort: Int
        get() = serverSocket?.localPort ?: 0

    fun start(): Int {
        stop()
        val ss = try {
            ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(preferredPort))
            }
        } catch (_: Exception) {
            ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(0))
            }
        }
        serverSocket = ss
        val port = ss.localPort
        CastDebugLog.listenPort = port
        CastDebugLog.log("HTTP", "TCP/NVA 服务已监听端口 $port")

        acceptJob = scope.launch(Dispatchers.IO) {
            while (isActive && !ss.isClosed) {
                val client = try {
                    ss.accept()
                } catch (_: Exception) {
                    break
                }
                launch(Dispatchers.IO) {
                    handleClient(client)
                }
            }
        }
        return port
    }

    fun stop() {
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    private fun handleClient(socket: Socket) {
        val clientIp = socket.inetAddress?.hostAddress.orEmpty()
        try {
            socket.soTimeout = 15_000
            val input = BufferedInputStream(socket.getInputStream())
            val output = socket.getOutputStream()

            val headerBytes = readUntilHeaderEnd(input) ?: return
            val headerText = String(headerBytes, Charsets.UTF_8)
            val lines = headerText.split("\r\n")
            val requestLine = lines.firstOrNull().orEmpty().trim()
            if (requestLine.isEmpty()) return

            val parts = requestLine.split(" ")
            val method = parts.getOrNull(0).orEmpty()
            val path = parts.getOrNull(1).orEmpty()
            val protocol = parts.getOrNull(2).orEmpty()

            val headers = LinkedHashMap<String, String>()
            for (i in 1 until lines.size) {
                val line = lines[i]
                val colon = line.indexOf(':')
                if (colon > 0) {
                    headers[line.substring(0, colon).trim().lowercase(Locale.US)] =
                        line.substring(colon + 1).trim()
                }
            }

            CastDebugLog.lastClientIp = clientIp

            // 1. NVA/1.0 SETUP handshake -> upgrade socket to persistent binary session
            if (method.equals("SETUP", ignoreCase = true) || protocol.startsWith("NVA/", ignoreCase = true)) {
                handleNvaSession(socket, input, output, requestLine, headers, clientIp)
                return
            }

            if (headers["expect"]?.contains("100-continue", ignoreCase = true) == true) {
                output.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray(Charsets.UTF_8))
                output.flush()
            }

            // 2. Standard HTTP / UPnP XML / SOAP / Debug web page
            val contentLength = headers["content-length"]?.toIntOrNull()?.coerceIn(0, 2 * 1024 * 1024) ?: 0
            val bodyBytes = if (contentLength > 0) readExact(input, contentLength) else ByteArray(0)
            val bodyStr = String(bodyBytes, Charsets.UTF_8)

            CastDebugLog.httpRequestCount.incrementAndGet()
            if (!path.startsWith("/debug")) {
                CastDebugLog.log(
                    "HTTP",
                    "$clientIp $method $path (len=$contentLength, soap=${headers["soapaction"].orEmpty()})"
                )
            }

            when {
                path == "/description.xml" -> {
                    val xml = CastXmlTemplates.buildDescriptionXml(
                        friendlyName = friendlyNameProvider(),
                        uuid = uuidProvider(),
                        hostIp = hostIpProvider(),
                        port = boundPort
                    )
                    writeHttpResponse(output, 200, "OK", "text/xml; charset=utf-8", xml)
                }

                path == "/dlna/NirvanaControl.xml" -> {
                    writeHttpResponse(output, 200, "OK", "text/xml; charset=utf-8", CastXmlTemplates.nirvanaScpdXml())
                }

                path == "/dlna/AVTransport.xml" -> {
                    writeHttpResponse(output, 200, "OK", "text/xml; charset=utf-8", CastXmlTemplates.avTransportScpdXml())
                }

                path == "/dlna/RenderingControl.xml" -> {
                    writeHttpResponse(output, 200, "OK", "text/xml; charset=utf-8", CastXmlTemplates.renderingControlScpdXml())
                }

                path == "/dlna/ConnectionManager.xml" -> {
                    writeHttpResponse(output, 200, "OK", "text/xml; charset=utf-8", CastXmlTemplates.connectionManagerScpdXml())
                }

                path.startsWith("/dlna/") && path.endsWith(".xml") -> {
                    writeHttpResponse(output, 200, "OK", "text/xml; charset=utf-8", CastXmlTemplates.minimalScpdXml())
                }

                path == "/debug" || path == "/" -> {
                    writeHttpResponse(output, 200, "OK", "text/html; charset=utf-8", buildDebugHtml())
                }

                path == "/debug.json" -> {
                    writeHttpResponse(output, 200, "OK", "application/json; charset=utf-8", buildDebugJson())
                }

                path == "/debug/clear" -> {
                    CastDebugLog.clear()
                    writeHttpResponse(output, 200, "OK", "application/json; charset=utf-8", """{"ok":true}""")
                }

                method.equals("POST", ignoreCase = true) -> {
                    val soapAction = headers["soapaction"].orEmpty().trim('"')
                    CastDebugLog.log("SOAP", "$path action=$soapAction body=${bodyStr.take(4096)}")
                    val respXml = onSoapAction(path, soapAction, bodyStr, clientIp)
                    writeHttpResponse(output, 200, "OK", "text/xml; charset=utf-8", respXml)
                }

                method.equals("SUBSCRIBE", ignoreCase = true) -> {
                    val sid = "uuid:${UUID.randomUUID()}"
                    val resp = "HTTP/1.1 200 OK\r\n" +
                        "SID: $sid\r\n" +
                        "TIMEOUT: Second-1800\r\n" +
                        "Content-Length: 0\r\n" +
                        "Connection: close\r\n\r\n"
                    output.write(resp.toByteArray(Charsets.UTF_8))
                    output.flush()
                }

                else -> {
                    CastDebugLog.log("HTTP", "未匹配请求: $method $path headers=$headers")
                    writeHttpResponse(output, 200, "OK", "text/plain; charset=utf-8", "OK")
                }
            }
        } catch (e: Exception) {
            CastDebugLog.log("ERR", "TCP($clientIp) 异常: ${e.javaClass.simpleName}: ${e.message}")
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun handleNvaSession(
        socket: Socket,
        input: BufferedInputStream,
        output: OutputStream,
        requestLine: String,
        headers: Map<String, String>,
        clientIp: String
    ) {
        val sessionId = headers["session"]?.takeIf { it.isNotEmpty() } ?: UUID.randomUUID().toString()
        val cseq = headers["cseq"] ?: "1"
        CastDebugLog.nvaSessionCount.incrementAndGet()
        CastDebugLog.activeSessionId = sessionId
        CastDebugLog.log("NVA-IN", "握手 $clientIp: $requestLine | headers=$headers")

        val handshakeResp = buildString {
            append("NVA/1.0 200 OK\r\n")
            append("CSeq: $cseq\r\n")
            append("Session: $sessionId\r\n")
            append("NvaVersion: 1\r\n")
            append("Content-Length: 0\r\n")
            append("\r\n")
        }
        output.write(handshakeResp.toByteArray(Charsets.UTF_8))
        output.flush()
        CastDebugLog.log("NVA-OUT", "握手成功回复 Session=$sessionId")

        // Switch to long-lived timeout for persistent control channel
        socket.soTimeout = 60_000
        val dataIn = DataInputStream(input)
        while (!socket.isClosed) {
            val frame = try {
                NvaCodec.readFrame(dataIn)
            } catch (_: java.net.SocketTimeoutException) {
                continue
            } catch (e: Exception) {
                CastDebugLog.log("NVA-IN", "会话断开($clientIp): ${e.javaClass.simpleName}: ${e.message}")
                break
            } ?: break

            CastDebugLog.nvaFrameCount.incrementAndGet()
            when (frame.opcode) {
                NvaCodec.OP_HEARTBEAT_REQ -> {
                    val pong = NvaCodec.encodeHeartbeatPong(frame.seqId)
                    output.write(pong)
                    output.flush()
                }

                NvaCodec.OP_CLIENT_CMD -> {
                    val action = frame.action
                    val payload = frame.jsonPayload
                    CastDebugLog.lastCommand = action
                    CastDebugLog.log(
                        "NVA-IN",
                        "CMD seq=${frame.seqId} action=$action args=${frame.args} hex=${frame.rawHex}"
                    )
                    val respJson = onNvaCommand(action, payload, clientIp)
                    val respBytes = NvaCodec.encodeResponse(frame.seqId, respJson)
                    output.write(respBytes)
                    output.flush()
                    CastDebugLog.log("NVA-OUT", "RESP seq=${frame.seqId} action=$action body=$respJson")
                }

                else -> {
                    CastDebugLog.log(
                        "NVA-IN",
                        "未知帧 op=0x${frame.opcode.toString(16)} seq=${frame.seqId} hex=${frame.rawHex}"
                    )
                }
            }
        }
        if (CastDebugLog.activeSessionId == sessionId) {
            CastDebugLog.activeSessionId = ""
        }
    }

    private fun readUntilHeaderEnd(input: BufferedInputStream): ByteArray? {
        val out = ByteArrayOutputStream()
        var matched = 0
        while (out.size() < 64 * 1024) {
            val b = input.read()
            if (b < 0) {
                return if (out.size() == 0) null else out.toByteArray()
            }
            out.write(b)
            matched = when (matched) {
                0 -> if (b == '\r'.code) 1 else 0
                1 -> if (b == '\n'.code) 2 else if (b == '\r'.code) 1 else 0
                2 -> if (b == '\r'.code) 3 else 0
                3 -> if (b == '\n'.code) 4 else if (b == '\r'.code) 1 else 0
                else -> 0
            }
            if (matched == 4) break
        }
        return out.toByteArray()
    }

    private fun readExact(input: BufferedInputStream, length: Int): ByteArray {
        val buf = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val n = input.read(buf, offset, length - offset)
            if (n < 0) break
            offset += n
        }
        return if (offset == length) buf else buf.copyOf(offset)
    }

    private fun writeHttpResponse(
        output: OutputStream,
        code: Int,
        reason: String,
        contentType: String,
        body: String
    ) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val header = "HTTP/1.1 $code $reason\r\n" +
            "Content-Type: $contentType\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Access-Control-Allow-Origin: *\r\n" +
            "Connection: close\r\n\r\n"
        output.write(header.toByteArray(Charsets.UTF_8))
        output.write(bytes)
        output.flush()
    }

    private fun buildDebugJson(): String {
        val root = JSONObject()
        root.put("running", CastDebugLog.isRunning)
        root.put("deviceName", CastDebugLog.deviceName)
        root.put("uuid", CastDebugLog.deviceUuid)
        root.put("ip", CastDebugLog.listenIp)
        root.put("port", CastDebugLog.listenPort)
        root.put("ssdpCount", CastDebugLog.ssdpSearchCount.get())
        root.put("httpCount", CastDebugLog.httpRequestCount.get())
        root.put("nvaSessions", CastDebugLog.nvaSessionCount.get())
        root.put("nvaFrames", CastDebugLog.nvaFrameCount.get())
        root.put("lastClientIp", CastDebugLog.lastClientIp)
        root.put("lastCommand", CastDebugLog.lastCommand)
        root.put("lastError", CastDebugLog.lastError)
        val arr = JSONArray()
        CastDebugLog.snapshot().forEach { arr.put(it.formatted()) }
        root.put("logs", arr)
        return root.toString()
    }

    private fun buildDebugHtml(): String = """<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="utf-8"/>
<meta name="viewport" content="width=device-width,initial-scale=1"/>
<title>BBLL Revive 哔哩必连调试台</title>
<style>
  body{background:#16181f;color:#e8eaf0;font-family:monospace;margin:16px;}
  h2{color:#fb7299;margin:0 0 8px 0;}
  .card{background:#222530;border-radius:8px;padding:12px;margin-bottom:12px;line-height:1.6;}
  button{background:#fb7299;color:#fff;border:none;border-radius:6px;padding:8px 14px;margin-right:8px;cursor:pointer;font-size:14px;}
  button.sec{background:#3a3f52;}
  pre{background:#0f1117;padding:12px;border-radius:8px;overflow:auto;max-height:70vh;white-space:pre-wrap;word-break:break-all;font-size:12px;line-height:1.5;}
</style>
</head>
<body>
  <h2>BBLL Revive 哔哩必连投屏调试台</h2>
  <div class="card" id="status">加载中...</div>
  <div style="margin-bottom:10px;">
    <button onclick="refresh()">立即刷新</button>
    <button class="sec" onclick="copyLogs()">复制全部日志</button>
    <button class="sec" onclick="clearLogs()">清空日志</button>
  </div>
  <pre id="logs"></pre>
<script>
let lastText = '';
async function refresh(){
  try{
    const r = await fetch('/debug.json');
    const d = await r.json();
    document.getElementById('status').innerText =
      '状态: ' + (d.running ? '运行中' : '已停止') +
      ' | 设备名: ' + d.deviceName +
      ' | 监听: http://' + d.ip + ':' + d.port + '\n' +
      '统计: SSDP=' + d.ssdpCount + ' HTTP=' + d.httpCount + ' NVA会话=' + d.nvaSessions + ' 帧=' + d.nvaFrames + '\n' +
      '最近客户端: ' + (d.lastClientIp || '-') + ' | 最近指令: ' + (d.lastCommand || '-') +
      (d.lastError ? ('\n最近错误: ' + d.lastError) : '');
    lastText = (d.logs || []).join('\n');
    const pre = document.getElementById('logs');
    pre.innerText = lastText || '(暂无日志，请在手机B站点击投屏触发)';
    pre.scrollTop = pre.scrollHeight;
  }catch(e){
    document.getElementById('status').innerText = '刷新失败: ' + e;
  }
}
async function copyLogs(){
  try{ await navigator.clipboard.writeText(lastText); alert('已复制日志'); }
  catch(e){ prompt('请手动复制:', lastText); }
}
async function clearLogs(){
  await fetch('/debug/clear');
  refresh();
}
refresh();
setInterval(refresh, 2000);
</script>
</body>
</html>"""
}
