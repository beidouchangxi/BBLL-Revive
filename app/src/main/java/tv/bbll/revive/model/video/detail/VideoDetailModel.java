package tv.bbll.revive.model.video.detail;

import tv.bbll.revive.util.R8StringHelper;
import tv.bbll.revive.model.video.TagModel;
import tv.bbll.revive.model.video.VideoModel;
import java.io.Serializable;
import java.util.List;
import com.google.gson.annotations.SerializedName;

/* JADX INFO: loaded from: classes.dex */
public final class VideoDetailModel implements Serializable {

    @SerializedName("Card")
    private VideoDetailOwnerInfoModel card;

    @SerializedName("Related")
    private List<VideoModel> related;

    @SerializedName("Tags")
    private List<TagModel> tag;

    @SerializedName("View")
    private VideoModel view;

    public final VideoDetailOwnerInfoModel getCard() {
        return this.card;
    }

    public final List<VideoModel> getRelated() {
        return this.related;
    }

    public final List<TagModel> getTag() {
        return this.tag;
    }

    public final VideoModel getView() {
        return this.view;
    }

    public final void setCard(VideoDetailOwnerInfoModel videoDetailOwnerInfoModel) {
        this.card = videoDetailOwnerInfoModel;
    }

    public final void setRelated(List<VideoModel> list) {
        this.related = list;
    }

    public final void setTag(List<TagModel> list) {
        this.tag = list;
    }

    public final void setView(VideoModel videoModel) {
        this.view = videoModel;
    }

    public String toString() {
        StringBuilder sb = new StringBuilder("VideoDetailModel(view=");
        sb.append(this.view);
        sb.append(", card=");
        sb.append(this.card);
        sb.append(", related=");
        return R8StringHelper.u(sb, this.related, ')');
    }
}
