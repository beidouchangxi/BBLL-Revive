package tv.bbll.revive.network;

import retrofit2.http.Body;
import retrofit2.http.GET;
import retrofit2.http.POST;
import retrofit2.http.Query;
import retrofit2.http.QueryMap;
import retrofit2.http.Url;
import tv.bbll.revive.model.common.CheckGiveCoinModel;
import tv.bbll.revive.model.common.CollectionResultModel;
import tv.bbll.revive.model.common.GiveCoinResultModel;
import tv.bbll.revive.model.common.TripleActionResultModel;
import tv.bbll.revive.model.live.LivePlayUrlDataModel;
import tv.bbll.revive.model.player.PlayInfoModel;
import tv.bbll.revive.model.player.WatchingTotalNumberModel;
import tv.bbll.revive.model.series.EpisodesDetailModel;
import tv.bbll.revive.model.series.FollowSeriesResult;
import tv.bbll.revive.model.user.CheckRelationModel;
import tv.bbll.revive.model.user.ScanQrModel;
import tv.bbll.revive.model.user.SignInResultModel;
import tv.bbll.revive.model.user.SignOutModel;
import tv.bbll.revive.model.user.UserDetailInfoModel;
import tv.bbll.revive.model.user.UserStatModel;
import tv.bbll.revive.model.video.VideoModel;
import tv.bbll.revive.model.video.VideoPvModel;
import tv.bbll.revive.model.video.detail.VideoDetailModel;
import tv.bbll.revive.network.response.AllDynamicResponse;
import tv.bbll.revive.network.response.Base2Response;
import tv.bbll.revive.network.response.BaseBaseResponse;
import tv.bbll.revive.network.response.BaseResponse;
import tv.bbll.revive.network.response.ChatRoomWrapper;
import tv.bbll.revive.network.response.FavoriteFolderDetailWrapper;
import tv.bbll.revive.network.response.FavoriteFoldersWrapper;
import tv.bbll.revive.network.response.FollowingResponse;
import tv.bbll.revive.network.response.GetAllSeriesWrapper;
import tv.bbll.revive.network.response.GetBiliTicketWrapper;
import tv.bbll.revive.network.response.GetLaneWrapper;
import tv.bbll.revive.network.response.GetTimeLineWrapper;
import tv.bbll.revive.network.response.HistoryListResponse;
import tv.bbll.revive.network.response.HotWordWrapper;
import tv.bbll.revive.network.response.LaterWatchWrapper;
import tv.bbll.revive.network.response.ListDataModel;
import tv.bbll.revive.network.response.LiveCategoryDetailListWrapper;
import tv.bbll.revive.network.response.LiveListWrapper;
import tv.bbll.revive.network.response.MyFollowingResponseWrapper;
import tv.bbll.revive.network.response.RecommendListDataModel;
import tv.bbll.revive.network.response.SearchResponseWrapper;
import tv.bbll.revive.network.response.UserDynamicResponse;
import java.util.List;
import java.util.Map;
import okhttp3.RequestBody;
import retrofit2.Call;

/* JADX INFO: loaded from: classes.dex */
public interface ApiService {
    @POST("pgc/web/follow/del")
    Call<Base2Response<FollowSeriesResult>> cancelFollowSeries(@Body RequestBody c8);

    @GET
    Call<BaseResponse<SignInResultModel>> checkSignInResult(@Url String str, @Query("qrcode_key") String str2);

    @GET("x/relation")
    Call<BaseResponse<CheckRelationModel>> checkUserRelation(@Query("fid") String str);

    @POST("x/v3/fav/resource/deal")
    Call<BaseResponse<CollectionResultModel>> collection(@Body RequestBody c8);

    @GET("x/polymer/web-dynamic/desktop/v1/feed/video")
    Call<BaseResponse<AllDynamicResponse>> getAllDynamic(@Query("offset") Long l7, @Query("page") int i4);

    @GET("pgc/season/index/result")
    Call<BaseResponse<GetAllSeriesWrapper>> getAllSeries(@QueryMap Map<String, String> map);

    @GET("pgc/page/pc/bangumi/tab")
    Call<BaseResponse<GetLaneWrapper>> getAnimations(@Query("is_refresh") int i4, @Query("cursor") long j7);

    @POST("bapis/bilibili.api.ticket.v1.Ticket/GenWebTicket")
    Call<BaseResponse<GetBiliTicketWrapper>> getBiliTicket(@Query("key_id") String str, @Query("hexsign") String str2, @Query("context[ts]") long j7, @Query("csrf") String str3);

    @GET("pgc/page/pc/cinema/tab")
    Call<BaseResponse<GetLaneWrapper>> getCinema(@Query("is_refresh") int i4, @Query("cursor") long j7);

    @GET("x/v1/dm/list.so")
    Call<String> getDanmaku(@Query("oid") long j7);

    @GET("x/v3/fav/resource/list")
    Call<BaseResponse<FavoriteFolderDetailWrapper>> getFavoriteFolderDetail(@Query("media_id") long j7, @Query("pn") int i4, @Query("ps") int i7, @Query("order") String str, @Query("type") int i8, @Query("platform") String str2, @Query("jsonp") String str3);

    @GET("x/v3/fav/folder/created/list-all")
    Call<BaseResponse<FavoriteFoldersWrapper>> getFavoritesFolder(@Query("up_mid") long j7, @Query("type") int i4);

    @GET("x/web-interface/history/cursor")
    Call<BaseResponse<HistoryListResponse>> getHistory(@Query("view_at") long j7, @Query("ps") int i4);

    @GET("x/web-interface/popular")
    Call<BaseResponse<ListDataModel<VideoModel>>> getHotList(@Query("pn") int i4, @Query("ps") int i7);

    @GET("x/v2/history/toview")
    Call<BaseResponse<LaterWatchWrapper>> getLaterWatch();

    @GET
    Call<BaseResponse<LiveCategoryDetailListWrapper>> getLiveCategoryDetailList(@Url String str, @Query("platform") String str2, @Query("parent_area_id") long j7, @Query("area_id") long j8, @Query("page") int i4);

    @GET("https://api.live.bilibili.com/xlive/web-room/v1/index/getDanmuInfo")
    Call<BaseResponse<ChatRoomWrapper>> getLiveChatRoomUrlWithWbi(@QueryMap Map<String, String> map);

    @GET
    Call<BaseResponse<LiveListWrapper>> getLiveList(@Url String str, @Query("platform") String str2);

    @GET
    Call<BaseResponse<LivePlayUrlDataModel>> getLivePlayInfo(@Url String str, @Query("cid") long j7, @Query("platform") String str2, @Query("quality") int i4);

    @GET("x/space/bangumi/follow/list")
    Call<BaseResponse<MyFollowingResponseWrapper>> getMyFollowingSeries(@Query("type") int i4, @Query("follow_status") int i7, @Query("pn") int i8, @Query("ps") int i9, @Query("vmid") long j7, @Query("ts") long j8);

    @GET("x/web-interface/ranking/v2")
    Call<BaseResponse<ListDataModel<VideoModel>>> getRanking(@Query("rid") int i4, @Query("type") String str);

    @GET("x/web-interface/index/top/feed/rcmd")
    Call<BaseResponse<RecommendListDataModel<VideoModel>>> getRecommendList(@Query("fresh_idx") int i4, @Query("ps") int i7, @Query("feed_version") String str, @Query("fresh_type") int i8, @Query("plat") int i9);

    @GET("x/web-interface/archive/related")
    Call<BaseResponse<List<VideoModel>>> getRelated(@Query("aid") Long l7, @Query("bvid") String str);

    @GET("pgc/web/timeline")
    Call<GetTimeLineWrapper> getSeriesTimeLine(@Query("types") int i4, @Query("before") int i7, @Query("after") int i8);

    @GET
    Call<BaseResponse<ScanQrModel>> getSignInQrCode(@Url String str);

    @GET("x/web-interface/nav")
    Call<BaseResponse<UserDetailInfoModel>> getUserDetailInfo();

    @GET("x/space/arc/list")
    Call<BaseResponse<UserDynamicResponse>> getUserDynamic(@Query("mid") String str, @Query("pn") int i4, @Query("ps") int i7);

    @GET
    Call<BaseResponse<FollowingResponse>> getUserFollowing(@Url String str, @Query("teenagers_mode") int i4);

    @GET("x/web-interface/nav/stat")
    Call<BaseResponse<UserStatModel>> getUserStat();

    @GET("x/web-interface/view/detail")
    Call<BaseResponse<VideoDetailModel>> getVideoDetail(@Query("aid") Long l7, @Query("bvid") String str);

    @GET("pgc/view/web/season")
    Call<Base2Response<EpisodesDetailModel>> getVideoEpisodes(@Query("season_id") Long l7, @Query("ep_id") Long l8);

    @GET("x/player/playurl")
    Call<BaseResponse<PlayInfoModel>> getVideoPlayInfo(@Query("avid") Long l7, @Query("bvid") String str, @Query("cid") long j7, @Query("qn") int i4, @Query("fnval") int i7, @Query("fourk") int i8, @Query("fnver") int i9, @Query("") String str2);

    @GET("pgc/player/web/playurl")
    Call<Base2Response<PlayInfoModel>> getVideoPlayPgcInfo(@Query("avid") Long l7, @Query("bvid") String str, @Query("ep_id") Long l8, @Query("cid") Long l9, @Query("qn") int i4, @Query("fnval") int i7, @Query("fourk") int i8, @Query("fnver") int i9, @Query("") String str2, @Query("from_client") String str3, @Query("drm_tech_type") int i10);

    @GET("x/player/pagelist")
    Call<BaseResponse<List<VideoPvModel>>> getVideoPv(@Query("aid") Long l7, @Query("bvid") String str);

    @POST("x/web-interface/coin/add")
    Call<BaseResponse<GiveCoinResultModel>> giveCoin(@Query("aid") Long l7, @Query("bvid") String str, @Query("multiply") int i4, @Query("select_like") int i7, @Query("csrf") String str2);

    @GET("x/web-interface/archive/coins")
    Call<BaseResponse<CheckGiveCoinModel>> hasGiveCoin(@Query("aid") Long l7, @Query("bvid") String str);

    @GET("x/web-interface/archive/has/like")
    Call<BaseResponse<Integer>> hasLike(@Query("aid") Long l7, @Query("bvid") String str);

    @POST("x/web-interface/archive/like")
    Call<BaseResponse<Integer>> like(@Query("aid") Long l7, @Query("bvid") String str, @Query("like") int i4, @Query("csrf") String str2);

    @POST("x/click-interface/web/heartbeat")
    Call<BaseResponse<String>> playVideoHeartbeat(@Body RequestBody c8);

    @GET
    Call<HotWordWrapper> retrieveHotWordForSearch(@Url String str);

    @GET("x/web-interface/wbi/search/type")
    Call<BaseResponse<SearchResponseWrapper>> searchByTypeWbi(@QueryMap Map<String, String> map);

    @POST
    Call<BaseResponse<SignOutModel>> signOut(@Url String str, @Body RequestBody c8);

    @POST("x/web-interface/archive/like/triple")
    Call<BaseResponse<TripleActionResultModel>> tripleAction(@Query("aid") Long l7, @Query("bvid") String str, @Query("csrf") String str2);

    @POST("x/relation/modify")
    Call<BaseBaseResponse> userRelationModify(@Body RequestBody c8);

    @GET("x/player/online/total")
    Call<BaseResponse<WatchingTotalNumberModel>> watchingTotalNumber(@Query("aid") Long l7, @Query("bvid") String str, @Query("cid") long j7);
}
