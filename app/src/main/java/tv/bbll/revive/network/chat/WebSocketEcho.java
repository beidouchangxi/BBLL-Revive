package tv.bbll.revive.network.chat;

import android.os.Handler;
import android.os.Looper;
import tv.bbll.revive.model.dm.DmModel;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import java.util.zip.InflaterInputStream;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okio.ByteString;
import org.json.JSONArray;
import org.json.JSONObject;

public class WebSocketEcho extends WebSocketListener {
    private OkHttpClient client;
    private boolean ownsClient = true;
    private Handler handler;
    private Runnable heartBeatRunnable;
    private OnDmListener onDmListener;
    private WebSocket wSocket;
    private String token = "";
    private String buvid = "";
    private Long roomId = 0L;
    private Long userId = 0L;

    public static WebSocketEcho build(String url, String token, Long roomId, Long userId) {
        return build(url, token, roomId, userId, "");
    }

    public static WebSocketEcho build(String url, String token, Long roomId, Long userId, String buvid) {
        return build(url, token, roomId, userId, buvid, null);
    }

    public static WebSocketEcho build(String url, String token, Long roomId, Long userId, String buvid, OkHttpClient sharedClient) {
        WebSocketEcho echo = new WebSocketEcho();
        echo.buvid = buvid != null ? buvid : "";
        echo.run(url, token != null ? token : "", roomId, userId, sharedClient);
        return echo;
    }

    private ByteString buildData(String payload, int operation) {
        byte[] bytes = payload.getBytes(StandardCharsets.UTF_8);
        int length = bytes.length + 16;
        byte[] header = buildHeader(length, (short) 16, (short) 1, operation, 1);
        byte[] packet = new byte[length];
        System.arraycopy(header, 0, packet, 0, header.length);
        System.arraycopy(bytes, 0, packet, header.length, bytes.length);
        return ByteString.of(packet);
    }

    private byte[] buildHeader(int totalLen, short headerLen, short protoVer, int operation, int seq) {
        return new byte[]{
            (byte) (totalLen >> 24), (byte) (totalLen >> 16), (byte) (totalLen >> 8), (byte) totalLen,
            (byte) (headerLen >> 8), (byte) headerLen,
            (byte) (protoVer >> 8), (byte) protoVer,
            (byte) (operation >> 24), (byte) (operation >> 16), (byte) (operation >> 8), (byte) operation,
            (byte) (seq >> 24), (byte) (seq >> 16), (byte) (seq >> 8), (byte) seq
        };
    }

    private int readIntBE(byte[] buf, int off) {
        return ((buf[off] & 0xFF) << 24)
            | ((buf[off + 1] & 0xFF) << 16)
            | ((buf[off + 2] & 0xFF) << 8)
            | (buf[off + 3] & 0xFF);
    }

    private int readShortBE(byte[] buf, int off) {
        return ((buf[off] & 0xFF) << 8) | (buf[off + 1] & 0xFF);
    }

    private byte[] zlibDecompress(byte[] input) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (InflaterInputStream iis = new InflaterInputStream(new ByteArrayInputStream(input))) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = iis.read(buf)) >= 0) {
                baos.write(buf, 0, n);
            }
        }
        return baos.toByteArray();
    }

    private void parseFrame(byte[] data) {
        int offset = 0;
        while (offset + 16 <= data.length) {
            int packetLen = readIntBE(data, offset);
            int headerLen = readShortBE(data, offset + 4);
            int protoVer = readShortBE(data, offset + 6);
            int operation = readIntBE(data, offset + 8);
            if (packetLen < 16 || offset + packetLen > data.length) {
                break;
            }
            int bodyLen = packetLen - headerLen;
            if (bodyLen > 0) {
                byte[] body = new byte[bodyLen];
                System.arraycopy(data, offset + headerLen, body, 0, bodyLen);
                if (protoVer == 2) {
                    try {
                        byte[] decompressed = zlibDecompress(body);
                        parseFrame(decompressed);
                    } catch (Exception e) {
                        e.printStackTrace();
                    }
                } else if (operation == 8) {
                    // Auth succeeded -> start 30s heartbeat
                    Handler h = this.handler;
                    Runnable r = this.heartBeatRunnable;
                    if (h != null && r != null) {
                        h.removeCallbacks(r);
                        h.postDelayed(r, 1000L);
                    }
                } else if (operation == 5) {
                    handleJsonMessage(new String(body, StandardCharsets.UTF_8));
                }
            }
            offset += packetLen;
        }
    }

    private void handleJsonMessage(String jsonStr) {
        try {
            JSONObject obj = new JSONObject(jsonStr);
            String cmd = obj.optString("cmd", "");
            if (cmd.startsWith("DANMU_MSG")) {
                JSONArray info = obj.optJSONArray("info");
                if (info == null || info.length() < 2) return;
                String content = info.optString(1, "");
                if (content.isEmpty()) return;
                int color = 0xFFFFFF;
                JSONArray meta = info.optJSONArray(0);
                if (meta != null && meta.length() > 3) {
                    int c = meta.optInt(3, 0xFFFFFF);
                    if (c > 0) color = c;
                }
                final DmModel dm = new DmModel();
                dm.setContent(content);
                dm.setColor(color);
                final OnDmListener listener = this.onDmListener;
                final Handler h = this.handler;
                if (listener != null && h != null) {
                    h.post(() -> listener.onDmReceived(dm));
                }
            }
        } catch (Exception ignored) {
        }
    }

    private void run(String url, String token, Long roomId, Long userId, OkHttpClient sharedClient) {
        this.token = token;
        this.roomId = roomId;
        this.userId = userId;
        if (sharedClient != null) {
            this.client = sharedClient.newBuilder()
                .readTimeout(0L, TimeUnit.MILLISECONDS)
                .build();
            this.ownsClient = false;
        } else {
            this.client = new OkHttpClient.Builder()
                .readTimeout(0L, TimeUnit.MILLISECONDS)
                .build();
            this.ownsClient = true;
        }
        Request.Builder reqBuilder = new Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36")
            .header("Origin", "https://live.bilibili.com");
        if (!this.buvid.isEmpty()) {
            reqBuilder.header("Cookie", "buvid3=" + this.buvid);
        }
        Request request = reqBuilder.build();
        this.handler = new Handler(Looper.getMainLooper());
        this.heartBeatRunnable = () -> {
            if (this.wSocket != null) {
                this.wSocket.send(buildData("[object Object]", 2));
                if (this.handler != null) {
                    this.handler.postDelayed(this.heartBeatRunnable, 30000L);
                }
            }
        };
        this.wSocket = this.client.newWebSocket(request, this);
    }

    @Override
    public void onClosing(WebSocket webSocket, int code, String reason) {
        webSocket.close(1000, null);
    }

    @Override
    public void onFailure(WebSocket webSocket, Throwable t, Response response) {
        t.printStackTrace();
    }

    @Override
    public void onMessage(WebSocket webSocket, String text) {
        handleJsonMessage(text);
    }

    @Override
    public void onMessage(WebSocket webSocket, ByteString bytes) {
        try {
            parseFrame(bytes.toByteArray());
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    @Override
    public void onOpen(WebSocket webSocket, Response response) {
        try {
            JSONObject auth = new JSONObject();
            long effectiveUid = (!this.token.isEmpty() && this.userId != null) ? this.userId : 0L;
            auth.put("uid", effectiveUid);
            auth.put("roomid", this.roomId != null ? this.roomId : 0L);
            auth.put("protover", 2);
            auth.put("platform", "web");
            auth.put("type", 2);
            if (!this.buvid.isEmpty()) {
                auth.put("buvid", this.buvid);
            }
            if (!this.token.isEmpty()) {
                auth.put("key", this.token);
            }
            webSocket.send(buildData(auth.toString(), 7));
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    public void release() {
        if (this.client != null && this.ownsClient) {
            this.client.dispatcher().executorService().shutdown();
        }
        if (this.handler != null && this.heartBeatRunnable != null) {
            this.handler.removeCallbacks(this.heartBeatRunnable);
        }
        this.onDmListener = null;
        this.handler = null;
        this.heartBeatRunnable = null;
        if (this.wSocket != null) {
            this.wSocket.close(1000, "Goodbye");
            this.wSocket = null;
        }
    }

    public void setOnDmListener(OnDmListener listener) {
        this.onDmListener = listener;
    }
}
