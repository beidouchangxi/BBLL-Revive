package tv.bbll.revive.network;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
import kotlin.jvm.internal.Intrinsics;

public final class WbiGenerator {
    private final int[] mixinKeyEncTab = {
        46, 47, 18, 2, 53, 8, 23, 32, 15, 50, 10, 31, 58, 3, 45, 35,
        27, 43, 5, 49, 33, 9, 42, 19, 29, 28, 14, 39, 12, 38, 41, 13,
        37, 48, 7, 16, 24, 55, 40, 61, 26, 17, 0, 1, 60, 51, 30, 4,
        22, 25, 54, 21, 56, 59, 6, 63, 57, 62, 11, 36, 20, 34, 44, 52
    };

    private String filterStr(String str) throws UnsupportedEncodingException {
        String decoded = URLDecoder.decode(str, "utf-8");
        return decoded
            .replace("!", "")
            .replace("'", "")
            .replace("(", "")
            .replace(")", "")
            .replace("*", "")
            .replace(",", "")
            .replace(".", "");
    }

    private String getMixinKey(String str) {
        StringBuilder sb = new StringBuilder();
        for (int idx : this.mixinKeyEncTab) {
            sb.append(str.charAt(idx));
        }
        return sb.substring(0, 32);
    }

    public final Map<String, String> generatorWbi(HashMap<String, String> params, String imgKey, String subKey) {
        Intrinsics.checkNotNullParameter(params, "params");
        Intrinsics.checkNotNullParameter(imgKey, "imgKey");
        Intrinsics.checkNotNullParameter(subKey, "subKey");
        if (imgKey != null && !imgKey.isEmpty() && subKey != null && !subKey.isEmpty() && (imgKey.length() + subKey.length()) >= 64 && !params.isEmpty()) {
            String mixinKey = getMixinKey(imgKey.concat(subKey));
            long wts = new Date().getTime() / 1000L;
            TreeMap<String, String> sorted = new TreeMap<>(params);
            StringBuilder query = new StringBuilder();
            for (Map.Entry<String, String> entry : sorted.entrySet()) {
                try {
                    String filtered = filterStr(entry.getValue());
                    params.put(entry.getKey(), filtered);
                    query.append(entry.getKey()).append('=').append(filtered).append('&');
                } catch (UnsupportedEncodingException e) {
                    e.printStackTrace();
                }
            }
            String wRid = MD5Util.md5(query.toString() + "wts=" + wts + mixinKey);
            params.put("wts", String.valueOf(wts));
            params.put("w_rid", wRid);
        }
        return params;
    }
}
