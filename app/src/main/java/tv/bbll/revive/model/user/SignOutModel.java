package tv.bbll.revive.model.user;

import tv.bbll.revive.util.R8StringHelper;
import java.io.Serializable;
import kotlin.jvm.internal.Intrinsics;
import com.google.gson.annotations.SerializedName;

/* JADX INFO: loaded from: classes.dex */
public final class SignOutModel implements Serializable {

    @SerializedName("redirectUrl")
    private String redirectUrl = "";

    public final String getRedirectUrl() {
        return this.redirectUrl;
    }

    public final void setRedirectUrl(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.redirectUrl = str;
    }

    public String toString() {
        return R8StringHelper.t(new StringBuilder("SignOutModel(redirectUrl='"), this.redirectUrl, "')");
    }
}
