package tv.bbll.revive.model.series;

import tv.bbll.revive.util.R8StringHelper;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import kotlin.jvm.internal.Intrinsics;
import com.google.gson.annotations.SerializedName;

/* JADX INFO: loaded from: classes.dex */
public final class UgcSeriesModel implements Serializable {

    @SerializedName("id")
    private long id;

    @SerializedName("sections")
    private List<UgcSectionModel> sections;

    @SerializedName("cover")
    private String cover = "";

    @SerializedName("intro")
    private String intro = "";

    @SerializedName("title")
    private String title = "";

    public final String getCover() {
        return this.cover;
    }

    public final long getId() {
        return this.id;
    }

    public final String getIntro() {
        return this.intro;
    }

    public final List<UgcSectionModel> getRawSections() {
        return this.sections;
    }

    public final List<UgcSectionModel> getSections() {
        int size;
        UgcSectionModel ugcSectionModel;
        List<UgcEpisodeModel> episodes;
        List<UgcSectionModel> list = this.sections;
        if (list != null && (size = list.size()) > 1) {
            ArrayList arrayList = new ArrayList();
            for (int i4 = 0; i4 < size; i4++) {
                UgcSectionModel ugcSectionModel2 = list.get(i4);
                if (ugcSectionModel2 != null && (episodes = ugcSectionModel2.getEpisodes()) != null && !episodes.isEmpty()) {
                    arrayList.addAll(episodes);
                }
            }
            if (!arrayList.isEmpty() && (ugcSectionModel = list.get(0)) != null) {
                UgcSectionModel ugcSectionModel3 = new UgcSectionModel();
                ugcSectionModel3.setId(ugcSectionModel.getId());
                ugcSectionModel3.setSeason_id(ugcSectionModel.getSeason_id());
                String title = ugcSectionModel.getTitle();
                if (title != null) {
                    ugcSectionModel3.setTitle(title);
                }
                ugcSectionModel3.setEpisodes(arrayList);
                ArrayList arrayList2 = new ArrayList();
                arrayList2.add(ugcSectionModel3);
                return arrayList2;
            }
        }
        return list;
    }

    public final String getTitle() {
        return this.title;
    }

    public final void setCover(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.cover = str;
    }

    public final void setId(long j7) {
        this.id = j7;
    }

    public final void setIntro(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.intro = str;
    }

    public final void setSections(List<UgcSectionModel> list) {
        this.sections = list;
    }

    public final void setTitle(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.title = str;
    }

    public String toString() {
        StringBuilder sb = new StringBuilder("UgcSeriesModel(cover='");
        sb.append(this.cover);
        sb.append("', id=");
        sb.append(this.id);
        sb.append(", intro='");
        sb.append(this.intro);
        sb.append("', title='");
        sb.append(this.title);
        sb.append("', sections=");
        return R8StringHelper.u(sb, this.sections, ')');
    }
}
