package com.xx.blbl.network;

import android.text.TextUtils;
import com.franmontiel.persistentcookiejar.PersistentCookieJar;
import com.franmontiel.persistentcookiejar.cache.SetCookieCache;
import com.franmontiel.persistentcookiejar.persistence.SharedPrefsCookiePersistor;
import com.google.gson.Gson;
import com.kuaishou.akdanmaku.data.DanmakuItemData;
import com.kuaishou.akdanmaku.ecs.component.filter.DanmakuFilters;
import com.xx.blbl.AppController;
import com.xx.blbl.model.WbiImage;
import com.xx.blbl.model.common.CheckFavoriteModel;
import com.xx.blbl.model.common.CheckGiveCoinModel;
import com.xx.blbl.model.common.CollectionResultModel;
import com.xx.blbl.model.common.GiveCoinResultModel;
import com.xx.blbl.model.common.TripleActionResultModel;
import com.xx.blbl.model.common.ZoneModel;
import com.xx.blbl.model.favorite.FolderDetailModel;
import com.xx.blbl.model.interaction.InteractionModel;
import com.xx.blbl.model.live.LiveAreaCategoryParent;
import com.xx.blbl.model.live.LivePlayUrlDataModel;
import com.xx.blbl.model.player.PlayInfoModel;
import com.xx.blbl.model.player.WatchingTotalNumberModel;
import com.xx.blbl.model.proto.Dm;
import com.xx.blbl.model.search.SearchAllResponseData;
import com.xx.blbl.model.search.SearchType;
import com.xx.blbl.model.series.AllSeriesFilterModel;
import com.xx.blbl.model.series.AllSeriesFilterOption;
import com.xx.blbl.model.series.CheckUserSeriesResult;
import com.xx.blbl.model.series.EpisodesDetailModel;
import com.xx.blbl.model.series.FollowSeriesResult;
import com.xx.blbl.model.user.CheckRelationModel;
import com.xx.blbl.model.user.ScanQrModel;
import com.xx.blbl.model.user.SignInResultModel;
import com.xx.blbl.model.user.SignOutModel;
import com.xx.blbl.model.user.UserDetailInfoModel;
import com.xx.blbl.model.user.UserInfoModel;
import com.xx.blbl.model.user.UserSpaceInfo;
import com.xx.blbl.model.user.UserStatModel;
import com.xx.blbl.model.video.VideoModel;
import com.xx.blbl.model.video.VideoPvModel;
import com.xx.blbl.model.video.detail.VideoDetailModel;
import com.xx.blbl.network.response.*;
import com.xx.blbl.util.PrefUtil;
import com.xx.blbl.util.R8StringHelper;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import kotlin.jvm.internal.Intrinsics;
import okhttp3.Cookie;
import okhttp3.FormBody;
import okhttp3.Headers;
import okhttp3.Interceptor;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.ResponseBody;
import okhttp3.logging.HttpLoggingInterceptor;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserFactory;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;
import retrofit2.converter.protobuf.ProtoConverterFactory;
import retrofit2.converter.scalars.ScalarsConverterFactory;

public final class NetworkManager {
    private static final String API_BASE = "https://api.bilibili.com/";
    private static final String API_LIVE = "https://api.live.bilibili.com/";
    private static final String API_PASSPORT = "https://passport.bilibili.com/";
    private static final String API_SEARCH = "https://s.search.bilibili.com/";
    private static final String API_VC = "https://api.vc.bilibili.com/";
    public static final String baseUrl = "https://api.bilibili.com/";

    private String biliTicket = "";
    private final SetCookieCache cookieCache;
    private final PersistentCookieJar cookieJar;
    private final SharedPrefsCookiePersistor cookiePersistor;
    private String currentUA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/116.0.0.0 Safari/537.36";
    private final Gson gson;
    private final ApiService netService;
    private String serviceTime = "";
    private final WbiGenerator wbiGenerator = new WbiGenerator();
    private String wbiImageKey = "";
    private String wbiSubKey = "";

    public final class HeaderInterceptor implements Interceptor {
        @Override
        public okhttp3.Response intercept(Chain chain) throws IOException {
            Request req = chain.request().newBuilder()
                .header("Origin", "https://www.bilibili.com")
                .header("Referer", "https://www.bilibili.com")
                .header("User-Agent", NetworkManager.this.currentUA)
                .build();
            return chain.proceed(req);
        }
    }

    public final class HttpCacheInterceptor implements Interceptor {
        @Override
        public okhttp3.Response intercept(Chain chain) throws IOException {
            okhttp3.Response response = chain.proceed(chain.request());
            Headers headers = response.headers();
            List<String> setCookies = headers.values("Set-Cookie");
            if (!setCookies.isEmpty()) {
                AppController.getApp().getSharedPreferences("BLBL", 0)
                    .edit().putStringSet("cookies", new HashSet<>(setCookies)).apply();
            }
            if (response.code() != 200 || response.body() == null) {
                return response;
            }
            String encoding = headers.get("Content-Encoding");
            if (encoding != null && encoding.contains("deflate")) {
                ResponseBody body = response.body();
                MediaType contentType = body.contentType();
                byte[] raw = body.bytes();
                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                try (InflaterInputStream iis = new InflaterInputStream(new ByteArrayInputStream(raw), new Inflater(true))) {
                    byte[] buf = new byte[4096];
                    int n;
                    while ((n = iis.read(buf)) >= 0) {
                        baos.write(buf, 0, n);
                    }
                } catch (IOException e) {
                    e.printStackTrace();
                }
                return response.newBuilder()
                    .body(ResponseBody.create(baos.toByteArray(), contentType))
                    .build();
            }
            return response;
        }
    }

    public NetworkManager() {
        this.cookieCache = new SetCookieCache();
        String savedUA = PrefUtil.getString(AppController.getApp(), "currentUA", "");
        if (!TextUtils.isEmpty(savedUA)) {
            this.currentUA = savedUA;
        } else {
            PrefUtil.putString(AppController.getApp(), "currentUA", this.currentUA);
        }
        this.serviceTime = new SimpleDateFormat("yyyyMMdd", Locale.CHINA).format(new Date());
        this.cookiePersistor = new SharedPrefsCookiePersistor(AppController.getApp());
        this.cookieJar = new PersistentCookieJar(this.cookieCache, this.cookiePersistor);

        OkHttpClient.Builder clientBuilder = new OkHttpClient.Builder()
            .cookieJar(this.cookieJar)
            .addInterceptor(new HeaderInterceptor())
            .addNetworkInterceptor(new HttpCacheInterceptor())
            .retryOnConnectionFailure(true)
            .connectTimeout(30L, TimeUnit.SECONDS)
            .readTimeout(30L, TimeUnit.SECONDS)
            .writeTimeout(30L, TimeUnit.SECONDS);
        if (com.xx.blbl.BuildConfig.DEBUG) {
            HttpLoggingInterceptor logging = new HttpLoggingInterceptor();
            logging.setLevel(HttpLoggingInterceptor.Level.BASIC);
            clientBuilder.addInterceptor(logging);
        }
        OkHttpClient client = clientBuilder.build();

        this.gson = new Gson();
        Retrofit retrofit = new Retrofit.Builder()
            .baseUrl(API_BASE)
            .client(client)
            .addConverterFactory(ScalarsConverterFactory.create())
            .addConverterFactory(ProtoConverterFactory.create())
            .addConverterFactory(GsonConverterFactory.create(this.gson))
            .build();
        this.netService = retrofit.create(ApiService.class);
    }

    private static RequestBody makeFormBody(List<String> keys, List<String> values) {
        FormBody.Builder builder = new FormBody.Builder();
        for (int i = 0; i < keys.size() && i < values.size(); i++) {
            builder.add(keys.get(i), values.get(i));
        }
        return builder.build();
    }

    private final void getAnimation(int i4, long j7, final NetResultCallback<BaseResponse<GetLaneWrapper>> netResultCallback) {
        this.netService.getAnimations(i4, j7).enqueue(new Callback<BaseResponse<GetLaneWrapper>>() { // from class: com.xx.blbl.network.NetworkManager.getAnimation.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<GetLaneWrapper>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                netResultCallback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<GetLaneWrapper>> call, Response<BaseResponse<GetLaneWrapper>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                netResultCallback.onResponse((BaseResponse<GetLaneWrapper>) response.body());
            }
        });
    }

    private final void getCinema(int i4, long j7, final NetResultCallback<BaseResponse<GetLaneWrapper>> netResultCallback) {
        this.netService.getCinema(i4, j7).enqueue(new Callback<BaseResponse<GetLaneWrapper>>() { // from class: com.xx.blbl.network.NetworkManager.getCinema.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<GetLaneWrapper>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                netResultCallback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<GetLaneWrapper>> call, Response<BaseResponse<GetLaneWrapper>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                netResultCallback.onResponse((BaseResponse<GetLaneWrapper>) response.body());
            }
        });
    }

    public final void cancelFollowSeries(long j7, final NetResultCallback<Base2Response<FollowSeriesResult>> callback) {
        Intrinsics.checkNotNullParameter(callback, "callback");
        ArrayList<Cookie> arrayList = (ArrayList) this.cookiePersistor.loadAll();
        if (arrayList.isEmpty()) {
            callback.onFailure(new Throwable("No cookies"));
            return;
        }
        String value = "";
        for (Cookie c0937j : arrayList) {
            if (Intrinsics.areEqual(c0937j.name(), "bili_jct")) {
                value = c0937j.value();
            }
        }
        ArrayList arrayList2 = new ArrayList();
        ArrayList arrayList3 = new ArrayList();
        String value2 = String.valueOf(j7);
        Intrinsics.checkNotNullParameter(value2, "value");
        arrayList2.add("season_id");
        arrayList3.add(value2);
        Intrinsics.checkNotNullParameter(value, "value");
        arrayList2.add("csrf");
        arrayList3.add(value);
        this.netService.cancelFollowSeries(makeFormBody(arrayList2, arrayList3)).enqueue(new Callback<Base2Response<FollowSeriesResult>>() { // from class: com.xx.blbl.network.NetworkManager.cancelFollowSeries.1
            @Override // retrofit2.Callback
            public void onFailure(Call<Base2Response<FollowSeriesResult>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<Base2Response<FollowSeriesResult>> call, Response<Base2Response<FollowSeriesResult>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((Base2Response<FollowSeriesResult>) response.body());
            }
        });
    }

    public final void checkSeriesUserState(@retrofit2.http.Query("season_id") Long l7, @retrofit2.http.Query("ep_id") Long l8, final NetResultCallback<Base2Response<CheckUserSeriesResult>> callback) {
        Intrinsics.checkNotNullParameter(callback, "callback");
        this.netService.checkSeriesUserStat(l7, l8, System.currentTimeMillis()).enqueue(new Callback<Base2Response<CheckUserSeriesResult>>() { // from class: com.xx.blbl.network.NetworkManager.checkSeriesUserState.1
            @Override // retrofit2.Callback
            public void onFailure(Call<Base2Response<CheckUserSeriesResult>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<Base2Response<CheckUserSeriesResult>> call, Response<Base2Response<CheckUserSeriesResult>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((Base2Response<CheckUserSeriesResult>) response.body());
            }
        });
    }

    public final void checkSignInResult(String key, final NetResultCallback<BaseResponse<SignInResultModel>> callback) {
        Intrinsics.checkNotNullParameter(key, "key");
        Intrinsics.checkNotNullParameter(callback, "callback");
        this.netService.checkSignInResult("https://passport.bilibili.com/x/passport-login/web/qrcode/poll", key).enqueue(new Callback<BaseResponse<SignInResultModel>>() { // from class: com.xx.blbl.network.NetworkManager.checkSignInResult.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<SignInResultModel>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<SignInResultModel>> call, Response<BaseResponse<SignInResultModel>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<SignInResultModel>) response.body());
            }
        });
    }

    public final void checkUserRelation(String targetMid, final NetResultCallback<BaseResponse<CheckRelationModel>> callback) {
        Intrinsics.checkNotNullParameter(targetMid, "targetMid");
        Intrinsics.checkNotNullParameter(callback, "callback");
        this.netService.checkUserRelation(targetMid).enqueue(new Callback<BaseResponse<CheckRelationModel>>() { // from class: com.xx.blbl.network.NetworkManager.checkUserRelation.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<CheckRelationModel>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<CheckRelationModel>> call, Response<BaseResponse<CheckRelationModel>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<CheckRelationModel>) response.body());
            }
        });
    }

    public final void collection(long j7, boolean z7, String fid, final NetResultCallback<BaseResponse<CollectionResultModel>> callback) {
        Intrinsics.checkNotNullParameter(fid, "fid");
        Intrinsics.checkNotNullParameter(callback, "callback");
        ArrayList<Cookie> arrayList = (ArrayList) this.cookiePersistor.loadAll();
        if (arrayList.isEmpty()) {
            callback.onFailure(new Throwable("No cookies"));
            return;
        }
        String str = "";
        for (Cookie c0937j : arrayList) {
            if (Intrinsics.areEqual(c0937j.name(), "bili_jct")) {
                str = c0937j.value();
            }
        }
        FormBody.Builder vVar = new FormBody.Builder();
        vVar.add("rid", String.valueOf(j7));
        vVar.add("type", "2");
        vVar.add("csrf", str);
        vVar.add("platform", "web");
        vVar.add("eab_x", "1");
        vVar.add("gaia_source", "web_normal");
        vVar.add("ga", "1");
        if (z7) {
            vVar.add("add_media_ids", fid);
        } else {
            vVar.add("del_media_ids", fid);
        }
        this.netService.collection(vVar.build()).enqueue(new Callback<BaseResponse<CollectionResultModel>>() { // from class: com.xx.blbl.network.NetworkManager.collection.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<CollectionResultModel>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<CollectionResultModel>> call, Response<BaseResponse<CollectionResultModel>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<CollectionResultModel>) response.body());
            }
        });
    }

    public final void followSeries(long j7, final NetResultCallback<Base2Response<FollowSeriesResult>> callback) {
        Intrinsics.checkNotNullParameter(callback, "callback");
        ArrayList<Cookie> arrayList = (ArrayList) this.cookiePersistor.loadAll();
        if (arrayList.isEmpty()) {
            callback.onFailure(new Throwable("No cookies"));
            return;
        }
        String value = "";
        for (Cookie c0937j : arrayList) {
            if (Intrinsics.areEqual(c0937j.name(), "bili_jct")) {
                value = c0937j.value();
            }
        }
        ArrayList arrayList2 = new ArrayList();
        ArrayList arrayList3 = new ArrayList();
        String value2 = String.valueOf(j7);
        Intrinsics.checkNotNullParameter(value2, "value");
        arrayList2.add("season_id");
        arrayList3.add(value2);
        Intrinsics.checkNotNullParameter(value, "value");
        arrayList2.add("csrf");
        arrayList3.add(value);
        this.netService.followSeries(makeFormBody(arrayList2, arrayList3)).enqueue(new Callback<Base2Response<FollowSeriesResult>>() { // from class: com.xx.blbl.network.NetworkManager.followSeries.1
            @Override // retrofit2.Callback
            public void onFailure(Call<Base2Response<FollowSeriesResult>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<Base2Response<FollowSeriesResult>> call, Response<Base2Response<FollowSeriesResult>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((Base2Response<FollowSeriesResult>) response.body());
            }
        });
    }

    public final void getAllDynamic(int i4, Long l7, final NetResultCallback<BaseResponse<AllDynamicResponse>> callback) {
        Intrinsics.checkNotNullParameter(callback, "callback");
        this.netService.getAllDynamic(l7, i4).enqueue(new Callback<BaseResponse<AllDynamicResponse>>() { // from class: com.xx.blbl.network.NetworkManager.getAllDynamic.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<AllDynamicResponse>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<AllDynamicResponse>> call, Response<BaseResponse<AllDynamicResponse>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<AllDynamicResponse>) response.body());
            }
        });
    }

    public final void getAllSeries(int i4, int i7, List<AllSeriesFilterModel> filters, final NetResultCallback<BaseResponse<GetAllSeriesWrapper>> callback) {
        Intrinsics.checkNotNullParameter(filters, "filters");
        Intrinsics.checkNotNullParameter(callback, "callback");
        HashMap map = new HashMap();
        map.put("st", String.valueOf(i7));
        map.put("season_type", String.valueOf(i7));
        map.put("page", String.valueOf(i4));
        map.put("pagesize", "24");
        map.put("type", "1");
        map.put("sort", "0");
        for (AllSeriesFilterModel allSeriesFilterModel : filters) {
            List<AllSeriesFilterOption> options = allSeriesFilterModel.getOptions();
            if (options != null && allSeriesFilterModel.getCurrentSelect() >= 0 && allSeriesFilterModel.getCurrentSelect() < options.size()) {
                map.put(allSeriesFilterModel.getKey(), options.get(allSeriesFilterModel.getCurrentSelect()).getValue());
            }
        }
        this.netService.getAllSeries(map).enqueue(new Callback<BaseResponse<GetAllSeriesWrapper>>() { // from class: com.xx.blbl.network.NetworkManager.getAllSeries.2
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<GetAllSeriesWrapper>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<GetAllSeriesWrapper>> call, Response<BaseResponse<GetAllSeriesWrapper>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<GetAllSeriesWrapper>) response.body());
            }
        });
    }

    public final void getBiliTicket(final NetResultCallback<BaseResponse<GetBiliTicketWrapper>> callback) throws NoSuchAlgorithmException, InvalidKeyException {
        Intrinsics.checkNotNullParameter(callback, "callback");
        ArrayList<Cookie> arrayList = (ArrayList) this.cookiePersistor.loadAll();
        if (arrayList.isEmpty()) {
            callback.onFailure(new Throwable("No cookies"));
            return;
        }
        String str = "";
        for (Cookie c0937j : arrayList) {
            if (Intrinsics.areEqual(c0937j.name(), "bili_jct")) {
                str = c0937j.value();
            }
        }
        long jCurrentTimeMillis = System.currentTimeMillis() / ((long) 1000);
        String strO = R8StringHelper.o("ts", jCurrentTimeMillis);
        Mac mac = Mac.getInstance("HmacSHA256");
        Charset charset = StandardCharsets.UTF_8;
        mac.init(new SecretKeySpec("XgwSnGZ1p".getBytes(charset), "HmacSHA256"));
        byte[] bArrDoFinal = mac.doFinal(strO.getBytes(charset));
        StringBuilder sb = new StringBuilder();
        for (byte b5 : bArrDoFinal) {
            String hexString = Integer.toHexString(b5 & 255);
            if (hexString.length() == 1) {
                sb.append('0');
            }
            sb.append(hexString);
        }
        String string = sb.toString();
        ApiService apiService = this.netService;
        Intrinsics.checkNotNull(string);
        apiService.getBiliTicket("ec02", string, jCurrentTimeMillis, str).enqueue(new Callback<BaseResponse<GetBiliTicketWrapper>>() { // from class: com.xx.blbl.network.NetworkManager.getBiliTicket.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<GetBiliTicketWrapper>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<GetBiliTicketWrapper>> call, Response<BaseResponse<GetBiliTicketWrapper>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<GetBiliTicketWrapper>) response.body());
            }
        });
    }

    public final void getCaptcha(final NetResultCallback<String> callback) {
        Intrinsics.checkNotNullParameter(callback, "callback");
        this.netService.getCaptcha("http://passport.bilibili.com/x/passport-login/captcha", "main_web").enqueue(new Callback<String>() { // from class: com.xx.blbl.network.NetworkManager.getCaptcha.1
            @Override // retrofit2.Callback
            public void onFailure(Call<String> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<String> call, Response<String> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((String) response.body());
            }
        });
    }

    public final SharedPrefsCookiePersistor getCookiePersistor() {
        return this.cookiePersistor;
    }

    public final String getCurrentUA() {
        return this.currentUA;
    }

    public final void getDm(long j7, final NetResultCallback<List<DanmakuItemData>> callback) {
        Intrinsics.checkNotNullParameter(callback, "callback");
        this.netService.getDanmaku(j7).enqueue(new Callback<String>() { // from class: com.xx.blbl.network.NetworkManager.getDm.1
            @Override // retrofit2.Callback
            public void onFailure(Call<String> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<String> call, Response<String> response) {
                int i4;
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                try {
                    XmlPullParserFactory xmlPullParserFactoryNewInstance = XmlPullParserFactory.newInstance();
                    xmlPullParserFactoryNewInstance.setNamespaceAware(true);
                    XmlPullParser xmlPullParserNewPullParser = xmlPullParserFactoryNewInstance.newPullParser();
                    xmlPullParserNewPullParser.setInput(new StringReader((String) response.body()));
                    int eventType = xmlPullParserNewPullParser.getEventType();
                    ArrayList arrayList = new ArrayList();
                    int i7 = 0;
                    String attributeValue = "";
                    String str = attributeValue;
                    boolean zA = false;
                    long j8 = 1;
                    while (eventType != 1) {
                        if (eventType == 2) {
                            zA = Intrinsics.areEqual(xmlPullParserNewPullParser.getName(), "d");
                            if (zA) {
                                attributeValue = xmlPullParserNewPullParser.getAttributeValue(null, "p");
                                Intrinsics.checkNotNullExpressionValue(attributeValue, "getAttributeValue(...)");
                                str = "";
                            } else {
                                attributeValue = "";
                                str = attributeValue;
                            }
                        } else if (eventType == 3) {
                            List listL = Arrays.asList(attributeValue.split(","));
                            if (zA && listL.size() > 8) {
                                double d = Double.parseDouble((String) listL.get(i7)) * ((double) 1000);
                                int i8 = Integer.parseInt((String) listL.get(1));
                                int i9 = Integer.parseInt((String) listL.get(2));
                                int i10 = Integer.parseInt((String) listL.get(3));
                                if (Double.isNaN(d)) {
                                    throw new IllegalArgumentException("Cannot round NaN value.");
                                }
                                long jRound = Math.round(d);
                                if (i8 != 4) {
                                    i4 = i8 != 5 ? 1 : 5;
                                } else {
                                    i4 = 4;
                                }
                                arrayList.add(new DanmakuItemData(j8, jRound, str, i4, i9, i10, 0, 0, 0, null, 0));
                            }
                        } else if (eventType == 4) {
                            String text = xmlPullParserNewPullParser.getText();
                            Intrinsics.checkNotNullExpressionValue(text, "getText(...)");
                            str = text;
                        }
                        j8++;
                        eventType = xmlPullParserNewPullParser.next();
                        i7 = 0;
                    }
                    callback.onResponse(arrayList);
                } catch (Exception e) {
                    e.printStackTrace();
                    callback.onFailure(e);
                }
            }
        });
    }

    public final void getFavoriteDetail(long j7, final NetResultCallback<BaseResponse<FolderDetailModel>> callback) {
        Intrinsics.checkNotNullParameter(callback, "callback");
        this.netService.getFavoriteDetail(j7).enqueue(new Callback<BaseResponse<FolderDetailModel>>() { // from class: com.xx.blbl.network.NetworkManager.getFavoriteDetail.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<FolderDetailModel>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<FolderDetailModel>> call, Response<BaseResponse<FolderDetailModel>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<FolderDetailModel>) response.body());
            }
        });
    }

    public final void getFavoriteFolderDetail(long j7, int i4, int i7, final NetResultCallback<BaseResponse<FavoriteFolderDetailWrapper>> callback) {
        Intrinsics.checkNotNullParameter(callback, "callback");
        this.netService.getFavoriteFolderDetail(j7, i4, i7, "mtime", 0, "web", "jsonp").enqueue(new Callback<BaseResponse<FavoriteFolderDetailWrapper>>() { // from class: com.xx.blbl.network.NetworkManager.getFavoriteFolderDetail.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<FavoriteFolderDetailWrapper>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<FavoriteFolderDetailWrapper>> call, Response<BaseResponse<FavoriteFolderDetailWrapper>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<FavoriteFolderDetailWrapper>) response.body());
            }
        });
    }

    public final void getFavoriteFolders(long j7, final NetResultCallback<BaseResponse<FavoriteFoldersWrapper>> callback) {
        Intrinsics.checkNotNullParameter(callback, "callback");
        this.netService.getFavoritesFolder(j7, 2).enqueue(new Callback<BaseResponse<FavoriteFoldersWrapper>>() { // from class: com.xx.blbl.network.NetworkManager.getFavoriteFolders.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<FavoriteFoldersWrapper>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<FavoriteFoldersWrapper>> call, Response<BaseResponse<FavoriteFoldersWrapper>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<FavoriteFoldersWrapper>) response.body());
            }
        });
    }

    public final void getFollower(String userId, int i4, final NetResultCallback<BaseResponse<GetFollowUserWrapper>> callback) {
        Intrinsics.checkNotNullParameter(userId, "userId");
        Intrinsics.checkNotNullParameter(callback, "callback");
        this.netService.getFollower(userId, i4, 50).enqueue(new Callback<BaseResponse<GetFollowUserWrapper>>() { // from class: com.xx.blbl.network.NetworkManager.getFollower.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<GetFollowUserWrapper>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<GetFollowUserWrapper>> call, Response<BaseResponse<GetFollowUserWrapper>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<GetFollowUserWrapper>) response.body());
            }
        });
    }

    public final void getFollowing(final NetResultCallback<BaseResponse<FollowingResponse>> callback) {
        Intrinsics.checkNotNullParameter(callback, "callback");
        this.netService.getUserFollowing("https://api.vc.bilibili.com/dynamic_svr/v1/dynamic_svr/w_dyn_uplist", 0).enqueue(new Callback<BaseResponse<FollowingResponse>>() { // from class: com.xx.blbl.network.NetworkManager.getFollowing.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<FollowingResponse>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<FollowingResponse>> call, Response<BaseResponse<FollowingResponse>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<FollowingResponse>) response.body());
            }
        });
    }

    public final void getFollowing(String userId, int i4, final NetResultCallback<BaseResponse<GetFollowUserWrapper>> callback) {
        Intrinsics.checkNotNullParameter(userId, "userId");
        Intrinsics.checkNotNullParameter(callback, "callback");
        this.netService.getFollowing(userId, i4, 50).enqueue(new Callback<BaseResponse<GetFollowUserWrapper>>() { // from class: com.xx.blbl.network.NetworkManager.getFollowing.2
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<GetFollowUserWrapper>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<GetFollowUserWrapper>> call, Response<BaseResponse<GetFollowUserWrapper>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<GetFollowUserWrapper>) response.body());
            }
        });
    }

    public final void getHistory(long j7, int i4, final NetResultCallback<BaseResponse<HistoryListResponse>> callback) {
        Intrinsics.checkNotNullParameter(callback, "callback");
        this.netService.getHistory(j7, i4).enqueue(new Callback<BaseResponse<HistoryListResponse>>() { // from class: com.xx.blbl.network.NetworkManager.getHistory.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<HistoryListResponse>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<HistoryListResponse>> call, Response<BaseResponse<HistoryListResponse>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<HistoryListResponse>) response.body());
            }
        });
    }

    public final void getHotVideos(int i4, int i7, final NetResultCallback<BaseResponse<ListDataModel<VideoModel>>> callback) {
        Intrinsics.checkNotNullParameter(callback, "callback");
        this.netService.getHotList(i4, i7).enqueue(new Callback<BaseResponse<ListDataModel<VideoModel>>>() { // from class: com.xx.blbl.network.NetworkManager.getHotVideos.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<ListDataModel<VideoModel>>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<ListDataModel<VideoModel>>> call, Response<BaseResponse<ListDataModel<VideoModel>>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<ListDataModel<VideoModel>>) response.body());
            }
        });
    }

    public final void getInteractionVideoInfo(Long l7, String str, String graph_version, long j7, final NetResultCallback<BaseResponse<InteractionModel>> callback) {
        Intrinsics.checkNotNullParameter(graph_version, "graph_version");
        Intrinsics.checkNotNullParameter(callback, "callback");
        this.netService.getInteractionVideoInfo(l7, str, graph_version, j7).enqueue(new Callback<BaseResponse<InteractionModel>>() { // from class: com.xx.blbl.network.NetworkManager.getInteractionVideoInfo.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<InteractionModel>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<InteractionModel>> call, Response<BaseResponse<InteractionModel>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<InteractionModel>) response.body());
            }
        });
    }

    public final void getLane(int i4, int i7, long j7, NetResultCallback<BaseResponse<GetLaneWrapper>> callback) {
        Intrinsics.checkNotNullParameter(callback, "callback");
        if (i4 == 2) {
            getCinema(i7, j7, callback);
        } else {
            getAnimation(i7, j7, callback);
        }
    }

    public final void getLaterWatch(final NetResultCallback<BaseResponse<LaterWatchWrapper>> callback) {
        Intrinsics.checkNotNullParameter(callback, "callback");
        this.netService.getLaterWatch().enqueue(new Callback<BaseResponse<LaterWatchWrapper>>() { // from class: com.xx.blbl.network.NetworkManager.getLaterWatch.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<LaterWatchWrapper>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<LaterWatchWrapper>> call, Response<BaseResponse<LaterWatchWrapper>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<LaterWatchWrapper>) response.body());
            }
        });
    }

    public final void getLiveArea(final NetResultCallback<BaseResponse<List<LiveAreaCategoryParent>>> callback) {
        Intrinsics.checkNotNullParameter(callback, "callback");
        this.netService.getLiveArea("https://api.live.bilibili.com/room/v1/Area/getList").enqueue(new Callback<BaseResponse<List<LiveAreaCategoryParent>>>() { // from class: com.xx.blbl.network.NetworkManager.getLiveArea.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<List<LiveAreaCategoryParent>>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<List<LiveAreaCategoryParent>>> call, Response<BaseResponse<List<LiveAreaCategoryParent>>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<List<LiveAreaCategoryParent>>) response.body());
            }
        });
    }

    public final void getLiveCategoryDetailList(long j7, long j8, int i4, final NetResultCallback<BaseResponse<LiveCategoryDetailListWrapper>> callback) {
        Intrinsics.checkNotNullParameter(callback, "callback");
        this.netService.getLiveCategoryDetailList("https://api.live.bilibili.com/room/v3/area/getRoomList", "web", j8, j7, i4).enqueue(new Callback<BaseResponse<LiveCategoryDetailListWrapper>>() { // from class: com.xx.blbl.network.NetworkManager.getLiveCategoryDetailList.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<LiveCategoryDetailListWrapper>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<LiveCategoryDetailListWrapper>> call, Response<BaseResponse<LiveCategoryDetailListWrapper>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<LiveCategoryDetailListWrapper>) response.body());
            }
        });
    }

    public final void getLiveChatRoomUrl(long j7, final NetResultCallback<BaseResponse<ChatRoomWrapper>> callback) {
        Intrinsics.checkNotNullParameter(callback, "callback");
        HashMap<String, String> map = new HashMap<>();
        map.put("id", String.valueOf(j7));
        map.put("type", "0");
        this.netService.getLiveChatRoomUrlWithWbi(this.wbiGenerator.generatorWbi(map, this.wbiImageKey, this.wbiSubKey)).enqueue(new Callback<BaseResponse<ChatRoomWrapper>>() { // from class: com.xx.blbl.network.NetworkManager.getLiveChatRoomUrl.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<ChatRoomWrapper>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<ChatRoomWrapper>> call, Response<BaseResponse<ChatRoomWrapper>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<ChatRoomWrapper>) response.body());
            }
        });
    }

    public final void getLiveList(final NetResultCallback<BaseResponse<LiveListWrapper>> callback) {
        Intrinsics.checkNotNullParameter(callback, "callback");
        this.netService.getLiveList("https://api.live.bilibili.com/xlive/web-interface/v1/index/getList", "web").enqueue(new Callback<BaseResponse<LiveListWrapper>>() { // from class: com.xx.blbl.network.NetworkManager.getLiveList.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<LiveListWrapper>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<LiveListWrapper>> call, Response<BaseResponse<LiveListWrapper>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<LiveListWrapper>) response.body());
            }
        });
    }

    public final void getLiveUrl(long j7, int i4, final NetResultCallback<BaseResponse<LivePlayUrlDataModel>> callback) {
        Intrinsics.checkNotNullParameter(callback, "callback");
        this.netService.getLivePlayInfo("https://api.live.bilibili.com/room/v1/Room/playUrl", j7, "web", i4).enqueue(new Callback<BaseResponse<LivePlayUrlDataModel>>() { // from class: com.xx.blbl.network.NetworkManager.getLiveUrl.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<LivePlayUrlDataModel>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<LivePlayUrlDataModel>> call, Response<BaseResponse<LivePlayUrlDataModel>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<LivePlayUrlDataModel>) response.body());
            }
        });
    }

    public final void getMainPage() {
        this.netService.getMainPage("https://www.bilibili.com/").enqueue(new Callback<String>() { // from class: com.xx.blbl.network.NetworkManager.getMainPage.1
            @Override // retrofit2.Callback
            public void onFailure(Call<String> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<String> call, Response<String> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
            }
        });
    }

    public final void getMyFollowingSeries(int i4, int i7, int i8, long j7, final NetResultCallback<BaseResponse<MyFollowingResponseWrapper>> callback) {
        Intrinsics.checkNotNullParameter(callback, "callback");
        this.netService.getMyFollowingSeries(i4, 0, i7, i8, j7, System.currentTimeMillis()).enqueue(new Callback<BaseResponse<MyFollowingResponseWrapper>>() { // from class: com.xx.blbl.network.NetworkManager.getMyFollowingSeries.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<MyFollowingResponseWrapper>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<MyFollowingResponseWrapper>> call, Response<BaseResponse<MyFollowingResponseWrapper>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<MyFollowingResponseWrapper>) response.body());
            }
        });
    }

    public final void getPlayerInfo(Long l7, String str, long j7, final NetResultCallback<BaseResponse<PlayerInfoDataWrapper>> callback) {
        Intrinsics.checkNotNullParameter(callback, "callback");
        this.netService.getPlayerInfo(l7, str, j7).enqueue(new Callback<BaseResponse<PlayerInfoDataWrapper>>() { // from class: com.xx.blbl.network.NetworkManager.getPlayerInfo.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<PlayerInfoDataWrapper>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<PlayerInfoDataWrapper>> call, Response<BaseResponse<PlayerInfoDataWrapper>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<PlayerInfoDataWrapper>) response.body());
            }
        });
    }

    public final void getPlayerInfoWbi(Long l7, String str, long j7, final NetResultCallback<BaseResponse<PlayerInfoDataWrapper>> callback) {
        Intrinsics.checkNotNullParameter(callback, "callback");
        HashMap<String, String> map = new HashMap<>();
        if (l7 != null) {
            map.put("avid", String.valueOf(l7.longValue()));
        }
        if (str != null) {
            map.put("bvid", str);
        }
        map.put("cid", String.valueOf(j7));
        this.netService.getPlayerInfoWbi(this.wbiGenerator.generatorWbi(map, this.wbiImageKey, this.wbiSubKey)).enqueue(new Callback<BaseResponse<PlayerInfoDataWrapper>>() { // from class: com.xx.blbl.network.NetworkManager.getPlayerInfoWbi.3
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<PlayerInfoDataWrapper>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<PlayerInfoDataWrapper>> call, Response<BaseResponse<PlayerInfoDataWrapper>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<PlayerInfoDataWrapper>) response.body());
            }
        });
    }

    public final void getQRLoginInfo(final NetResultCallback<BaseResponse<ScanQrModel>> callback) {
        Intrinsics.checkNotNullParameter(callback, "callback");
        this.netService.getSignInQrCode("https://passport.bilibili.com/x/passport-login/web/qrcode/generate").enqueue(new Callback<BaseResponse<ScanQrModel>>() { // from class: com.xx.blbl.network.NetworkManager.getQRLoginInfo.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<ScanQrModel>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<ScanQrModel>> call, Response<BaseResponse<ScanQrModel>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<ScanQrModel>) response.body());
            }
        });
    }

    public final void getRanking(int i4, final NetResultCallback<BaseResponse<ListDataModel<VideoModel>>> callback) {
        Intrinsics.checkNotNullParameter(callback, "callback");
        this.netService.getRanking(i4, "all").enqueue(new Callback<BaseResponse<ListDataModel<VideoModel>>>() { // from class: com.xx.blbl.network.NetworkManager.getRanking.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<ListDataModel<VideoModel>>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<ListDataModel<VideoModel>>> call, Response<BaseResponse<ListDataModel<VideoModel>>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<ListDataModel<VideoModel>>) response.body());
            }
        });
    }

    public final void getRecommendVideos(int i4, int i7, final NetResultCallback<BaseResponse<RecommendListDataModel<VideoModel>>> callback) {
        Intrinsics.checkNotNullParameter(callback, "callback");
        this.netService.getRecommendList(i4, i7, "V1", i4, 1).enqueue(new Callback<BaseResponse<RecommendListDataModel<VideoModel>>>() { // from class: com.xx.blbl.network.NetworkManager.getRecommendVideos.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<RecommendListDataModel<VideoModel>>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<RecommendListDataModel<VideoModel>>> call, Response<BaseResponse<RecommendListDataModel<VideoModel>>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<RecommendListDataModel<VideoModel>>) response.body());
            }
        });
    }

    public final void getRelatedVideo(Long l7, String str, final NetResultCallback<BaseResponse<List<VideoModel>>> callback) {
        Intrinsics.checkNotNullParameter(callback, "callback");
        this.netService.getRelated(l7, str).enqueue(new Callback<BaseResponse<List<VideoModel>>>() { // from class: com.xx.blbl.network.NetworkManager.getRelatedVideo.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<List<VideoModel>>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<List<VideoModel>>> call, Response<BaseResponse<List<VideoModel>>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<List<VideoModel>>) response.body());
            }
        });
    }

    public final void getSearchHotWord(final NetResultCallback<HotWordWrapper> callback) {
        Intrinsics.checkNotNullParameter(callback, "callback");
        this.netService.retrieveHotWordForSearch("https://s.search.bilibili.com/main/hotword").enqueue(new Callback<HotWordWrapper>() { // from class: com.xx.blbl.network.NetworkManager.getSearchHotWord.1
            @Override // retrofit2.Callback
            public void onFailure(Call<HotWordWrapper> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<HotWordWrapper> call, Response<HotWordWrapper> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((HotWordWrapper) response.body());
            }
        });
    }

    public final void getSearchSuggest(String term, final NetResultCallback<Base2Response<SearchSuggestWrapper>> callback) {
        Intrinsics.checkNotNullParameter(term, "term");
        Intrinsics.checkNotNullParameter(callback, "callback");
        this.netService.getSearchSuggest("https://s.search.bilibili.com/main/suggest", term, "v1").enqueue(new Callback<Base2Response<SearchSuggestWrapper>>() { // from class: com.xx.blbl.network.NetworkManager.getSearchSuggest.1
            @Override // retrofit2.Callback
            public void onFailure(Call<Base2Response<SearchSuggestWrapper>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<Base2Response<SearchSuggestWrapper>> call, Response<Base2Response<SearchSuggestWrapper>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((Base2Response<SearchSuggestWrapper>) response.body());
            }
        });
    }

    public final void getSeriesTimeLine(final NetResultCallback<GetTimeLineWrapper> callback) {
        Intrinsics.checkNotNullParameter(callback, "callback");
        this.netService.getSeriesTimeLine(1, 6, 6).enqueue(new Callback<GetTimeLineWrapper>() { // from class: com.xx.blbl.network.NetworkManager.getSeriesTimeLine.1
            @Override // retrofit2.Callback
            public void onFailure(Call<GetTimeLineWrapper> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<GetTimeLineWrapper> call, Response<GetTimeLineWrapper> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((GetTimeLineWrapper) response.body());
            }
        });
    }

    public final String getServiceTime() {
        return this.serviceTime;
    }

    public final void getSubtitle(String url, final NetResultCallback<SubtitleResponse> callback) {
        Intrinsics.checkNotNullParameter(url, "url");
        Intrinsics.checkNotNullParameter(callback, "callback");
        this.netService.getSubtitle(url).enqueue(new Callback<SubtitleResponse>() { // from class: com.xx.blbl.network.NetworkManager.getSubtitle.1
            @Override // retrofit2.Callback
            public void onFailure(Call<SubtitleResponse> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<SubtitleResponse> call, Response<SubtitleResponse> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((SubtitleResponse) response.body());
            }
        });
    }

    public final void getUserDetailInfo(final NetResultCallback<BaseResponse<UserDetailInfoModel>> callback) {
        Intrinsics.checkNotNullParameter(callback, "callback");
        this.netService.getUserDetailInfo().enqueue(new Callback<BaseResponse<UserDetailInfoModel>>() { // from class: com.xx.blbl.network.NetworkManager.getUserDetailInfo.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<UserDetailInfoModel>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<UserDetailInfoModel>> call, Response<BaseResponse<UserDetailInfoModel>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<UserDetailInfoModel>) response.body());
            }
        });
    }

    public final void getUserDynamic(String userId, int i4, int i7, final NetResultCallback<BaseResponse<UserDynamicResponse>> callback) {
        Intrinsics.checkNotNullParameter(userId, "userId");
        Intrinsics.checkNotNullParameter(callback, "callback");
        this.netService.getUserDynamic(userId, i4, i7).enqueue(new Callback<BaseResponse<UserDynamicResponse>>() { // from class: com.xx.blbl.network.NetworkManager.getUserDynamic.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<UserDynamicResponse>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<UserDynamicResponse>> call, Response<BaseResponse<UserDynamicResponse>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<UserDynamicResponse>) response.body());
            }
        });
    }

    public final void getUserInfo(final NetResultCallback<BaseResponse<UserInfoModel>> callback) {
        Intrinsics.checkNotNullParameter(callback, "callback");
        this.netService.getUserInfo().enqueue(new Callback<BaseResponse<UserInfoModel>>() { // from class: com.xx.blbl.network.NetworkManager.getUserInfo.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<UserInfoModel>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<UserInfoModel>> call, Response<BaseResponse<UserInfoModel>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<UserInfoModel>) response.body());
            }
        });
    }

    public final void getUserSpace(String mid, final NetResultCallback<BaseResponse<UserSpaceInfo>> callback) {
        Intrinsics.checkNotNullParameter(mid, "mid");
        Intrinsics.checkNotNullParameter(callback, "callback");
        HashMap<String, String> map = new HashMap<>();
        map.put("mid", mid);
        map.put("platform", "web");
        map.put("web_location", "1550101");
        map.put("token", "");
        this.netService.getUserSpace(this.wbiGenerator.generatorWbi(map, this.wbiImageKey, this.wbiSubKey)).enqueue(new Callback<BaseResponse<UserSpaceInfo>>() { // from class: com.xx.blbl.network.NetworkManager.getUserSpace.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<UserSpaceInfo>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<UserSpaceInfo>> call, Response<BaseResponse<UserSpaceInfo>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<UserSpaceInfo>) response.body());
            }
        });
    }

    public final void getUserStat(final NetResultCallback<BaseResponse<UserStatModel>> callback) {
        Intrinsics.checkNotNullParameter(callback, "callback");
        this.netService.getUserStat().enqueue(new Callback<BaseResponse<UserStatModel>>() { // from class: com.xx.blbl.network.NetworkManager.getUserStat.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<UserStatModel>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<UserStatModel>> call, Response<BaseResponse<UserStatModel>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<UserStatModel>) response.body());
            }
        });
    }

    public final void getVideoComment(long j7, long j8, int i4, final NetResultCallback<Dm.DmSegMobileReply> callback) {
        Intrinsics.checkNotNullParameter(callback, "callback");
        this.netService.getVideoComment(1, j7, j8, i4).enqueue(new Callback<Dm.DmSegMobileReply>() { // from class: com.xx.blbl.network.NetworkManager.getVideoComment.1
            @Override // retrofit2.Callback
            public void onFailure(Call<Dm.DmSegMobileReply> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<Dm.DmSegMobileReply> call, Response<Dm.DmSegMobileReply> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((Dm.DmSegMobileReply) response.body());
            }
        });
    }

    public final void getVideoCommentWbi(long j7, long j8, int i4, final NetResultCallback<Dm.DmSegMobileReply> callback) {
        Intrinsics.checkNotNullParameter(callback, "callback");
        HashMap<String, String> map = new HashMap<>();
        map.put("type", "1");
        map.put("oid", String.valueOf(j7));
        map.put("pid", String.valueOf(j8));
        map.put("segment_index", String.valueOf(i4));
        this.netService.getVideoCommentWbi(this.wbiGenerator.generatorWbi(map, this.wbiImageKey, this.wbiSubKey)).enqueue(new Callback<Dm.DmSegMobileReply>() { // from class: com.xx.blbl.network.NetworkManager.getVideoCommentWbi.1
            @Override // retrofit2.Callback
            public void onFailure(Call<Dm.DmSegMobileReply> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<Dm.DmSegMobileReply> call, Response<Dm.DmSegMobileReply> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((Dm.DmSegMobileReply) response.body());
            }
        });
    }

    public final void getVideoDetail(Long l7, String str, final NetResultCallback<BaseResponse<VideoDetailModel>> callback) {
        Intrinsics.checkNotNullParameter(callback, "callback");
        if (TextUtils.isEmpty(str)) {
            str = null;
        } else {
            l7 = null;
        }
        this.netService.getVideoDetail(l7, str).enqueue(new Callback<BaseResponse<VideoDetailModel>>() { // from class: com.xx.blbl.network.NetworkManager.getVideoDetail.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<VideoDetailModel>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<VideoDetailModel>> call, Response<BaseResponse<VideoDetailModel>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<VideoDetailModel>) response.body());
            }
        });
    }

    public final void getVideoEpisodes(@retrofit2.http.Query("season_id") Long l7, @retrofit2.http.Query("ep_id") Long l8, final NetResultCallback<Base2Response<EpisodesDetailModel>> callback) {
        Intrinsics.checkNotNullParameter(callback, "callback");
        this.netService.getVideoEpisodes(l7, l8).enqueue(new Callback<Base2Response<EpisodesDetailModel>>() { // from class: com.xx.blbl.network.NetworkManager.getVideoEpisodes.1
            @Override // retrofit2.Callback
            public void onFailure(Call<Base2Response<EpisodesDetailModel>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<Base2Response<EpisodesDetailModel>> call, Response<Base2Response<EpisodesDetailModel>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((Base2Response<EpisodesDetailModel>) response.body());
            }
        });
    }

    public final void getVideoPlayInfo(Long l7, String str, long j7, int i4, int i7, int i8, final NetResultCallback<BaseResponse<PlayInfoModel>> callback) {
        Intrinsics.checkNotNullParameter(callback, "callback");
        ArrayList<Cookie> arrayList = (ArrayList) this.cookiePersistor.loadAll();
        String str2 = null;
        if (!arrayList.isEmpty()) {
            for (Cookie c0937j : arrayList) {
                if (Intrinsics.areEqual(c0937j.name(), "SESSDATA")) {
                    str2 = c0937j.value();
                }
            }
        }
        this.netService.getVideoPlayInfo(l7, str, j7, i4, i7, i8, 0, str2).enqueue(new Callback<BaseResponse<PlayInfoModel>>() { // from class: com.xx.blbl.network.NetworkManager.getVideoPlayInfo.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<PlayInfoModel>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<PlayInfoModel>> call, Response<BaseResponse<PlayInfoModel>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<PlayInfoModel>) response.body());
            }
        });
    }

    public final void getVideoPlayInfoWbi(Long l7, String str, long j7, int i4, int i7, int i8, final NetResultCallback<BaseResponse<PlayInfoModel>> callback) {
        Intrinsics.checkNotNullParameter(callback, "callback");
        ArrayList<Cookie> arrayList = (ArrayList) this.cookiePersistor.loadAll();
        String str2 = null;
        if (!arrayList.isEmpty()) {
            for (Cookie c0937j : arrayList) {
                if (Intrinsics.areEqual(c0937j.name(), "SESSDATA")) {
                    str2 = c0937j.value();
                }
            }
        }
        HashMap<String, String> map = new HashMap<>();
        if (l7 != null) {
            map.put("avid", String.valueOf(l7.longValue()));
        }
        if (str != null) {
            map.put("bvid", str);
        }
        map.put("cid", String.valueOf(j7));
        map.put("qn", String.valueOf(i4));
        map.put("fnver", "0");
        map.put("fnval", String.valueOf(i7));
        map.put("fourk", String.valueOf(i8));
        if (str2 != null) {
            map.put("", str2);
        }
        this.netService.getVideoPlayInfoWbi(this.wbiGenerator.generatorWbi(map, this.wbiImageKey, this.wbiSubKey)).enqueue(new Callback<BaseResponse<PlayInfoModel>>() { // from class: com.xx.blbl.network.NetworkManager.getVideoPlayInfoWbi.4
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<PlayInfoModel>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<PlayInfoModel>> call, Response<BaseResponse<PlayInfoModel>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<PlayInfoModel>) response.body());
            }
        });
    }

    public final void getVideoPlayPgcInfo(Long l7, String str, Long l8, Long l9, int i4, int i7, int i8, final NetResultCallback<Base2Response<PlayInfoModel>> callback) {
        Intrinsics.checkNotNullParameter(callback, "callback");
        ArrayList<Cookie> arrayList = (ArrayList) this.cookiePersistor.loadAll();
        String str2 = null;
        if (!arrayList.isEmpty()) {
            for (Cookie c0937j : arrayList) {
                if (Intrinsics.areEqual(c0937j.name(), "SESSDATA")) {
                    str2 = c0937j.value();
                }
            }
        }
        this.netService.getVideoPlayPgcInfo(l7, str, l8, l9, i4, i7, i8, 0, str2, "BROWSER", 0).enqueue(new Callback<Base2Response<PlayInfoModel>>() { // from class: com.xx.blbl.network.NetworkManager.getVideoPlayPgcInfo.1
            @Override // retrofit2.Callback
            public void onFailure(Call<Base2Response<PlayInfoModel>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<Base2Response<PlayInfoModel>> call, Response<Base2Response<PlayInfoModel>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((Base2Response<PlayInfoModel>) response.body());
            }
        });
    }

    public final void getVideoPv(Long l7, String str, final NetResultCallback<BaseResponse<List<VideoPvModel>>> callback) {
        Intrinsics.checkNotNullParameter(callback, "callback");
        ApiService apiService = this.netService;
        if (l7 != null && l7.longValue() == 0) {
            l7 = null;
        }
        if (TextUtils.isEmpty(str)) {
            str = null;
        }
        apiService.getVideoPv(l7, str).enqueue(new Callback<BaseResponse<List<VideoPvModel>>>() { // from class: com.xx.blbl.network.NetworkManager.getVideoPv.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<List<VideoPvModel>>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<List<VideoPvModel>>> call, Response<BaseResponse<List<VideoPvModel>>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<List<VideoPvModel>>) response.body());
            }
        });
    }

    public final void getVideosByNewChannel(long j7, String offset, int i4, final NetResultCallback<BaseResponse<GetVideoByChannelWrapper>> callback) {
        Intrinsics.checkNotNullParameter(offset, "offset");
        Intrinsics.checkNotNullParameter(callback, "callback");
        this.netService.getVideoByNewChannel(j7, 0, offset, i4).enqueue(new Callback<BaseResponse<GetVideoByChannelWrapper>>() { // from class: com.xx.blbl.network.NetworkManager.getVideosByNewChannel.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<GetVideoByChannelWrapper>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<GetVideoByChannelWrapper>> call, Response<BaseResponse<GetVideoByChannelWrapper>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<GetVideoByChannelWrapper>) response.body());
            }
        });
    }

    public final void getWatchingNumber(Long l7, String str, long j7, final NetResultCallback<BaseResponse<WatchingTotalNumberModel>> callback) {
        Intrinsics.checkNotNullParameter(callback, "callback");
        this.netService.watchingTotalNumber(l7, str, j7).enqueue(new Callback<BaseResponse<WatchingTotalNumberModel>>() { // from class: com.xx.blbl.network.NetworkManager.getWatchingNumber.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<WatchingTotalNumberModel>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<WatchingTotalNumberModel>> call, Response<BaseResponse<WatchingTotalNumberModel>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<WatchingTotalNumberModel>) response.body());
            }
        });
    }

    public final void getZoneInfo(final NetResultCallback<BaseResponse<ZoneModel>> callback) {
        Intrinsics.checkNotNullParameter(callback, "callback");
        this.netService.getZoneInfo().enqueue(new Callback<BaseResponse<ZoneModel>>() { // from class: com.xx.blbl.network.NetworkManager.getZoneInfo.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<ZoneModel>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<ZoneModel>> call, Response<BaseResponse<ZoneModel>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<ZoneModel>) response.body());
            }
        });
    }

    public final void giveCoin(Long l7, String str, int i4, final NetResultCallback<BaseResponse<GiveCoinResultModel>> callback) {
        Intrinsics.checkNotNullParameter(callback, "callback");
        ArrayList<Cookie> arrayList = (ArrayList) this.cookiePersistor.loadAll();
        if (arrayList.isEmpty()) {
            callback.onFailure(new Throwable("No cookies"));
            return;
        }
        String str2 = "";
        for (Cookie c0937j : arrayList) {
            if (Intrinsics.areEqual(c0937j.name(), "bili_jct")) {
                str2 = c0937j.value();
            }
        }
        this.netService.giveCoin(l7, str, i4, 1, str2).enqueue(new Callback<BaseResponse<GiveCoinResultModel>>() { // from class: com.xx.blbl.network.NetworkManager.giveCoin.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<GiveCoinResultModel>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<GiveCoinResultModel>> call, Response<BaseResponse<GiveCoinResultModel>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<GiveCoinResultModel>) response.body());
            }
        });
    }

    public final void hasCollection(Long l7, String str, final NetResultCallback<BaseResponse<CheckFavoriteModel>> callback) {
        Intrinsics.checkNotNullParameter(callback, "callback");
        if (TextUtils.isEmpty(str) && (l7 == null || (str = l7.toString()) == null)) {
            str = "0";
        }
        ApiService apiService = this.netService;
        Intrinsics.checkNotNull(str);
        apiService.hasCollection(str).enqueue(new Callback<BaseResponse<CheckFavoriteModel>>() { // from class: com.xx.blbl.network.NetworkManager.hasCollection.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<CheckFavoriteModel>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<CheckFavoriteModel>> call, Response<BaseResponse<CheckFavoriteModel>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<CheckFavoriteModel>) response.body());
            }
        });
    }

    public final void hasGiveCoin(Long l7, String str, final NetResultCallback<BaseResponse<CheckGiveCoinModel>> callback) {
        Intrinsics.checkNotNullParameter(callback, "callback");
        this.netService.hasGiveCoin(l7, str).enqueue(new Callback<BaseResponse<CheckGiveCoinModel>>() { // from class: com.xx.blbl.network.NetworkManager.hasGiveCoin.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<CheckGiveCoinModel>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<CheckGiveCoinModel>> call, Response<BaseResponse<CheckGiveCoinModel>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<CheckGiveCoinModel>) response.body());
            }
        });
    }

    public final void hasLike(Long l7, String str, final NetResultCallback<BaseResponse<Integer>> callback) {
        Intrinsics.checkNotNullParameter(callback, "callback");
        this.netService.hasLike(l7, str).enqueue(new Callback<BaseResponse<Integer>>() { // from class: com.xx.blbl.network.NetworkManager.hasLike.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<Integer>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<Integer>> call, Response<BaseResponse<Integer>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<Integer>) response.body());
            }
        });
    }

    public final void like(Long l7, String str, int i4, final NetResultCallback<BaseResponse<Integer>> callback) {
        Intrinsics.checkNotNullParameter(callback, "callback");
        ArrayList<Cookie> arrayList = (ArrayList) this.cookiePersistor.loadAll();
        if (arrayList.isEmpty()) {
            callback.onFailure(new Throwable("No cookies"));
            return;
        }
        String str2 = "";
        for (Cookie c0937j : arrayList) {
            if (Intrinsics.areEqual(c0937j.name(), "bili_jct")) {
                str2 = c0937j.value();
            }
        }
        this.netService.like(l7, str, i4, str2).enqueue(new Callback<BaseResponse<Integer>>() { // from class: com.xx.blbl.network.NetworkManager.like.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<Integer>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<Integer>> call, Response<BaseResponse<Integer>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<Integer>) response.body());
            }
        });
    }

    public final void loadCookie() {
        this.cookieCache.addAll(this.cookiePersistor.loadAll());
    }

    public final void playHeartbeat(VideoModel model, long j7, long j8, int i4, long j9, int i7, final NetResultCallback<BaseResponse<String>> callback) {
        boolean z7;
        Intrinsics.checkNotNullParameter(model, "model");
        Intrinsics.checkNotNullParameter(callback, "callback");
        FormBody.Builder vVar = new FormBody.Builder();
        boolean z8 = true;
        if (TextUtils.isEmpty(model.getBvid())) {
            z7 = false;
        } else {
            vVar.add("bvid", model.getBvid());
            z7 = true;
        }
        if (model.getAid() != 0) {
            vVar.add("aid", String.valueOf(model.getAid()));
        } else {
            z8 = z7;
        }
        if (!z8) {
            callback.onFailure(new Throwable("Missing id"));
            return;
        }
        if (model.getCid() != 0) {
            vVar.add("cid", String.valueOf(model.getCid()));
        }
        if (model.getEpid() != 0) {
            vVar.add("epid", String.valueOf(model.getEpid()));
        }
        if (model.getSid() != 0) {
            vVar.add("sid", String.valueOf(model.getSid()));
        }
        if (j7 != 0) {
            vVar.add("mid", String.valueOf(j7));
        }
        vVar.add("played_time", String.valueOf(j8));
        vVar.add("realtime", String.valueOf(j8));
        vVar.add("start_ts", String.valueOf(j9));
        vVar.add("type", (model.getEpid() == 0 && model.getSid() == 0) ? "3" : "4");
        if (i7 != 0) {
            vVar.add("sub_type", String.valueOf(i7));
        }
        vVar.add("refer_url", "https://www.bilibili.com/");
        vVar.add("play_type", String.valueOf(i4));
        ArrayList<Cookie> arrayList = (ArrayList) this.cookiePersistor.loadAll();
        if (arrayList.isEmpty()) {
            callback.onFailure(new Throwable("No cookies"));
            return;
        }
        String str = "";
        for (Cookie c0937j : arrayList) {
            if (Intrinsics.areEqual(c0937j.name(), "bili_jct")) {
                str = c0937j.value();
            }
        }
        if (!TextUtils.isEmpty(str)) {
            vVar.add("csrf", str);
        }
        this.netService.playVideoHeartbeat(vVar.build()).enqueue(new Callback<BaseResponse<String>>() { // from class: com.xx.blbl.network.NetworkManager.playHeartbeat.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<String>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<String>> call, Response<BaseResponse<String>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<String>) response.body());
            }
        });
    }

    public final void refreshUA() {
        this.currentUA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";
        AppController appControllerA = AppController.getApp();
        String value = this.currentUA;
        Intrinsics.checkNotNullParameter(value, "value");
        appControllerA.getSharedPreferences("BLBL", 0).edit().putString("currentUA", value).apply();
    }

    public final void searchAll(String keyword, final NetResultCallback<BaseResponse<SearchAllResponseData>> callback) {
        Intrinsics.checkNotNullParameter(keyword, "keyword");
        Intrinsics.checkNotNullParameter(callback, "callback");
        this.netService.searchAll(keyword, "pc", 0, 20, 1).enqueue(new Callback<BaseResponse<SearchAllResponseData>>() { // from class: com.xx.blbl.network.NetworkManager.searchAll.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<SearchAllResponseData>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<SearchAllResponseData>> call, Response<BaseResponse<SearchAllResponseData>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<SearchAllResponseData>) response.body());
            }
        });
    }

    public final void searchAllWbi(String keyword, final NetResultCallback<BaseResponse<SearchAllResponseData>> callback) {
        Intrinsics.checkNotNullParameter(keyword, "keyword");
        Intrinsics.checkNotNullParameter(callback, "callback");
        HashMap<String, String> map = new HashMap<>();
        map.put("keyword", keyword);
        map.put("platform", "pc");
        map.put("highlight", "0");
        map.put("page_size", "42");
        map.put("page", "1");
        map.put("__refresh__", "true");
        map.put("order", "click");
        map.put("web_location", "1430654");
        map.put("source_tag", "3");
        this.netService.searchAllWbi(this.wbiGenerator.generatorWbi(map, this.wbiImageKey, this.wbiSubKey)).enqueue(new Callback<BaseResponse<SearchAllResponseData>>() { // from class: com.xx.blbl.network.NetworkManager.searchAllWbi.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<SearchAllResponseData>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<SearchAllResponseData>> call, Response<BaseResponse<SearchAllResponseData>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<SearchAllResponseData>) response.body());
            }
        });
    }

    public final void searchByType(SearchType searchType, String keyword, int i4, String order, final NetResultCallback<BaseResponse<SearchResponseWrapper>> callback) {
        Intrinsics.checkNotNullParameter(searchType, "searchType");
        Intrinsics.checkNotNullParameter(keyword, "keyword");
        Intrinsics.checkNotNullParameter(order, "order");
        Intrinsics.checkNotNullParameter(callback, "callback");
        this.netService.searchByType(searchType.getValue(), keyword, order, 0, 0, i4, 20, "pc", 0).enqueue(new Callback<BaseResponse<SearchResponseWrapper>>() { // from class: com.xx.blbl.network.NetworkManager.searchByType.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<SearchResponseWrapper>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<SearchResponseWrapper>> call, Response<BaseResponse<SearchResponseWrapper>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<SearchResponseWrapper>) response.body());
            }
        });
    }

    public final void searchByTypeWbi(SearchType searchType, String keyword, int i4, String order, final NetResultCallback<BaseResponse<SearchResponseWrapper>> callback) {
        Intrinsics.checkNotNullParameter(searchType, "searchType");
        Intrinsics.checkNotNullParameter(keyword, "keyword");
        Intrinsics.checkNotNullParameter(order, "order");
        Intrinsics.checkNotNullParameter(callback, "callback");
        HashMap<String, String> map = new HashMap<>();
        map.put("search_type", searchType.getValue());
        map.put("keyword", keyword);
        map.put("order", order);
        map.put("web_location", "1430654");
        map.put("duration", "0");
        map.put("tids", "0");
        map.put("page", String.valueOf(i4));
        map.put("page_size", "20");
        map.put("platform", "pc");
        map.put("highlight", "0");
        this.netService.searchByTypeWbi(this.wbiGenerator.generatorWbi(map, this.wbiImageKey, this.wbiSubKey)).enqueue(new Callback<BaseResponse<SearchResponseWrapper>>() { // from class: com.xx.blbl.network.NetworkManager.searchByTypeWbi.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<SearchResponseWrapper>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<SearchResponseWrapper>> call, Response<BaseResponse<SearchResponseWrapper>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<SearchResponseWrapper>) response.body());
            }
        });
    }

    public final void setServiceTime(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.serviceTime = str;
    }

    public final void setWbiInfo(WbiImage wbiImage) {
        Intrinsics.checkNotNullParameter(wbiImage, "wbiImage");
        if (!TextUtils.isEmpty(wbiImage.getImg_url())) {
            int iA = wbiImage.getImg_url().indexOf("wbi/", 0);
            String strSubstring = wbiImage.getImg_url().substring(iA + 4, wbiImage.getImg_url().indexOf(".", iA));
            Intrinsics.checkNotNullExpressionValue(strSubstring, "substring(...)");
            this.wbiImageKey = strSubstring;
        }
        if (TextUtils.isEmpty(wbiImage.getSub_url())) {
            return;
        }
        int iA2 = wbiImage.getSub_url().indexOf("wbi/", 0);
        String strSubstring2 = wbiImage.getSub_url().substring(iA2 + 4, wbiImage.getSub_url().indexOf(".", iA2));
        Intrinsics.checkNotNullExpressionValue(strSubstring2, "substring(...)");
        this.wbiSubKey = strSubstring2;
    }

    public final void signOut(final NetResultCallback<BaseResponse<SignOutModel>> callback) {
        Intrinsics.checkNotNullParameter(callback, "callback");
        ArrayList<Cookie> arrayList = (ArrayList) this.cookiePersistor.loadAll();
        if (arrayList.isEmpty()) {
            callback.onFailure(new Throwable("No cookies"));
            return;
        }
        String str = "";
        for (Cookie c0937j : arrayList) {
            if (Intrinsics.areEqual(c0937j.name(), "bili_jct")) {
                str = c0937j.value();
            }
        }
        if (TextUtils.isEmpty(str)) {
            callback.onFailure(new Throwable("Missing bilibili csrf"));
            return;
        }
        RequestBody body = RequestBody.create("biliCSRF=" + str, MediaType.parse("application/x-www-form-urlencoded; charset=utf-8"));
        this.netService.signOut("https://passport.bilibili.com/login/exit/v2", body).enqueue(new Callback<BaseResponse<SignOutModel>>() { // from class: com.xx.blbl.network.NetworkManager.signOut.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<SignOutModel>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<SignOutModel>> call, Response<BaseResponse<SignOutModel>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<SignOutModel>) response.body());
            }
        });
    }

    public final void tripleAction(Long l7, String str, final NetResultCallback<BaseResponse<TripleActionResultModel>> callback) {
        Intrinsics.checkNotNullParameter(callback, "callback");
        ArrayList<Cookie> arrayList = (ArrayList) this.cookiePersistor.loadAll();
        if (arrayList.isEmpty()) {
            callback.onFailure(new Throwable("No cookies"));
            return;
        }
        String str2 = "";
        for (Cookie c0937j : arrayList) {
            if (Intrinsics.areEqual(c0937j.name(), "bili_jct")) {
                str2 = c0937j.value();
            }
        }
        this.netService.tripleAction(l7, str, str2).enqueue(new Callback<BaseResponse<TripleActionResultModel>>() { // from class: com.xx.blbl.network.NetworkManager.tripleAction.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseResponse<TripleActionResultModel>> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseResponse<TripleActionResultModel>> call, Response<BaseResponse<TripleActionResultModel>> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseResponse<TripleActionResultModel>) response.body());
            }
        });
    }

    public final void userRelationModify(String targetMid, int i4, final NetResultCallback<BaseBaseResponse> callback) {
        Intrinsics.checkNotNullParameter(targetMid, "targetMid");
        Intrinsics.checkNotNullParameter(callback, "callback");
        ArrayList<Cookie> arrayList = (ArrayList) this.cookiePersistor.loadAll();
        if (arrayList.isEmpty()) {
            callback.onFailure(new Throwable("No cookies"));
            return;
        }
        String str = "";
        for (Cookie c0937j : arrayList) {
            if (Intrinsics.areEqual(c0937j.name(), "bili_jct")) {
                str = c0937j.value();
            }
        }
        FormBody.Builder vVar = new FormBody.Builder();
        vVar.add("fid", targetMid);
        vVar.add("act", String.valueOf(i4));
        vVar.add("csrf", str);
        vVar.add("re_src", "14");
        this.netService.userRelationModify(vVar.build()).enqueue(new Callback<BaseBaseResponse>() { // from class: com.xx.blbl.network.NetworkManager.userRelationModify.1
            @Override // retrofit2.Callback
            public void onFailure(Call<BaseBaseResponse> call, Throwable t7) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(t7, "t");
                callback.onFailure(t7);
            }

            @Override // retrofit2.Callback
            public void onResponse(Call<BaseBaseResponse> call, Response<BaseBaseResponse> response) {
                Intrinsics.checkNotNullParameter(call, "call");
                Intrinsics.checkNotNullParameter(response, "response");
                callback.onResponse((BaseBaseResponse) response.body());
            }
        });
    }
}
