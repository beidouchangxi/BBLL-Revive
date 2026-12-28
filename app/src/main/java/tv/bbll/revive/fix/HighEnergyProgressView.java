package tv.bbll.revive.fix;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;
import java.util.Arrays;

/**
 * Renders Bilibili's high-energy (高能进度条) popularity curve behind the player scrub bar.
 */
public final class HighEnergyProgressView extends View {
    private static final float CURVE_BOTTOM_RATIO = 1.0f;
    private static final float CURVE_RANGE_RATIO = 0.82f;
    private static final float[] EMPTY = new float[0];
    private static final String TRACK_HORIZONTAL_INSET_DIMEN = "px20";
    private static final int CURVE_FILL_COLOR = 0x52FB7299;

    private float[] data;
    private final Paint fillPaint;
    private final Path fillPath;
    private int trackHorizontalInset;

    public HighEnergyProgressView(Context context) {
        super(context);
        this.fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        this.fillPath = new Path();
        this.data = EMPTY;
        init();
    }

    public HighEnergyProgressView(Context context, AttributeSet attributeSet) {
        super(context, attributeSet);
        this.fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        this.fillPath = new Path();
        this.data = EMPTY;
        init();
    }

    public HighEnergyProgressView(Context context, AttributeSet attributeSet, int defStyleAttr) {
        super(context, attributeSet, defStyleAttr);
        this.fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        this.fillPath = new Path();
        this.data = EMPTY;
        init();
    }

    private void init() {
        setWillNotDraw(false);
        setFocusable(false);
        setClickable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        this.trackHorizontalInset = resolveDimension(TRACK_HORIZONTAL_INSET_DIMEN, dp(20.0f));
        this.fillPaint.setStyle(Paint.Style.FILL);
        this.fillPaint.setColor(CURVE_FILL_COLOR);
    }

    public void setData(float[] samples) {
        float[] copy;
        if (samples == null || samples.length < 2) {
            copy = EMPTY;
        } else {
            copy = Arrays.copyOf(samples, samples.length);
        }
        this.data = copy;
        rebuildPaths(getWidth(), getHeight());
        invalidate();
    }

    public void clearData() {
        setData(null);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        rebuildPaths(w, h);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (this.data.length < 2 || this.fillPath.isEmpty()) {
            return;
        }
        canvas.drawPath(this.fillPath, this.fillPaint);
    }

    private void rebuildPaths(int width, int height) {
        this.fillPath.reset();
        if (this.data.length < 2 || width <= 0 || height <= 0) {
            return;
        }
        float bottomY = Math.max(CURVE_BOTTOM_RATIO, height * CURVE_BOTTOM_RATIO);
        float amplitude = CURVE_RANGE_RATIO * bottomY;
        float viewWidth = width;
        float startX = Math.min(this.trackHorizontalInset, 0.25f * viewWidth);
        float endX = Math.max(CURVE_BOTTOM_RATIO + startX, viewWidth - startX);
        float spanX = endX - startX;
        float firstY = curveY(bottomY, amplitude, this.data[0]);
        this.fillPath.moveTo(startX, bottomY);
        this.fillPath.lineTo(startX, firstY);
        float prevY = firstY;
        float prevX = startX;
        for (int i = 0; i < this.data.length; i++) {
            float x = ((i * spanX) / (this.data.length - 1)) + startX;
            float y = curveY(bottomY, amplitude, this.data[i]);
            if (i > 0) {
                float midX = (prevX + x) * 0.5f;
                this.fillPath.cubicTo(midX, prevY, midX, y, x, y);
            }
            prevX = x;
            prevY = y;
        }
        this.fillPath.lineTo(endX, bottomY);
        this.fillPath.close();
    }

    private float curveY(float bottomY, float amplitude, float normalizedSample) {
        return bottomY - (amplitude * clamp(normalizedSample));
    }

    private float clamp(float value) {
        return Math.max(0.0f, Math.min(CURVE_BOTTOM_RATIO, value));
    }

    private int resolveDimension(String dimenName, int fallbackPx) {
        int identifier = getResources().getIdentifier(dimenName, "dimen", getContext().getPackageName());
        return identifier == 0 ? fallbackPx : getResources().getDimensionPixelSize(identifier);
    }

    private int dp(float dpValue) {
        return Math.round(dpValue * getResources().getDisplayMetrics().density);
    }
}
