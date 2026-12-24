package tv.bbll.revive.fix;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;
import java.util.Arrays;

/* JADX INFO: loaded from: classes3.dex */
public final class HighEnergyProgressView extends View {
    private static final float CURVE_BOTTOM_RATIO = 1.0f;
    private static final float CURVE_RANGE_RATIO = 0.82f;
    private static final float[] EMPTY = new float[0];
    private static final String TRACK_HORIZONTAL_INSET_DIMEN = "px20";
    private float[] data;
    private final Paint fillPaint;
    private final Path fillPath;
    private int trackHorizontalInset;

    public HighEnergyProgressView(Context context) {
        super(context);
        this.fillPaint = new Paint(1);
        this.fillPath = new Path();
        this.data = EMPTY;
        init();
    }

    public HighEnergyProgressView(Context context, AttributeSet attributeSet) {
        super(context, attributeSet);
        this.fillPaint = new Paint(1);
        this.fillPath = new Path();
        this.data = EMPTY;
        init();
    }

    public HighEnergyProgressView(Context context, AttributeSet attributeSet, int i4) {
        super(context, attributeSet, i4);
        this.fillPaint = new Paint(1);
        this.fillPath = new Path();
        this.data = EMPTY;
        init();
    }

    private void init() {
        setWillNotDraw(false);
        setFocusable(false);
        setClickable(false);
        setImportantForAccessibility(2);
        this.trackHorizontalInset = resolveDimension(TRACK_HORIZONTAL_INSET_DIMEN, dp(20.0f));
        this.fillPaint.setStyle(Paint.Style.FILL);
        this.fillPaint.setColor(753492365);
    }

    public void setData(float[] fArr) {
        float[] fArrCopyOf;
        if (fArr == null || fArr.length < 2) {
            fArrCopyOf = EMPTY;
        } else {
            fArrCopyOf = Arrays.copyOf(fArr, fArr.length);
        }
        this.data = fArrCopyOf;
        rebuildPaths(getWidth(), getHeight());
        invalidate();
    }

    public void clearData() {
        setData(null);
    }

    @Override // android.view.View
    protected void onSizeChanged(int i4, int i7, int i8, int i9) {
        super.onSizeChanged(i4, i7, i8, i9);
        rebuildPaths(i4, i7);
    }

    @Override // android.view.View
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (this.data.length < 2 || this.fillPath.isEmpty()) {
            return;
        }
        canvas.drawPath(this.fillPath, this.fillPaint);
    }

    private void rebuildPaths(int i4, int i7) {
        this.fillPath.reset();
        if (this.data.length < 2 || i4 <= 0 || i7 <= 0) {
            return;
        }
        float fMax = Math.max(CURVE_BOTTOM_RATIO, i7 * CURVE_BOTTOM_RATIO);
        float f7 = CURVE_RANGE_RATIO * fMax;
        float f8 = i4;
        float fMin = Math.min(this.trackHorizontalInset, 0.25f * f8);
        float fMax2 = Math.max(CURVE_BOTTOM_RATIO + fMin, f8 - fMin);
        float f9 = fMax2 - fMin;
        int i8 = 0;
        float fCurveY = curveY(fMax, f7, this.data[0]);
        this.fillPath.moveTo(fMin, fMax);
        this.fillPath.lineTo(fMin, fCurveY);
        float f10 = fCurveY;
        float f11 = fMin;
        while (i8 < this.data.length) {
            float length = ((i8 * f9) / (this.data.length - 1)) + fMin;
            float fCurveY2 = curveY(fMax, f7, this.data[i8]);
            if (i8 > 0) {
                float f12 = (f11 + length) * 0.5f;
                this.fillPath.cubicTo(f12, f10, f12, fCurveY2, length, fCurveY2);
            }
            i8++;
            f11 = length;
            f10 = fCurveY2;
        }
        this.fillPath.lineTo(fMax2, fMax);
        this.fillPath.close();
    }

    private float curveY(float f7, float f8, float f9) {
        return f7 - (f8 * clamp(f9));
    }

    private float clamp(float f7) {
        return Math.max(0.0f, Math.min(CURVE_BOTTOM_RATIO, f7));
    }

    private int resolveDimension(String str, int i4) {
        int identifier = getResources().getIdentifier(str, "dimen", getContext().getPackageName());
        return identifier == 0 ? i4 : getResources().getDimensionPixelSize(identifier);
    }

    private int dp(float f7) {
        return Math.round(f7 * getResources().getDisplayMetrics().density);
    }
}
