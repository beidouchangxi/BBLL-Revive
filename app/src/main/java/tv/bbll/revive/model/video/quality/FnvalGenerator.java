package tv.bbll.revive.model.video.quality;

import kotlin.jvm.internal.Intrinsics;

/* JADX INFO: loaded from: classes.dex */
public final class FnvalGenerator {
    public static final FnvalGenerator INSTANCE = new FnvalGenerator();

    public /* synthetic */ class WhenMappings {
        public static final /* synthetic */ int[] $EnumSwitchMapping$0;

        static {
            int[] iArr = new int[VideoQuality.values().length];
            try {
                iArr[VideoQuality.Q4K.ordinal()] = 1;
            } catch (NoSuchFieldError unused) {
            }
            try {
                iArr[VideoQuality.HDR.ordinal()] = 2;
            } catch (NoSuchFieldError unused2) {
            }
            try {
                iArr[VideoQuality.Dolby.ordinal()] = 3;
            } catch (NoSuchFieldError unused3) {
            }
            try {
                iArr[VideoQuality.Q8K.ordinal()] = 4;
            } catch (NoSuchFieldError unused4) {
            }
            $EnumSwitchMapping$0 = iArr;
        }
    }

    private FnvalGenerator() {
    }

    public final int getFnval(VideoQuality vq) {
        Intrinsics.checkNotNullParameter(vq, "vq");
        int i4 = WhenMappings.$EnumSwitchMapping$0[vq.ordinal()];
        return (i4 == 1 || i4 == 2 || i4 == 3 || i4 == 4) ? 4048 : 16;
    }

    public final int getFourk(VideoQuality vq) {
        Intrinsics.checkNotNullParameter(vq, "vq");
        return vq.getCode() >= 120 ? 1 : 0;
    }
}
