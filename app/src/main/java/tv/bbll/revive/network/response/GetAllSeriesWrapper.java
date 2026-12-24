package tv.bbll.revive.network.response;

import tv.bbll.revive.util.R8StringHelper;
import tv.bbll.revive.model.lane.LaneItemModel;
import java.io.Serializable;
import java.util.List;
import com.google.gson.annotations.SerializedName;

/* JADX INFO: loaded from: classes.dex */
public final class GetAllSeriesWrapper implements Serializable {

    @SerializedName("list")
    private List<LaneItemModel> list;

    public final List<LaneItemModel> getList() {
        return this.list;
    }

    public final void setList(List<LaneItemModel> list) {
        this.list = list;
    }

    public String toString() {
        return R8StringHelper.u(new StringBuilder("GetAllSeriesWrapper(list="), this.list, ')');
    }
}
