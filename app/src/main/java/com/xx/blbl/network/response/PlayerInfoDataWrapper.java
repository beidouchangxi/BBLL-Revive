package com.xx.blbl.network.response;

import com.xx.blbl.model.subtitle.SubtitleWrapper;
import java.io.Serializable;
import com.google.gson.annotations.SerializedName;

public final class PlayerInfoDataWrapper implements Serializable {

    @SerializedName("subtitle")
    private SubtitleWrapper subtitle;

    public final SubtitleWrapper getSubtitle() {
        return this.subtitle;
    }

    public final void setSubtitle(SubtitleWrapper subtitleWrapper) {
        this.subtitle = subtitleWrapper;
    }

    public String toString() {
        return "PlayerInfoDataWrapper(subtitle=" + this.subtitle + ')';
    }
}
