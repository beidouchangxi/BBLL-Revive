package tv.bbll.revive.model.live;

import java.io.Serializable;
import java.util.List;
import com.google.gson.annotations.SerializedName;

/* JADX INFO: loaded from: classes.dex */
public final class LiveAreaEntranceWrapper implements Serializable {

    @SerializedName("list")
    private List<LiveAreaCategory> list;

    public final List<LiveAreaCategory> getList() {
        return this.list;
    }

    public final void setList(List<LiveAreaCategory> list) {
        this.list = list;
    }

    public String toString() {
        return new StringBuilder("LiveAreaEntranceWrapper(list=").append(this.list).append(')').toString();
    }
}
