package tv.bbll.revive.fix;

import android.content.Context;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.WeakHashMap;

/* JADX INFO: loaded from: classes3.dex */
public final class HighEnergyProgressBridge {
    private static final int CACHE_SIZE = 12;
    private static final int CONNECT_TIMEOUT_MS = 3500;
    private static final String ENDPOINT = "https://bvc.bilivideo.com/pbp/data?cid=";
    private static final int POLL_INTERVAL_MS = 500;
    private static final String PREFS_NAME = "BLBL";
    private static final String PREF_ENABLED = "showHighEnergyProgress";
    private static final int READ_TIMEOUT_MS = 4500;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final boolean DEFAULT_ENABLED = true;
    private static final Map<Long, float[]> CACHE = Collections.synchronizedMap(new LinkedHashMap<Long, float[]>(16, 0.75f, DEFAULT_ENABLED) { // from class: tv.bbll.revive.fix.HighEnergyProgressBridge.1
        @Override // java.util.LinkedHashMap
        protected boolean removeEldestEntry(Map.Entry<Long, float[]> entry) {
            if (size() > 12) {
                return HighEnergyProgressBridge.DEFAULT_ENABLED;
            }
            return false;
        }
    });
    private static final Map<View, Session> SESSIONS = Collections.synchronizedMap(new WeakHashMap());

    private HighEnergyProgressBridge() {
    }

    public static void attach(View view, Object obj) {
        if (view == null || obj == null) {
            return;
        }
        synchronized (SESSIONS) {
            if (SESSIONS.containsKey(view)) {
                return;
            }
            View viewFind = find(view, "high_energy_progress");
            View viewFind2 = find(view, "exo_progress");
            if (!(viewFind instanceof HighEnergyProgressView) || viewFind2 == null) {
                return;
            }
            Session session = new Session(view, obj, (HighEnergyProgressView) viewFind, viewFind2);
            SESSIONS.put(view, session);
            view.addOnAttachStateChangeListener(session);
            session.addPreDrawListener();
            view.post(session.poll);
        }
    }

    private static final class Session implements View.OnAttachStateChangeListener, ViewTreeObserver.OnPreDrawListener {
        final int chartHeight;
        long currentCid;
        float[] currentValues;
        final HighEnergyProgressView curve;
        final Object fragment;
        final int originalProgressHeight;
        final Runnable poll;
        boolean preDrawListenerAdded;
        final View progress;
        int requestToken;
        final View root;
        final Rect visibleRect = new Rect();
        boolean active = HighEnergyProgressBridge.DEFAULT_ENABLED;

        Session(View view, Object obj, HighEnergyProgressView highEnergyProgressView, View view2) {
            this.root = view;
            this.fragment = obj;
            this.curve = highEnergyProgressView;
            this.progress = view2;
            ViewGroup.LayoutParams layoutParams = view2.getLayoutParams();
            this.originalProgressHeight = layoutParams == null ? -2 : layoutParams.height;
            this.chartHeight = HighEnergyProgressBridge.resolveDimension(view, "px40", HighEnergyProgressBridge.dp(view.getContext(), 40));
            this.poll = new Runnable() { // from class: tv.bbll.revive.fix.HighEnergyProgressBridge.Session.1
                @Override // java.lang.Runnable
                public void run() {
                    Session.this.tick();
                }
            };
        }

        void tick() {
            if (this.active) {
                if (HighEnergyProgressBridge.isEnabled(this.root.getContext())) {
                    long cid = HighEnergyProgressBridge.readCid(this.fragment);
                    if (cid != this.currentCid) {
                        this.currentCid = cid;
                        int i4 = this.requestToken + 1;
                        this.requestToken = i4;
                        resetCurve();
                        if (cid > 0) {
                            float[] fArrCached = HighEnergyProgressBridge.cached(cid);
                            if (fArrCached == null) {
                                HighEnergyProgressBridge.request(cid, i4, this);
                            } else {
                                applyIfCurrent(cid, i4, fArrCached);
                            }
                        }
                    } else {
                        syncCurveVisibility();
                    }
                    this.root.postDelayed(this.poll, 500L);
                    return;
                }
                if (this.currentCid != 0) {
                    this.currentCid = 0L;
                    this.requestToken++;
                }
                resetCurve();
                this.root.postDelayed(this.poll, 500L);
            }
        }

        void applyIfCurrent(long j7, int i4, float[] fArr) {
            if (!this.active || j7 != this.currentCid || i4 != this.requestToken || !HighEnergyProgressBridge.isEnabled(this.root.getContext())) {
                return;
            }
            if (fArr == null || fArr.length < 2) {
                resetCurve();
                return;
            }
            this.currentValues = fArr;
            this.curve.setData(fArr);
            HighEnergyProgressBridge.setHeight(this.curve, this.chartHeight);
            syncCurveVisibility();
        }

        void resetCurve() {
            this.currentValues = null;
            this.curve.clearData();
            this.curve.setVisibility(8);
            HighEnergyProgressBridge.setHeight(this.progress, this.originalProgressHeight);
        }

        void syncCurveVisibility() {
            boolean show = this.currentValues != null && this.currentValues.length >= 2 && HighEnergyProgressBridge.isEffectivelyVisible(this.progress, this.visibleRect);
            int i4 = show ? 0 : 8;
            if (this.curve.getVisibility() != i4) {
                this.curve.setVisibility(i4);
            }
        }

        void addPreDrawListener() {
            ViewTreeObserver viewTreeObserver = this.root.getViewTreeObserver();
            if (!this.preDrawListenerAdded && viewTreeObserver != null && viewTreeObserver.isAlive()) {
                viewTreeObserver.addOnPreDrawListener(this);
                this.preDrawListenerAdded = HighEnergyProgressBridge.DEFAULT_ENABLED;
            }
        }

        void removePreDrawListener(View view) {
            ViewTreeObserver viewTreeObserver = view.getViewTreeObserver();
            if (this.preDrawListenerAdded && viewTreeObserver != null && viewTreeObserver.isAlive()) {
                viewTreeObserver.removeOnPreDrawListener(this);
            }
            this.preDrawListenerAdded = false;
        }

        @Override // android.view.ViewTreeObserver.OnPreDrawListener
        public boolean onPreDraw() {
            if (this.active) {
                syncCurveVisibility();
                return HighEnergyProgressBridge.DEFAULT_ENABLED;
            }
            return HighEnergyProgressBridge.DEFAULT_ENABLED;
        }

        @Override // android.view.View.OnAttachStateChangeListener
        public void onViewAttachedToWindow(View view) {
            if (!this.active) {
                this.active = HighEnergyProgressBridge.DEFAULT_ENABLED;
                addPreDrawListener();
                view.post(this.poll);
            }
        }

        @Override // android.view.View.OnAttachStateChangeListener
        public void onViewDetachedFromWindow(View view) {
            this.active = false;
            this.requestToken++;
            view.removeCallbacks(this.poll);
            removePreDrawListener(view);
            resetCurve();
            HighEnergyProgressBridge.SESSIONS.remove(view);
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public static void request(final long j7, final int i4, final Session session) {
        new Thread(new Runnable() { // from class: tv.bbll.revive.fix.HighEnergyProgressBridge.2
            @Override // java.lang.Runnable
            public void run() {
                HighEnergyProgressBridge.CACHE.put(Long.valueOf(j7), HighEnergyProgressBridge.fetch(j7));
                HighEnergyProgressBridge.MAIN.post(new Runnable() { // from class: tv.bbll.revive.fix.HighEnergyProgressBridge.2.1
                    @Override // java.lang.Runnable
                    public void run() {
                        session.applyIfCurrent(j7, i4, HighEnergyProgressBridge.cached(j7));
                    }
                });
            }
        }, "BBLLHighEnergy-" + j7).start();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public static float[] fetch(long j7) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(ENDPOINT + j7).openConnection();
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestMethod("GET");
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 BBLL-fix/1.4");
            int responseCode = conn.getResponseCode();
            if (responseCode >= 200 && responseCode < 300) {
                return HighEnergyProgressData.parseAndNormalize(readAll(conn.getInputStream()));
            }
            return new float[0];
        } catch (Exception e) {
            return new float[0];
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private static String readAll(InputStream inputStream) throws Exception {
        BufferedReader bufferedReader = new BufferedReader(new InputStreamReader(inputStream, "UTF-8"));
        StringBuilder sb = new StringBuilder();
        do {
            String line = bufferedReader.readLine();
            if (line != null) {
                sb.append(line);
            } else {
                bufferedReader.close();
                return sb.toString();
            }
        } while (sb.length() <= 1048576);
        throw new IllegalStateException("PBP response too large");
    }

    /* JADX INFO: Access modifiers changed from: private */
    public static float[] cached(long j7) {
        float[] fArr;
        synchronized (CACHE) {
            fArr = CACHE.containsKey(Long.valueOf(j7)) ? CACHE.get(Long.valueOf(j7)) : null;
        }
        return fArr;
    }

    /* JADX INFO: Access modifiers changed from: private */
    public static boolean isEnabled(Context context) {
        return context.getSharedPreferences(PREFS_NAME, 0).getBoolean(PREF_ENABLED, DEFAULT_ENABLED);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public static long readCid(Object obj) {
        try {
            Object field = readField(obj, "G0");
            Object field2 = field == null ? null : readField(field, "b");
            if (field2 == null) {
                return 0L;
            }
            Object objInvoke = field2.getClass().getMethod("getCid", new Class[0]).invoke(field2, new Object[0]);
            if (objInvoke instanceof Number) {
                return ((Number) objInvoke).longValue();
            }
            return 0L;
        } catch (Exception e) {
            return 0L;
        }
    }

    private static Object readField(Object obj, String str) throws Exception {
        for (Class<?> superclass = obj.getClass(); superclass != null; superclass = superclass.getSuperclass()) {
            try {
                Field declaredField = superclass.getDeclaredField(str);
                declaredField.setAccessible(DEFAULT_ENABLED);
                return declaredField.get(obj);
            } catch (NoSuchFieldException e) {
            }
        }
        return null;
    }

    private static View find(View view, String str) {
        int identifier = view.getResources().getIdentifier(str, "id", view.getContext().getPackageName());
        if (identifier == 0) {
            return null;
        }
        return view.findViewById(identifier);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public static int resolveDimension(View view, String str, int i4) {
        int identifier = view.getResources().getIdentifier(str, "dimen", view.getContext().getPackageName());
        return identifier == 0 ? i4 : view.getResources().getDimensionPixelSize(identifier);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public static int dp(Context context, int i4) {
        return Math.round(i4 * context.getResources().getDisplayMetrics().density);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public static void setHeight(View view, int i4) {
        ViewGroup.LayoutParams layoutParams = view.getLayoutParams();
        if (layoutParams != null && layoutParams.height != i4) {
            layoutParams.height = i4;
            view.setLayoutParams(layoutParams);
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public static boolean isEffectivelyVisible(View view, Rect rect) {
        View view2 = view;
        while (view2 != null) {
            if (view2.getVisibility() != 0 || view2.getAlpha() <= 0.01f) {
                return false;
            }
            Object parent = view2.getParent();
            view2 = parent instanceof View ? (View) parent : null;
        }
        rect.setEmpty();
        if (!view.getGlobalVisibleRect(rect) || rect.width() <= 1 || rect.height() <= 1) {
            return false;
        }
        return DEFAULT_ENABLED;
    }
}
