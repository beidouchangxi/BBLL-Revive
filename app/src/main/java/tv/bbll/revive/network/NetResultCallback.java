package tv.bbll.revive.network;

/* JADX INFO: loaded from: classes.dex */
public interface NetResultCallback<T> {
    void onFailure(Throwable th);

    void onResponse(T t7);
}
