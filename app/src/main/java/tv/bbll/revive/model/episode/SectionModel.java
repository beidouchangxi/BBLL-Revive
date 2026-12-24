package tv.bbll.revive.model.episode;

import tv.bbll.revive.util.R8StringHelper;
import java.io.Serializable;
import java.util.List;
import kotlin.jvm.internal.Intrinsics;
import com.google.gson.annotations.SerializedName;

/* JADX INFO: loaded from: classes.dex */
public final class SectionModel implements Serializable {

    @SerializedName("episodes")
    private List<EpisodeModel> episodes;

    @SerializedName("id")
    private long id;

    @SerializedName("title")
    private String title = "";

    @SerializedName("type")
    private int type;

    public final List<EpisodeModel> getEpisodes() {
        return this.episodes;
    }

    public final long getId() {
        return this.id;
    }

    public final String getTitle() {
        return this.title;
    }

    public final int getType() {
        return this.type;
    }

    public final void setEpisodes(List<EpisodeModel> list) {
        this.episodes = list;
    }

    public final void setId(long j7) {
        this.id = j7;
    }

    public final void setTitle(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.title = str;
    }

    public final void setType(int i4) {
        this.type = i4;
    }

    public String toString() {
        StringBuilder sb = new StringBuilder("SectionModel(episodes=");
        sb.append(this.episodes);
        sb.append(", id=");
        sb.append(this.id);
        sb.append(", type=");
        sb.append(this.type);
        sb.append(", title='");
        return R8StringHelper.t(sb, this.title, "')");
    }
}
