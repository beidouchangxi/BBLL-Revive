package com.xx.blbl.network.chat;

import android.os.Handler;
import android.os.Looper;
import com.google.gson.Gson;
import com.xx.blbl.model.dm.DmModel;
import com.xx.blbl.model.live.ChatAuthModel;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import java.util.zip.GZIPInputStream;
import java.util.zip.InflaterInputStream;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okio.ByteString;

public class WebSocketEcho extends WebSocketListener {
    private OkHttpClient client;
    private Handler handler;
    private Runnable heartBeatRunnable;
    private OnDmListener onDmListener;
    private WebSocket wSocket;
    private String token = "";
    private Long roomId = 0L;
    private Long userId = 0L;

    public static WebSocketEcho build(String url, String token, Long roomId, Long userId) {
        WebSocketEcho echo = new WebSocketEcho();
        echo.run(url, token, roomId, userId);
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

    private String parseData(ByteString byteString) {
        byte[] bytes = byteString.toByteArray();
        if (bytes.length <= 16) {
            return "";
        }
        int protoVer = ((bytes[6] & 0xFF) << 8) | (bytes[7] & 0xFF);
        byte[] body = new byte[bytes.length - 16];
        System.arraycopy(bytes, 16, body, 0, body.length);
        try {
            if (protoVer == 2) {
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(new InflaterInputStream(new ByteArrayInputStream(body)), StandardCharsets.UTF_8))) {
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = reader.readLine()) != null) {
                        sb.append(line);
                    }
                    String s = sb.toString();
                    int idx = s.indexOf('{');
                    return idx >= 0 ? s.substring(idx) : s;
                } catch (IOException ignored) {
                    try (BufferedReader reader = new BufferedReader(
                            new InputStreamReader(new GZIPInputStream(new ByteArrayInputStream(body)), StandardCharsets.UTF_8))) {
                        StringBuilder sb = new StringBuilder();
                        String line;
                        while ((line = reader.readLine()) != null) {
                            sb.append(line);
                        }
                        String s = sb.toString();
                        int idx = s.indexOf('{');
                        return idx >= 0 ? s.substring(idx) : s;
                    }
                }
            }
            return new String(body, StandardCharsets.UTF_8);
        } catch (Exception e) {
            e.printStackTrace();
            return "";
        }
    }

    private void run(String url, String token, Long roomId, Long userId) {
        this.token = token;
        this.roomId = roomId;
        this.userId = userId;
        this.client = new OkHttpClient.Builder()
            .readTimeout(0L, TimeUnit.MILLISECONDS)
            .build();
        Request request = new Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/116.0.0.0 Safari/537.36")
            .header("Origin", "https://live.bilibili.com")
            .build();
        this.wSocket = this.client.newWebSocket(request, this);
        this.handler = new Handler(Looper.getMainLooper());
        this.heartBeatRunnable = () -> {
            if (this.wSocket != null) {
                this.wSocket.send(buildData("[object Object]", 2));
                if (this.handler != null) {
                    this.handler.postDelayed(this.heartBeatRunnable, 30000L);
                }
            }
        };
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
    }

    @Override
    public void onMessage(WebSocket webSocket, ByteString bytes) {
        try {
            String data = parseData(bytes);
            if (data.contains("{\"code\":0}")) {
                if (this.handler != null) {
                    this.handler.postDelayed(this.heartBeatRunnable, 100L);
                }
                return;
            }
            if (data.contains("DANMU_MSG")) {
                int contentIdx = data.indexOf("content\\\":\\\"");
                if (contentIdx >= 0) {
                    int end = data.indexOf('"', contentIdx + 14);
                    String content = end > contentIdx + 12 ? data.substring(contentIdx + 12, end - 1) : "";
                    int color = 0xFFFFFF;
                    int colorIdx = data.indexOf("color\\\":");
                    if (colorIdx >= 0) {
                        int cEnd = data.indexOf('"', colorIdx + 7);
                        if (cEnd > colorIdx + 8) {
                            color = Integer.parseInt(data.substring(colorIdx + 8, cEnd - 2));
                        }
                    }
                    if (this.onDmListener != null) {
                        DmModel dmModel = new DmModel();
                        dmModel.setContent(content);
                        dmModel.setColor(color);
                        this.onDmListener.onDmReceived(dmModel);
                    }
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    @Override
    public void onOpen(WebSocket webSocket, Response response) {
        ChatAuthModel auth = new ChatAuthModel();
        auth.setRoomid(this.roomId);
        auth.setKey(this.token);
        auth.setUid(this.userId);
        webSocket.send(buildData(new Gson().toJson(auth), 7));
    }

    public void release() {
        if (this.client != null) {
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
