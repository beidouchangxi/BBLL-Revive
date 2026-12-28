package tv.bbll.revive.fix;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.Arrays;

public final class HighEnergyProgressData {
    private static final int CONTRAST_MIN_POSITIVE_SAMPLES = 20;
    private static final double CURVE_GAMMA = 0.72d;
    private static final float[] EMPTY = new float[0];
    private static final double PEAK_CLIP_PERCENTILE = 0.95d;

    private HighEnergyProgressData() {
    }

    public static float[] parseAndNormalize(String str) {
        if (str == null || str.trim().isEmpty()) {
            return EMPTY;
        }
        try {
            JsonElement parsed = JsonParser.parseString(str);
            if (!parsed.isJsonObject()) {
                return EMPTY;
            }
            JsonArray samples = extractDefaultEvents(parsed.getAsJsonObject());
            if (samples != null && samples.size() != 0) {
                double[] dArr = new double[samples.size()];
                for (int i4 = 0; i4 < samples.size(); i4++) {
                    double d = 0.0d;
                    JsonElement el = samples.get(i4);
                    if (el != null && el.isJsonPrimitive() && el.getAsJsonPrimitive().isNumber()) {
                        double value = el.getAsDouble();
                        if (isFinite(value) && value > 0.0d) {
                            d = value;
                        }
                    }
                    dArr[i4] = d;
                }
                return normalize(dArr);
            }
            return EMPTY;
        } catch (Exception e) {
            return EMPTY;
        }
    }

    private static JsonArray extractDefaultEvents(JsonObject root) {
        // Legacy format: { "events": { "default": [...] } }
        JsonArray direct = extractEventsDefault(root);
        if (direct != null) {
            return direct;
        }
        // Current r=loader format: { "modules": [ { "name": "pbp", "params": { "data": { "events": { "default": [...] } } } } ] }
        JsonElement modulesEl = root.get("modules");
        if (modulesEl == null || !modulesEl.isJsonArray()) {
            return null;
        }
        JsonArray modules = modulesEl.getAsJsonArray();
        JsonArray fallback = null;
        for (int i = 0; i < modules.size(); i++) {
            JsonElement item = modules.get(i);
            if (item == null || !item.isJsonObject()) {
                continue;
            }
            JsonObject moduleObj = item.getAsJsonObject();
            JsonObject paramsObj = asJsonObject(moduleObj.get("params"));
            JsonObject dataObj = paramsObj == null ? null : asJsonObject(paramsObj.get("data"));
            JsonArray arr = dataObj == null ? null : extractEventsDefault(dataObj);
            if (arr == null) {
                continue;
            }
            JsonElement nameEl = moduleObj.get("name");
            if (nameEl != null && nameEl.isJsonPrimitive() && "pbp".equals(nameEl.getAsString())) {
                return arr;
            }
            if (fallback == null) {
                fallback = arr;
            }
        }
        return fallback;
    }

    private static JsonArray extractEventsDefault(JsonObject container) {
        JsonObject eventsObj = asJsonObject(container.get("events"));
        if (eventsObj == null) {
            return null;
        }
        JsonElement defaultEl = eventsObj.get("default");
        return (defaultEl != null && defaultEl.isJsonArray()) ? defaultEl.getAsJsonArray() : null;
    }

    private static JsonObject asJsonObject(JsonElement el) {
        return (el != null && el.isJsonObject()) ? el.getAsJsonObject() : null;
    }

    public static float[] normalize(double[] dArr) {
        if (dArr == null || dArr.length == 0) {
            return EMPTY;
        }
        int length = dArr.length;
        double[] dArr2 = new double[length];
        int i4 = 0;
        for (int i7 = 0; i7 < dArr.length; i7++) {
            double d = dArr[i7];
            if (isFinite(d) && d > 0.0d) {
                dArr2[i7] = d;
                i4++;
            }
        }
        if (i4 == 0) {
            return EMPTY;
        }
        double[] dArr3 = new double[i4];
        double dMax = 0.0d;
        int i8 = 0;
        for (int i9 = 0; i9 < length; i9++) {
            double d5 = dArr2[i9];
            dMax = Math.max(dMax, d5);
            if (d5 > 0.0d) {
                dArr3[i8] = d5;
                i8++;
            }
        }
        if (dMax <= 0.0d) {
            return EMPTY;
        }
        if (i4 >= 20) {
            Arrays.sort(dArr3);
            double dPercentile = percentile(dArr3, PEAK_CLIP_PERCENTILE);
            if (dPercentile > 0.0d) {
                dMax = dPercentile;
            }
        }
        double[] dArr4 = new double[length];
        for (int i10 = 0; i10 < length; i10++) {
            dArr4[i10] = Math.pow(Math.max(0.0d, Math.min(1.0d, dArr2[i10] / dMax)), CURVE_GAMMA);
        }
        return smooth(dArr4);
    }

    private static float[] smooth(double[] dArr) {
        float[] fArr = new float[dArr.length];
        for (int i4 = 0; i4 < dArr.length; i4++) {
            double d = 0.0d;
            double d5 = 0.0d;
            for (int i7 = -2; i7 <= 2; i7++) {
                double d7 = 1.0d;
                int i8 = i4 + i7;
                if (i8 >= 0 && i8 < dArr.length) {
                    if (i7 == 0) {
                        d7 = 3.0d;
                    } else if (Math.abs(i7) == 1) {
                        d7 = 2.0d;
                    }
                    d += dArr[i8] * d7;
                    d5 += d7;
                }
            }
            fArr[i4] = (float) Math.max(0.0d, Math.min(1.0d, d / d5));
        }
        return fArr;
    }

    private static double percentile(double[] dArr, double d) {
        if (dArr.length == 0) {
            return 0.0d;
        }
        return dArr[Math.max(0, Math.min(dArr.length - 1, (int) Math.round(((double) (dArr.length - 1)) * d)))];
    }

    private static boolean isFinite(double d) {
        return (Double.isNaN(d) || Double.isInfinite(d)) ? false : true;
    }
}
