package tv.bbll.revive.network;

import retrofit2.http.Body;
import retrofit2.http.GET;
import retrofit2.http.POST;
import retrofit2.http.Query;
import retrofit2.http.QueryMap;
import retrofit2.http.Url;
import tv.bbll.revive.model.common.CheckFavoriteModel;
import tv.bbll.revive.model.common.CheckGiveCoinModel;
import tv.bbll.revive.model.common.CollectionResultModel;
import tv.bbll.revive.model.common.GiveCoinResultModel;
import tv.bbll.revive.model.common.TripleActionResultModel;
import tv.bbll.revive.model.common.ZoneModel;
import tv.bbll.revive.model.favorite.FolderDetailModel;
import tv.bbll.revive.model.live.LiveAreaCategoryParent;
import tv.bbll.revive.model.live.LivePlayUrlDataModel;
import tv.bbll.revive.model.player.PlayInfoModel;
import tv.bbll.revive.model.player.WatchingTotalNumberModel;
import tv.bbll.revive.model.search.SearchAllResponseData;
import tv.bbll.revive.model.series.CheckUserSeriesResult;
import tv.bbll.revive.model.series.EpisodesDetailModel;
import tv.bbll.revive.model.series.FollowSeriesResult;
import tv.bbll.revive.model.user.CheckRelationModel;
import tv.bbll.revive.model.user.ScanQrModel;
import tv.bbll.revive.model.user.SignInResultModel;
import tv.bbll.revive.model.user.SignOutModel;
import tv.bbll.revive.model.user.UserDetailInfoModel;
import tv.bbll.revive.model.user.UserInfoModel;
import tv.bbll.revive.model.user.UserSpaceInfo;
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
import tv.bbll.revive.network.response.GetFollowUserWrapper;
import tv.bbll.revive.network.response.GetLaneWrapper;
import tv.bbll.revive.network.response.GetTimeLineWrapper;
import tv.bbll.revive.network.response.GetVideoByChannelWrapper;
import tv.bbll.revive.network.response.HistoryListResponse;
import tv.bbll.revive.network.response.HotWordWrapper;
import tv.bbll.revive.network.response.LaterWatchWrapper;
import tv.bbll.revive.network.response.ListDataModel;
import tv.bbll.revive.network.response.LiveCategoryDetailListWrapper;
import tv.bbll.revive.network.response.LiveListWrapper;
import tv.bbll.revive.network.response.MyFollowingResponseWrapper;
import tv.bbll.revive.network.response.PlayerInfoDataWrapper;
import tv.bbll.revive.network.response.RecommendListDataModel;
import tv.bbll.revive.network.response.SearchResponseWrapper;
import tv.bbll.revive.network.response.SearchSuggestWrapper;
import tv.bbll.revive.network.response.SubtitleResponse;
import tv.bbll.revive.network.response.UserDynamicResponse;
import java.util.List;
import java.util.Map;
import okhttp3.RequestBody;
import retrofit2.Call;

/* JADX INFO: loaded from: classes.dex */
public interface ApiService {
    @POST("pgc/web/follow/del")
    Call<Base2Response<FollowSeriesResult>> cancelFollowSeries(@Body RequestBody c8);

    @GET("pgc/view/web/season/user/status")
    Call<Base2Response<CheckUserSeriesResult>> checkSeriesUserStat(@Query("season_id") Long l7, @Query("ep_id") Long l8, @Query("ts") long j7);

    @GET
    Call<BaseResponse<SignInResultModel>> checkSignInResult(@Url String str, @Query("qrcode_key") String str2);

    @GET("x/relation")
    Call<BaseResponse<CheckRelationModel>> checkUserRelation(@Query("fid") String str);

    @POST("x/v3/fav/resource/deal")
    Call<BaseResponse<CollectionResultModel>> collection(@Body RequestBody c8);

    @POST("pgc/web/follow/add")
    Call<Base2Response<FollowSeriesResult>> followSeries(@Body RequestBody c8);

    @GET("x/polymer/web-dynamic/desktop/v1/feed/video")
    Call<BaseResponse<AllDynamicResponse>> getAllDynamic(@Query("offset") Long l7, @Query("page") int i4);

    @GET("pgc/season/index/result")
    Call<BaseResponse<GetAllSeriesWrapper>> getAllSeries(@QueryMap Map<String, String> map);

    @GET("pgc/page/pc/bangumi/tab")
    Call<BaseResponse<GetLaneWrapper>> getAnimations(@Query("is_refresh") int i4, @Query("cursor") long j7);

    @POST("bapis/bilibili.api.ticket.v1.Ticket/GenWebTicket")
    Call<BaseResponse<GetBiliTicketWrapper>> getBiliTicket(@Query("key_id") String str, @Query("hexsign") String str2, @Query("context[ts]") long j7, @Query("csrf") String str3);

    @GET
    Call<String> getCaptcha(@Url String str, @Query("source") String str2);

    @GET("pgc/page/pc/cinema/tab")
    Call<BaseResponse<GetLaneWrapper>> getCinema(@Query("is_refresh") int i4, @Query("cursor") long j7);

    @GET("x/v1/dm/list.so")
    Call<String> getDanmaku(@Query("oid") long j7);

    @GET("x/v3/fav/folder/info")
    Call<BaseResponse<FolderDetailModel>> getFavoriteDetail(@Query("media_id") long j7);

    @GET("x/v3/fav/resource/list")
    Call<BaseResponse<FavoriteFolderDetailWrapper>> getFavoriteFolderDetail(@Query("media_id") long j7, @Query("pn") int i4, @Query("ps") int i7, @Query("order") String str, @Query("type") int i8, @Query("platform") String str2, @Query("jsonp") String str3);

    @GET("x/v3/fav/folder/created/list-all")
    Call<BaseResponse<FavoriteFoldersWrapper>> getFavoritesFolder(@Query("up_mid") long j7, @Query("type") int i4);

    @GET("x/relation/followers")
    Call<BaseResponse<GetFollowUserWrapper>> getFollower(@Query("vmid") String str, @Query("pn") int i4, @Query("ps") int i7);

    @GET("x/relation/followings")
    Call<BaseResponse<GetFollowUserWrapper>> getFollowing(@Query("vmid") String str, @Query("pn") int i4, @Query("ps") int i7);

    @GET("x/web-interface/history/cursor")
    Call<BaseResponse<HistoryListResponse>> getHistory(@Query("view_at") long j7, @Query("ps") int i4);

    @GET("x/web-interface/popular")
    Call<BaseResponse<ListDataModel<VideoModel>>> getHotList(@Query("pn") int i4, @Query("ps") int i7);

    @GET("x/v2/history/toview")
    Call<BaseResponse<LaterWatchWrapper>> getLaterWatch();

    @GET
    Call<BaseResponse<List<LiveAreaCategoryParent>>> getLiveArea(@Url String str);

    @GET
    Call<BaseResponse<LiveCategoryDetailListWrapper>> getLiveCategoryDetailList(@Url String str, @Query("platform") String str2, @Query("parent_area_id") long j7, @Query("area_id") long j8, @Query("page") int i4);

    @GET("https://api.live.bilibili.com/xlive/web-room/v1/index/getDanmuInfo")
    Call<BaseResponse<ChatRoomWrapper>> getLiveChatRoomUrlWithWbi(@QueryMap Map<String, String> map);

    @GET
    Call<BaseResponse<LiveListWrapper>> getLiveList(@Url String str, @Query("platform") String str2);

    @GET
    Call<BaseResponse<LivePlayUrlDataModel>> getLivePlayInfo(@Url String str, @Query("cid") long j7, @Query("platform") String str2, @Query("quality") int i4);

    @GET
    Call<String> getMainPage(@Url String str);

    @GET("x/space/bangumi/follow/list")
    Call<BaseResponse<MyFollowingResponseWrapper>> getMyFollowingSeries(@Query("type") int i4, @Query("follow_status") int i7, @Query("pn") int i8, @Query("ps") int i9, @Query("vmid") long j7, @Query("ts") long j8);

    @GET("x/player/v2")
    Call<BaseResponse<PlayerInfoDataWrapper>> getPlayerInfo(@Query("aid") Long l7, @Query("bvid") String str, @Query("cid") long j7);

    @GET("x/player/wbi/v2")
    Call<BaseResponse<PlayerInfoDataWrapper>> getPlayerInfoWbi(@QueryMap Map<String, String> map);

    @GET("x/web-interface/ranking/v2")
    Call<BaseResponse<ListDataModel<VideoModel>>> getRanking(@Query("rid") int i4, @Query("type") String str);

    @GET("x/web-interface/index/top/feed/rcmd")
    Call<BaseResponse<RecommendListDataModel<VideoModel>>> getRecommendList(@Query("fresh_idx") int i4, @Query("ps") int i7, @Query("feed_version") String str, @Query("fresh_type") int i8, @Query("plat") int i9);

    @GET("x/web-interface/archive/related")
    Call<BaseResponse<List<VideoModel>>> getRelated(@Query("aid") Long l7, @Query("bvid") String str);

    @GET
    Call<Base2Response<SearchSuggestWrapper>> getSearchSuggest(@Url String str, @Query("term") String str2, @Query("main_ver") String str3);

    @GET("pgc/web/timeline")
    Call<GetTimeLineWrapper> getSeriesTimeLine(@Query("types") int i4, @Query("before") int i7, @Query("after") int i8);

    @GET
    Call<BaseResponse<ScanQrModel>> getSignInQrCode(@Url String str);

    @GET
    Call<SubtitleResponse> getSubtitle(@Url String str);

    @GET("x/web-interface/nav")
    Call<BaseResponse<UserDetailInfoModel>> getUserDetailInfo();

    @GET("x/space/arc/list")
    Call<BaseResponse<UserDynamicResponse>> getUserDynamic(@Query("mid") String str, @Query("pn") int i4, @Query("ps") int i7);

    @GET
    Call<BaseResponse<FollowingResponse>> getUserFollowing(@Url String str, @Query("teenagers_mode") int i4);

    @GET("x/member/web/account")
    Call<BaseResponse<UserInfoModel>> getUserInfo();

    @GET("x/space/wbi/acc/info")
    Call<BaseResponse<UserSpaceInfo>> getUserSpace(@QueryMap Map<String, String> map);

    @GET("x/web-interface/nav/stat")
    Call<BaseResponse<UserStatModel>> getUserStat();

    @GET("x/web-interface/web/channel/featured/list")
    Call<BaseResponse<GetVideoByChannelWrapper>> getVideoByNewChannel(@Query("channel_id") long j7, @Query("filter_type") int i4, @Query("offset") String str, @Query("page_size") int i7);

    @GET("x/web-interface/view/detail")
    Call<BaseResponse<VideoDetailModel>> getVideoDetail(@Query("aid") Long l7, @Query("bvid") String str);

    @GET("pgc/view/web/season")
    Call<Base2Response<EpisodesDetailModel>> getVideoEpisodes(@Query("season_id") Long l7, @Query("ep_id") Long l8);

    @GET("x/player/playurl")
    Call<BaseResponse<PlayInfoModel>> getVideoPlayInfo(@Query("avid") Long l7, @Query("bvid") String str, @Query("cid") long j7, @Query("qn") int i4, @Query("fnval") int i7, @Query("fourk") int i8, @Query("fnver") int i9, @Query("") String str2);

    @GET("x/player/wbi/playurl?voice_balance=1&gaia_source=pre-load&isGaiaAvoided=true")
    Call<BaseResponse<PlayInfoModel>> getVideoPlayInfoWbi(@QueryMap Map<String, String> map);

    @GET("pgc/player/web/playurl")
    Call<Base2Response<PlayInfoModel>> getVideoPlayPgcInfo(@Query("avid") Long l7, @Query("bvid") String str, @Query("ep_id") Long l8, @Query("cid") Long l9, @Query("qn") int i4, @Query("fnval") int i7, @Query("fourk") int i8, @Query("fnver") int i9, @Query("") String str2, @Query("from_client") String str3, @Query("drm_tech_type") int i10);

    @GET("x/player/pagelist")
    Call<BaseResponse<List<VideoPvModel>>> getVideoPv(@Query("aid") Long l7, @Query("bvid") String str);

    @GET("x/web-interface/zone")
    Call<BaseResponse<ZoneModel>> getZoneInfo();

    @POST("x/web-interface/coin/add")
    Call<BaseResponse<GiveCoinResultModel>> giveCoin(@Query("aid") Long l7, @Query("bvid") String str, @Query("multiply") int i4, @Query("select_like") int i7, @Query("csrf") String str2);

    @GET("x/v2/fav/video/favoured")
    Call<BaseResponse<CheckFavoriteModel>> hasCollection(@Query("aid") String str);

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

    @GET("x/web-interface/search/all/v2")
    Call<BaseResponse<SearchAllResponseData>> searchAll(@Query("keyword") String str, @Query("platform") String str2, @Query("highlight") int i4, @Query("page_size") int i7, @Query("page") int i8);

    @GET("x/web-interface/wbi/search/all/v2")
    Call<BaseResponse<SearchAllResponseData>> searchAllWbi(@QueryMap Map<String, String> map);

    @GET("x/web-interface/search/type")
    Call<BaseResponse<SearchResponseWrapper>> searchByType(@Query("search_type") String str, @Query("keyword") String str2, @Query("order") String str3, @Query("duration") int i4, @Query("tids") int i7, @Query("page") int i8, @Query("page_size") int i9, @Query("platform") String str4, @Query("highlight") int i10);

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
