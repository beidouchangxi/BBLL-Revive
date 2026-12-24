package tv.bbll.revive.fix;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.lang.reflect.Field;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/* JADX INFO: loaded from: classes3.dex */
public final class SkipIntroOutroBridge {
    private static final boolean DEFAULT_ENABLED = true;
    private static final long DURATION_TOLERANCE_MS = 10000;
    private static final long MIN_REMAINING_MS = 3500;
    private static final long PLAY_INFO_STABLE_MS = 1500;
    private static final long POLL_INTERVAL_MS = 250;
    private static final String PREFS_NAME = "BLBL";
    private static final String PREF_ENABLED = "skipIntroOutro";
    private static final long PROMPT_DURATION_MS = 3000;
    private static final String SETTING_TITLE = "自动跳过片头片尾";
    private static final long SUCCESS_DURATION_MS = 800;
    private static final String TYPE_ED = "CLIP_TYPE_ED";
    private static final String TYPE_OP = "CLIP_TYPE_OP";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Map<View, Session> SESSIONS = Collections.synchronizedMap(new WeakHashMap());

    private SkipIntroOutroBridge() {
    }

    public static void attach(View view, Object obj) {
        if (view == null || obj == null || !(view instanceof ViewGroup)) {
            return;
        }
        synchronized (SESSIONS) {
            if (SESSIONS.containsKey(view)) {
                return;
            }
            Session session = new Session(view, obj);
            SESSIONS.put(view, session);
            view.addOnAttachStateChangeListener(session);
            view.post(session.poll);
        }
    }

    public static boolean cancelIfPending(View view) {
        Session session;
        if (view == null || (session = SESSIONS.get(view)) == null || !session.cancelPending(DEFAULT_ENABLED)) {
            return false;
        }
        return DEFAULT_ENABLED;
    }

    public static boolean isEnabled(Context context) {
        return context == null ? DEFAULT_ENABLED : context.getSharedPreferences(PREFS_NAME, 0).getBoolean(PREF_ENABLED, DEFAULT_ENABLED);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public static void setEnabled(Context context, boolean z7) {
        if (context == null) {
            return;
        }
        context.getSharedPreferences(PREFS_NAME, 0).edit().putBoolean(PREF_ENABLED, z7).apply();
    }

    private static final class Session implements View.OnAttachStateChangeListener {
        long currentCid;
        Object currentPlayInfo;
        Runnable focusPrompt;
        final Object fragment;
        Runnable hideAfterSuccess;
        SkipSegment pending;
        String pendingKey;
        Object pendingPlayer;
        Runnable pendingSkip;
        long playInfoStableSinceMs;
        View previousFocus;
        SkipPromptView prompt;
        int remainingSeconds;
        final View root;
        final Set<String> handled = new HashSet();
        boolean active = SkipIntroOutroBridge.DEFAULT_ENABLED;
        final Runnable poll = new Runnable() { // from class: tv.bbll.revive.fix.SkipIntroOutroBridge.Session.1
            @Override // java.lang.Runnable
            public void run() {
                Session.this.tick();
            }
        };

        Session(View view, Object obj) {
            this.root = view;
            this.fragment = obj;
        }

        void tick() {
            if (this.active) {
                SkipIntroOutroBridge.syncPlayerSettingToggle(this);
                Object fieldQuietly = SkipIntroOutroBridge.readFieldQuietly(this.fragment, "G0");
                Object fieldQuietly2 = SkipIntroOutroBridge.readFieldQuietly(fieldQuietly, "b");
                Object fieldQuietly3 = SkipIntroOutroBridge.readFieldQuietly(fieldQuietly, "x0");
                long jInvokeLong = SkipIntroOutroBridge.invokeLong(fieldQuietly2, "getCid", 0L);
                long jUptimeMillis = SystemClock.uptimeMillis();
                if (jInvokeLong != this.currentCid) {
                    this.currentCid = jInvokeLong;
                    this.currentPlayInfo = fieldQuietly3;
                    this.playInfoStableSinceMs = jUptimeMillis;
                    this.handled.clear();
                    cancelPending(false);
                } else if (fieldQuietly3 != this.currentPlayInfo) {
                    this.currentPlayInfo = fieldQuietly3;
                    this.playInfoStableSinceMs = jUptimeMillis;
                    this.handled.clear();
                    cancelPending(false);
                }
                if (SkipIntroOutroBridge.isEnabled(this.root.getContext())) {
                    Object fieldQuietly4 = SkipIntroOutroBridge.readFieldQuietly(this.fragment, "s0");
                    long jInvokeLong2 = SkipIntroOutroBridge.invokeLong(fieldQuietly4, "H", -1L);
                    long jInvokeLong3 = SkipIntroOutroBridge.invokeLong(fieldQuietly2, "getEpid", 0L);
                    long jInvokeLong4 = SkipIntroOutroBridge.invokeLong(fieldQuietly2, "getSid", 0L);
                    long jInvokeLong5 = SkipIntroOutroBridge.invokeLong(fieldQuietly2, "getDuration", 0L) * 1000;
                    if (((jInvokeLong <= 0 || (jInvokeLong3 <= 0 && jInvokeLong4 <= 0) || this.currentPlayInfo == null || jUptimeMillis - this.playInfoStableSinceMs < SkipIntroOutroBridge.PLAY_INFO_STABLE_MS) ? false : SkipIntroOutroBridge.DEFAULT_ENABLED) && fieldQuietly4 != null && jInvokeLong2 >= 0) {
                        if (this.pending != null) {
                            if (!SkipIntroOutroBridge.contains(this.pending, jInvokeLong2)) {
                                this.handled.add(this.pendingKey);
                                cancelPending(false);
                            }
                        } else {
                            SkipSegment skipSegmentFindEligibleSegment = SkipIntroOutroBridge.findEligibleSegment(SkipIntroOutroBridge.readSegments(this.currentPlayInfo), jInvokeLong2, jInvokeLong5);
                            if (skipSegmentFindEligibleSegment != null) {
                                String strKeyFor = SkipIntroOutroBridge.keyFor(skipSegmentFindEligibleSegment);
                                if (!this.handled.contains(strKeyFor)) {
                                    showPrompt(fieldQuietly4, skipSegmentFindEligibleSegment, strKeyFor);
                                }
                            }
                        }
                    }
                    this.root.postDelayed(this.poll, SkipIntroOutroBridge.POLL_INTERVAL_MS);
                    return;
                }
                cancelPending(false);
                this.root.postDelayed(this.poll, SkipIntroOutroBridge.POLL_INTERVAL_MS);
            }
        }

        void showPrompt(Object obj, final SkipSegment skipSegment, String str) {
            this.pending = skipSegment;
            this.pendingKey = str;
            this.pendingPlayer = obj;
            this.remainingSeconds = 3;
            this.previousFocus = this.root.findFocus();
            boolean zEquals = SkipIntroOutroBridge.TYPE_ED.equals(skipSegment.getClipType());
            final SkipPromptView skipPromptViewEnsurePrompt = ensurePrompt();
            skipPromptViewEnsurePrompt.show(zEquals, this.remainingSeconds);
            this.pendingSkip = new Runnable() { // from class: tv.bbll.revive.fix.SkipIntroOutroBridge.Session.2
                @Override // java.lang.Runnable
                public void run() {
                    if (!Session.this.active || Session.this.pending != skipSegment || Session.this.currentCid <= 0) {
                        return;
                    }
                    Session.this.remainingSeconds--;
                    if (Session.this.remainingSeconds > 0) {
                        skipPromptViewEnsurePrompt.updateCountdown(Session.this.remainingSeconds);
                        SkipIntroOutroBridge.MAIN.postDelayed(this, 1000L);
                    } else {
                        Session.this.performPendingSkip();
                    }
                }
            };
            SkipIntroOutroBridge.MAIN.postDelayed(this.pendingSkip, 1000L);
            this.focusPrompt = new Runnable() { // from class: tv.bbll.revive.fix.SkipIntroOutroBridge.Session.3
                @Override // java.lang.Runnable
                public void run() {
                    if (Session.this.active && Session.this.pending == skipSegment && skipPromptViewEnsurePrompt.getVisibility() == 0) {
                        skipPromptViewEnsurePrompt.requestFocus();
                    }
                }
            };
            SkipIntroOutroBridge.MAIN.postDelayed(this.focusPrompt, 600L);
        }

        void performPendingSkip() {
            SkipSegment skipSegment = this.pending;
            String str = this.pendingKey;
            Object obj = this.pendingPlayer;
            if (skipSegment != null && obj != null) {
                if (SkipIntroOutroBridge.contains(skipSegment, SkipIntroOutroBridge.invokeLong(obj, "H", -1L))) {
                    SkipIntroOutroBridge.seekTo(obj, Math.round(skipSegment.getEnd() * 1000.0d));
                }
                if (str != null) {
                    this.handled.add(str);
                }
                removePendingCallbacks();
                boolean zEquals = SkipIntroOutroBridge.TYPE_ED.equals(skipSegment.getClipType());
                this.pending = null;
                this.pendingKey = null;
                this.pendingPlayer = null;
                if (this.prompt != null) {
                    this.prompt.showSuccess(zEquals);
                    restorePreviousFocus();
                    this.hideAfterSuccess = new Runnable() { // from class: tv.bbll.revive.fix.SkipIntroOutroBridge.Session.4
                        @Override // java.lang.Runnable
                        public void run() {
                            Session.this.hidePromptAnimated();
                        }
                    };
                    SkipIntroOutroBridge.MAIN.postDelayed(this.hideAfterSuccess, SkipIntroOutroBridge.SUCCESS_DURATION_MS);
                    return;
                }
                return;
            }
            clearPendingUi();
        }

        boolean cancelPending(boolean z7) {
            if (this.pending == null) {
                return false;
            }
            if (z7 && this.pendingKey != null) {
                this.handled.add(this.pendingKey);
            }
            removePendingCallbacks();
            this.pending = null;
            this.pendingKey = null;
            this.pendingPlayer = null;
            if (z7) {
                hidePromptAnimated();
            } else {
                hidePromptImmediately();
            }
            restorePreviousFocus();
            return SkipIntroOutroBridge.DEFAULT_ENABLED;
        }

        void removePendingCallbacks() {
            if (this.pendingSkip != null) {
                SkipIntroOutroBridge.MAIN.removeCallbacks(this.pendingSkip);
            }
            if (this.focusPrompt != null) {
                SkipIntroOutroBridge.MAIN.removeCallbacks(this.focusPrompt);
            }
            if (this.hideAfterSuccess != null) {
                SkipIntroOutroBridge.MAIN.removeCallbacks(this.hideAfterSuccess);
            }
            this.pendingSkip = null;
            this.focusPrompt = null;
            this.hideAfterSuccess = null;
        }

        void clearPendingUi() {
            removePendingCallbacks();
            this.pending = null;
            this.pendingKey = null;
            this.pendingPlayer = null;
            hidePromptImmediately();
            restorePreviousFocus();
        }

        void hidePromptAnimated() {
            if (this.prompt == null) {
                return;
            }
            this.prompt.hideAnimated(new Runnable() { // from class: tv.bbll.revive.fix.SkipIntroOutroBridge.Session.5
                @Override // java.lang.Runnable
                public void run() {
                    Session.this.restorePreviousFocus();
                }
            });
        }

        void hidePromptImmediately() {
            if (this.prompt != null) {
                this.prompt.hideImmediately();
            }
        }

        void restorePreviousFocus() {
            View view = this.previousFocus;
            this.previousFocus = null;
            if (view != null && view.isAttachedToWindow() && view.isFocusable()) {
                view.requestFocus();
            }
        }

        SkipPromptView ensurePrompt() {
            if (this.prompt != null) {
                return this.prompt;
            }
            Context context = this.root.getContext();
            SkipPromptView skipPromptView = new SkipPromptView(context);
            skipPromptView.setOnClickListener(new View.OnClickListener() { // from class: tv.bbll.revive.fix.SkipIntroOutroBridge.Session.6
                @Override // android.view.View.OnClickListener
                public void onClick(View view) {
                    Session.this.performPendingSkip();
                }
            });
            skipPromptView.setOnKeyListener(new View.OnKeyListener() { // from class: tv.bbll.revive.fix.SkipIntroOutroBridge.Session.7
                @Override // android.view.View.OnKeyListener
                public boolean onKey(View view, int i4, KeyEvent keyEvent) {
                    if (keyEvent.getAction() != 0) {
                        return false;
                    }
                    if (i4 == 4 || i4 == 111) {
                        Session.this.cancelPending(SkipIntroOutroBridge.DEFAULT_ENABLED);
                        return SkipIntroOutroBridge.DEFAULT_ENABLED;
                    }
                    return false;
                }
            });
            FrameLayout.LayoutParams layoutParams = new FrameLayout.LayoutParams(SkipIntroOutroBridge.dp(context, 270), -2);
            layoutParams.gravity = 85;
            layoutParams.rightMargin = SkipIntroOutroBridge.dp(context, 60);
            layoutParams.bottomMargin = SkipIntroOutroBridge.dp(context, 90);
            ((ViewGroup) this.root).addView(skipPromptView, layoutParams);
            this.prompt = skipPromptView;
            return skipPromptView;
        }

        @Override // android.view.View.OnAttachStateChangeListener
        public void onViewAttachedToWindow(View view) {
            if (!this.active) {
                this.active = SkipIntroOutroBridge.DEFAULT_ENABLED;
                view.post(this.poll);
            }
        }

        @Override // android.view.View.OnAttachStateChangeListener
        public void onViewDetachedFromWindow(View view) {
            this.active = false;
            view.removeCallbacks(this.poll);
            clearPendingUi();
            SkipIntroOutroBridge.SESSIONS.remove(view);
        }
    }

    private static final class SkipPromptView extends LinearLayout {
        final TextView cancelHint;
        final TextView countdown;
        final SkipIconView icon;
        boolean outro;
        final TextView suffix;
        final TextView title;

        SkipPromptView(Context context) {
            super(context);
            setOrientation(0);
            setGravity(16);
            setPadding(SkipIntroOutroBridge.dp(context, 14), SkipIntroOutroBridge.dp(context, 12), SkipIntroOutroBridge.dp(context, 28), SkipIntroOutroBridge.dp(context, 12));
            setFocusable(SkipIntroOutroBridge.DEFAULT_ENABLED);
            setFocusableInTouchMode(SkipIntroOutroBridge.DEFAULT_ENABLED);
            setClickable(SkipIntroOutroBridge.DEFAULT_ENABLED);
            setElevation(SkipIntroOutroBridge.dp(context, 10));
            setVisibility(8);
            setBackground(SkipIntroOutroBridge.makePromptBackground(context, false));
            this.icon = new SkipIconView(context);
            LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(SkipIntroOutroBridge.dp(context, 40), SkipIntroOutroBridge.dp(context, 40));
            layoutParams.rightMargin = SkipIntroOutroBridge.dp(context, 14);
            addView(this.icon, layoutParams);
            LinearLayout linearLayout = new LinearLayout(context);
            linearLayout.setOrientation(1);
            linearLayout.setGravity(16);
            addView(linearLayout, new LinearLayout.LayoutParams(0, -2, 1.0f));
            this.title = SkipIntroOutroBridge.makeText(context, 18.0f, -1, 1);
            this.title.setLetterSpacing(0.025f);
            linearLayout.addView(this.title, new LinearLayout.LayoutParams(-1, -2));
            LinearLayout linearLayout2 = new LinearLayout(context);
            linearLayout2.setOrientation(0);
            linearLayout2.setGravity(16);
            LinearLayout.LayoutParams layoutParams2 = new LinearLayout.LayoutParams(-1, -2);
            layoutParams2.topMargin = SkipIntroOutroBridge.dp(context, 2);
            linearLayout.addView(linearLayout2, layoutParams2);
            this.countdown = SkipIntroOutroBridge.makeText(context, 15.0f, Color.rgb(251, 114, 153), 1);
            LinearLayout.LayoutParams layoutParams3 = new LinearLayout.LayoutParams(-2, -2);
            layoutParams3.rightMargin = SkipIntroOutroBridge.dp(context, 4);
            linearLayout2.addView(this.countdown, layoutParams3);
            this.suffix = SkipIntroOutroBridge.makeText(context, 14.0f, Color.rgb(176, 180, 184), 0);
            linearLayout2.addView(this.suffix, new LinearLayout.LayoutParams(-2, -2));
            View view = new View(context);
            view.setBackgroundColor(Color.argb(51, 255, 255, 255));
            LinearLayout.LayoutParams layoutParams4 = new LinearLayout.LayoutParams(SkipIntroOutroBridge.dp(context, 1), SkipIntroOutroBridge.dp(context, 14));
            layoutParams4.leftMargin = SkipIntroOutroBridge.dp(context, 8);
            layoutParams4.rightMargin = SkipIntroOutroBridge.dp(context, 8);
            linearLayout2.addView(view, layoutParams4);
            this.cancelHint = SkipIntroOutroBridge.makeText(context, 12.0f, Color.rgb(136, 136, 136), 0);
            this.cancelHint.setText("按[返回]取消");
            this.cancelHint.setSingleLine(SkipIntroOutroBridge.DEFAULT_ENABLED);
            linearLayout2.addView(this.cancelHint, new LinearLayout.LayoutParams(-2, -2));
            setOnFocusChangeListener(new View.OnFocusChangeListener() { // from class: tv.bbll.revive.fix.SkipIntroOutroBridge.SkipPromptView.1
                @Override // android.view.View.OnFocusChangeListener
                public void onFocusChange(View view2, boolean z7) {
                    SkipPromptView.this.setBackground(SkipIntroOutroBridge.makePromptBackground(SkipPromptView.this.getContext(), z7));
                    SkipPromptView.this.animate().cancel();
                    SkipPromptView.this.animate().scaleX(z7 ? 1.06f : 1.0f).scaleY(z7 ? 1.06f : 1.0f).setDuration(220L).start();
                }
            });
        }

        void show(boolean z7, int i4) {
            this.outro = z7;
            this.icon.setSuccess(false);
            this.title.setText(z7 ? "跳过片尾" : "跳过片头");
            this.countdown.setVisibility(0);
            this.suffix.setVisibility(0);
            this.cancelHint.setVisibility(0);
            this.countdown.setText(i4 + "s");
            this.suffix.setText(z7 ? "后自动下一集" : "后自动跳过");
            setEnabled(SkipIntroOutroBridge.DEFAULT_ENABLED);
            setFocusable(SkipIntroOutroBridge.DEFAULT_ENABLED);
            setClickable(SkipIntroOutroBridge.DEFAULT_ENABLED);
            animate().cancel();
            setTranslationX(SkipIntroOutroBridge.dp(getContext(), 40));
            setAlpha(0.0f);
            setScaleX(1.0f);
            setScaleY(1.0f);
            setVisibility(0);
            animate().translationX(0.0f).alpha(1.0f).setDuration(500L).setInterpolator(new OvershootInterpolator(1.1f)).start();
        }

        void updateCountdown(int i4) {
            this.countdown.setText(i4 + "s");
        }

        void showSuccess(boolean z7) {
            this.icon.setSuccess(SkipIntroOutroBridge.DEFAULT_ENABLED);
            this.title.setText(z7 ? "已跳过片尾" : "已跳过片头");
            this.countdown.setVisibility(8);
            this.suffix.setText(z7 ? "马上为您播放..." : "祝您观看愉快");
            this.cancelHint.setVisibility(8);
            setEnabled(false);
            setFocusable(false);
            setClickable(false);
            clearFocus();
            setScaleX(1.0f);
            setScaleY(1.0f);
            setBackground(SkipIntroOutroBridge.makePromptBackground(getContext(), false));
        }

        void hideAnimated(final Runnable runnable) {
            if (getVisibility() != 0) {
                if (runnable != null) {
                    runnable.run();
                }
            } else {
                animate().cancel();
                animate().translationX(SkipIntroOutroBridge.dp(getContext(), 40)).alpha(0.0f).setDuration(400L).setInterpolator(new AccelerateInterpolator()).setListener(new AnimatorListenerAdapter() { // from class: tv.bbll.revive.fix.SkipIntroOutroBridge.SkipPromptView.2
                    @Override // android.animation.AnimatorListenerAdapter, android.animation.Animator.AnimatorListener
                    public void onAnimationEnd(Animator animator) {
                        SkipPromptView.this.setVisibility(8);
                        SkipPromptView.this.animate().setListener(null);
                        if (runnable != null) {
                            runnable.run();
                        }
                    }
                }).start();
            }
        }

        void hideImmediately() {
            animate().cancel();
            animate().setListener(null);
            setVisibility(8);
            setAlpha(1.0f);
            setTranslationX(0.0f);
            setScaleX(1.0f);
            setScaleY(1.0f);
        }
    }

    private static final class SkipIconView extends View {
        final Paint backgroundPaint;
        final Paint iconPaint;
        final Path path;
        boolean success;

        SkipIconView(Context context) {
            super(context);
            this.backgroundPaint = new Paint(1);
            this.iconPaint = new Paint(1);
            this.path = new Path();
            this.backgroundPaint.setColor(Color.argb(38, 255, 255, 255));
            this.iconPaint.setColor(-1);
            this.iconPaint.setStyle(Paint.Style.FILL);
            setWillNotDraw(false);
        }

        void setSuccess(boolean z7) {
            this.success = z7;
            invalidate();
        }

        @Override // android.view.View
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float width = getWidth() / 2.0f;
            float height = getHeight() / 2.0f;
            canvas.drawCircle(width, height, Math.min(width, height), this.backgroundPaint);
            this.path.reset();
            if (this.success) {
                this.path.moveTo(9.0f, 16.2f);
                this.path.lineTo(4.8f, 12.0f);
                this.path.lineTo(3.4f, 13.4f);
                this.path.lineTo(9.0f, 19.0f);
                this.path.lineTo(21.0f, 7.0f);
                this.path.lineTo(19.6f, 5.6f);
                this.path.close();
            } else {
                this.path.moveTo(4.0f, 18.0f);
                this.path.lineTo(12.5f, 12.0f);
                this.path.lineTo(4.0f, 6.0f);
                this.path.close();
                this.path.moveTo(13.0f, 6.0f);
                this.path.lineTo(13.0f, 18.0f);
                this.path.lineTo(21.5f, 12.0f);
                this.path.close();
            }
            float fDp = SkipIntroOutroBridge.dp(getContext(), 20);
            float f7 = fDp / 24.0f;
            canvas.save();
            canvas.translate(((getWidth() - fDp) / 2.0f) + SkipIntroOutroBridge.dp(getContext(), 1), (getHeight() - fDp) / 2.0f);
            canvas.scale(f7, f7);
            canvas.drawPath(this.path, this.iconPaint);
            canvas.restore();
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public static TextView makeText(Context context, float f7, int i4, int i7) {
        TextView textView = new TextView(context);
        textView.setTextSize(f7);
        textView.setTextColor(i4);
        textView.setTypeface(Typeface.DEFAULT, i7);
        textView.setGravity(16);
        textView.setIncludeFontPadding(false);
        textView.setSingleLine(DEFAULT_ENABLED);
        return textView;
    }

    /* JADX INFO: Access modifiers changed from: private */
    public static GradientDrawable makePromptBackground(Context context, boolean z7) {
        int iArgb;
        int iArgb2;
        GradientDrawable gradientDrawable = new GradientDrawable();
        if (z7) {
            iArgb = Color.argb(242, 60, 60, 60);
        } else {
            iArgb = Color.argb(191, 28, 28, 28);
        }
        gradientDrawable.setColor(iArgb);
        gradientDrawable.setCornerRadius(dp(context, 36));
        int iDp = dp(context, 1);
        if (z7) {
            iArgb2 = Color.argb(77, 255, 255, 255);
        } else {
            iArgb2 = Color.argb(26, 255, 255, 255);
        }
        gradientDrawable.setStroke(iDp, iArgb2);
        return gradientDrawable;
    }

    /* JADX INFO: Access modifiers changed from: private */
    public static List<SkipSegment> readSegments(Object obj) {
        Object fieldQuietly = readFieldQuietly(obj, "clip_info_list");
        return fieldQuietly instanceof List ? (List) fieldQuietly : Collections.emptyList();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public static SkipSegment findEligibleSegment(List<SkipSegment> list, long j7, long j8) {
        if (list == null) {
            return null;
        }
        for (SkipSegment skipSegment : list) {
            if (isSupported(skipSegment) && contains(skipSegment, j7)) {
                long jRound = Math.round(skipSegment.getEnd() * 1000.0d);
                if (j8 <= 0 || jRound <= DURATION_TOLERANCE_MS + j8) {
                    if (jRound - j7 >= MIN_REMAINING_MS) {
                        return skipSegment;
                    }
                }
            }
        }
        return null;
    }

    private static boolean isSupported(SkipSegment skipSegment) {
        if (skipSegment == null || skipSegment.getEnd() <= skipSegment.getStart()) {
            return false;
        }
        String clipType = skipSegment.getClipType();
        if (TYPE_OP.equals(clipType) || TYPE_ED.equals(clipType)) {
            return DEFAULT_ENABLED;
        }
        return false;
    }

    /* JADX INFO: Access modifiers changed from: private */
    public static boolean contains(SkipSegment skipSegment, long j7) {
        if (skipSegment == null || j7 < 0) {
            return false;
        }
        long jRound = Math.round(skipSegment.getStart() * 1000.0d);
        long jRound2 = Math.round(skipSegment.getEnd() * 1000.0d);
        if (j7 < jRound || j7 >= jRound2) {
            return false;
        }
        return DEFAULT_ENABLED;
    }

    /* JADX INFO: Access modifiers changed from: private */
    public static String keyFor(SkipSegment skipSegment) {
        return skipSegment.getClipType() + ':' + skipSegment.getStart() + ':' + skipSegment.getEnd();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public static void seekTo(Object obj, long j7) {
        try {
            Object objInvoke = obj.getClass().getMethod("G", new Class[0]).invoke(obj, new Object[0]);
            obj.getClass().getMethod("m", Integer.TYPE, Long.TYPE).invoke(obj, Integer.valueOf(objInvoke instanceof Number ? ((Number) objInvoke).intValue() : 0), Long.valueOf(j7));
        } catch (Exception e) {
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public static long invokeLong(Object obj, String str, long j7) {
        if (obj == null) {
            return j7;
        }
        try {
            Object objInvoke = obj.getClass().getMethod(str, new Class[0]).invoke(obj, new Object[0]);
            return objInvoke instanceof Number ? ((Number) objInvoke).longValue() : j7;
        } catch (Exception e) {
            return j7;
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public static Object readFieldQuietly(Object obj, String str) {
        if (obj == null) {
            return null;
        }
        for (Class<?> superclass = obj.getClass(); superclass != null; superclass = superclass.getSuperclass()) {
            try {
                Field declaredField = superclass.getDeclaredField(str);
                declaredField.setAccessible(DEFAULT_ENABLED);
                return declaredField.get(obj);
            } catch (Exception e) {
            }
        }
        return null;
    }

    /* JADX INFO: Access modifiers changed from: private */
    public static void syncPlayerSettingToggle(final Session session) {
        boolean z7;
        ViewGroup viewGroup;
        TextView textViewFindText;
        final View viewDirectRecyclerChild;
        final View viewFind = find(session.root, "setting_view");
        if (viewFind == null) {
            return;
        }
        Object fieldQuietly = readFieldQuietly(viewFind, "mainSettingList");
        if (!(fieldQuietly instanceof List)) {
            return;
        }
        List list = (List) fieldQuietly;
        Object foundModel = findSettingModel(list, SETTING_TITLE);
        if (foundModel == null) {
            foundModel = newSettingModel(viewFind.getContext(), SETTING_TITLE);
            if (foundModel == null) {
                return;
            }
            list.add(foundModel);
            z7 = DEFAULT_ENABLED;
        } else {
            z7 = false;
        }
        final Object objFindSettingModel = foundModel;
        setSettingValue(objFindSettingModel, isEnabled(viewFind.getContext()));
        if (z7) {
            notifyAdapter(readFieldQuietly(viewFind, "mainAdapter"));
        }
        if (viewFind.getVisibility() != 0) {
            return;
        }
        Object fieldQuietly2 = readFieldQuietly(viewFind, "recyclerView");
        if (!(fieldQuietly2 instanceof ViewGroup) || (textViewFindText = findText((viewGroup = (ViewGroup) fieldQuietly2), SETTING_TITLE)) == null || (viewDirectRecyclerChild = directRecyclerChild(viewGroup, textViewFindText)) == null) {
            return;
        }
        updateSettingRow(viewDirectRecyclerChild, isEnabled(viewFind.getContext()));
        viewDirectRecyclerChild.setOnClickListener(new View.OnClickListener() { // from class: tv.bbll.revive.fix.SkipIntroOutroBridge.1
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                boolean zIsEnabled = SkipIntroOutroBridge.isEnabled(viewFind.getContext()) ^ SkipIntroOutroBridge.DEFAULT_ENABLED;
                SkipIntroOutroBridge.setEnabled(viewFind.getContext(), zIsEnabled);
                SkipIntroOutroBridge.setSettingValue(objFindSettingModel, zIsEnabled);
                SkipIntroOutroBridge.updateSettingRow(viewDirectRecyclerChild, zIsEnabled);
                if (!zIsEnabled) {
                    session.cancelPending(false);
                }
                viewDirectRecyclerChild.requestFocus();
            }
        });
    }

    private static Object findSettingModel(List<Object> list, String str) {
        for (Object obj : list) {
            if (str.equals(invokeQuietly(obj, "getTitle"))) {
                return obj;
            }
        }
        return null;
    }

    private static Object newSettingModel(Context context, String str) {
        try {
            Object objNewInstance = Class.forName("tv.bbll.revive.model.common.PlayerSettingModel").newInstance();
            invokeSetter(objNewInstance, "setTitle", String.class, str);
            invokeSetter(objNewInstance, "setShowValue", String.class, isEnabled(context) ? "已开启" : "已关闭");
            int identifier = context.getResources().getIdentifier("icon_fast_forward", "drawable", context.getPackageName());
            if (identifier != 0) {
                invokeSetter(objNewInstance, "setIcon", Integer.TYPE, Integer.valueOf(identifier));
            }
            return objNewInstance;
        } catch (Exception e) {
            return null;
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public static void setSettingValue(Object obj, boolean z7) {
        invokeSetter(obj, "setShowValue", String.class, z7 ? "已开启" : "已关闭");
    }

    private static void notifyAdapter(Object obj) {
        if (obj == null) {
            return;
        }
        try {
            obj.getClass().getMethod("notifyDataSetChanged", new Class[0]).invoke(obj, new Object[0]);
        } catch (Exception e) {
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public static void updateSettingRow(View view, boolean z7) {
        int identifier = view.getResources().getIdentifier("text_view_sub", "id", view.getContext().getPackageName());
        View viewFindViewById = identifier == 0 ? null : view.findViewById(identifier);
        if (viewFindViewById instanceof TextView) {
            ((TextView) viewFindViewById).setText(z7 ? "已开启" : "已关闭");
        }
    }

    private static TextView findText(View view, String str) {
        if (view instanceof TextView) {
            TextView textView = (TextView) view;
            if (str.contentEquals(textView.getText())) {
                return textView;
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup viewGroup = (ViewGroup) view;
            for (int i4 = 0; i4 < viewGroup.getChildCount(); i4++) {
                TextView textViewFindText = findText(viewGroup.getChildAt(i4), str);
                if (textViewFindText != null) {
                    return textViewFindText;
                }
            }
            return null;
        }
        return null;
    }

    private static View directRecyclerChild(ViewGroup viewGroup, View view) {
        while (view != null && (view.getParent() instanceof View) && view.getParent() != viewGroup) {
            view = (View) view.getParent();
        }
        if (view == null || view.getParent() != viewGroup) {
            return null;
        }
        return view;
    }

    private static Object invokeQuietly(Object obj, String str) {
        if (obj == null) {
            return null;
        }
        try {
            return obj.getClass().getMethod(str, new Class[0]).invoke(obj, new Object[0]);
        } catch (Exception e) {
            return null;
        }
    }

    private static void invokeSetter(Object obj, String str, Class<?> cls, Object obj2) {
        if (obj == null) {
            return;
        }
        try {
            obj.getClass().getMethod(str, cls).invoke(obj, obj2);
        } catch (Exception e) {
        }
    }

    private static View find(View view, String str) {
        int identifier;
        if (view == null || (identifier = view.getResources().getIdentifier(str, "id", view.getContext().getPackageName())) == 0) {
            return null;
        }
        return view.findViewById(identifier);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public static int dp(Context context, int i4) {
        return Math.round(i4 * context.getResources().getDisplayMetrics().density);
    }
}
