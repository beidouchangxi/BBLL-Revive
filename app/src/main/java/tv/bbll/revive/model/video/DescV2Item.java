package tv.bbll.revive.model.video;

import com.google.gson.annotations.SerializedName;
import java.io.Serializable;

public final class DescV2Item implements Serializable {

    @SerializedName("raw_text")
    private String raw_text = "";

    @SerializedName("type")
    private int type;

    @SerializedName("biz_id")
    private long biz_id;

    public final String getRaw_text() {
        return this.raw_text;
    }

    public final int getType() {
        return this.type;
    }

    public final long getBiz_id() {
        return this.biz_id;
    }

    public final void setRaw_text(String raw_text) {
        this.raw_text = raw_text;
    }

    public final void setType(int type) {
        this.type = type;
    }

    public final void setBiz_id(long biz_id) {
        this.biz_id = biz_id;
    }
}
