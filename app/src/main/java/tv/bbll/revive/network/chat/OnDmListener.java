package tv.bbll.revive.network.chat;

import tv.bbll.revive.model.dm.DmModel;

public interface OnDmListener {
    void onDmReceived(DmModel dm);
}
