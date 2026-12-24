package tv.bbll.revive.ui.fragment

import android.animation.ObjectAnimator
import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.AppCompatImageView
import androidx.appcompat.widget.AppCompatTextView
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import tv.bbll.revive.R
import tv.bbll.revive.model.lane.LaneItemModel
import tv.bbll.revive.model.series.AllSeriesFilterModel
import tv.bbll.revive.model.series.AllSeriesFilterOption
import tv.bbll.revive.model.series.EpisodesDetailModel
import tv.bbll.revive.model.series.SeriesTypeEnum
import tv.bbll.revive.network.NetResultCallback
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.network.response.Base2Response
import tv.bbll.revive.network.response.BaseResponse
import tv.bbll.revive.network.response.GetAllSeriesWrapper
import tv.bbll.revive.ui.MainActivity
import tv.bbll.revive.ui.view.RefreshSpinnerOverlay
import tv.bbll.revive.util.PrefUtil
import org.koin.android.ext.android.inject

/**
 * Full-screen 6-column poster browser with right-side collapsible filter rail
 * for 番剧 / 国创 / 电影 / 电视剧 / 纪录片 / 综艺, faithful to original BBLL.
 */
class AllSeriesFragment : Fragment() {

    private val networkManager: NetworkManager by inject()

    private lateinit var recyclerView: RecyclerView
    private lateinit var filterRecyclerView: RecyclerView
    private lateinit var filterPanel: FrameLayout
    private lateinit var titleText: AppCompatTextView
    private lateinit var viewInfo: View
    private lateinit var imageInfo: AppCompatImageView
    private lateinit var textInfo: AppCompatTextView

    private lateinit var gridAdapter: SeriesGridAdapter
    private lateinit var filterAdapter: FilterRailAdapter

    private var seasonType: Int = SeriesTypeEnum.Anime.type
    private var filterSlideOffset: Int = -215
    private var isFilterExpanded: Boolean = false
    private var currentPage: Int = 1
    private var hasMore: Boolean = true
    private var isLoading: Boolean = false

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val wrapper = FrameLayout(requireContext()).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            isClickable = true
            isFocusable = false
            val theme = PrefUtil.getString(requireContext(), "appTheme", "粉红")
            if (theme == "黑色") {
                setBackgroundColor(Color.BLACK)
            } else {
                setBackgroundResource(R.mipmap.background_image)
            }
        }
        inflater.inflate(R.layout.fragment_all_series, wrapper, true)
        return wrapper
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        seasonType = arguments?.getInt(ARG_SEASON_TYPE, SeriesTypeEnum.Anime.type) ?: SeriesTypeEnum.Anime.type

        val backBtn = view.findViewById<AppCompatImageView>(R.id.button_back_1)
        backBtn.setOnClickListener {
            parentFragmentManager.popBackStack()
        }

        titleText = view.findViewById(R.id.text_top_title)
        viewInfo = view.findViewById(R.id.view_info)
        imageInfo = view.findViewById(R.id.image_info)
        textInfo = view.findViewById(R.id.text_info)
        filterPanel = view.findViewById(R.id.viewFilter)
        recyclerView = view.findViewById(R.id.recyclerView)
        filterRecyclerView = view.findViewById(R.id.recyclerViewFilter)

        val enumType = SeriesTypeEnum.values().firstOrNull { it.type == seasonType } ?: SeriesTypeEnum.Anime
        titleText.text = enumType.showName

        // 6-column poster grid
        val glm = GridLayoutManager(requireContext(), 6)
        recyclerView.layoutManager = glm
        recyclerView.setItemViewCacheSize(18)
        gridAdapter = SeriesGridAdapter(
            onItemClick = { item -> openSeriesItem(item) },
            onItemFocused = { setFilterExpanded(false) }
        )
        recyclerView.adapter = gridAdapter

        recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (dy > 0 && !isLoading && hasMore) {
                    val last = glm.findLastVisibleItemPosition()
                    if (last >= gridAdapter.itemCount - 12) {
                        currentPage++
                        loadSeries(reset = false)
                    }
                }
            }
        })

        // Right-side collapsible filter rail
        filterSlideOffset = -resources.getDimensionPixelSize(R.dimen.px215)
        (filterPanel.layoutParams as? ConstraintLayout.LayoutParams)?.let { lp ->
            lp.marginEnd = filterSlideOffset
            filterPanel.layoutParams = lp
        }
        val theme = PrefUtil.getString(requireContext(), "appTheme", "粉红")
        filterPanel.setBackgroundColor(
            if (theme == "黑色") Color.parseColor("#E6181818") else Color.parseColor("#E6262430")
        )

        filterRecyclerView.layoutManager = LinearLayoutManager(requireContext())
        filterAdapter = FilterRailAdapter(
            filters = buildFiltersForType(seasonType),
            onFilterFocused = { hasFocus ->
                if (hasFocus) setFilterExpanded(true)
            },
            onFilterClicked = { pos -> showFilterDialog(pos) }
        )
        filterRecyclerView.adapter = filterAdapter

        RefreshSpinnerOverlay.show(view)
        loadSeries(reset = true)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        RefreshSpinnerOverlay.hide(view)
    }

    private fun setFilterExpanded(expand: Boolean) {
        if (expand == isFilterExpanded) return
        isFilterExpanded = expand
        val targetX = if (expand) filterSlideOffset.toFloat() else 0f
        ObjectAnimator.ofFloat(filterPanel, "translationX", targetX).apply {
            duration = 260L
            start()
        }
    }

    private fun showFilterDialog(position: Int) {
        if (!isFilterExpanded) setFilterExpanded(true)
        val filter = filterAdapter.getFilter(position) ?: return
        val options = filter.options ?: return
        val labels = options.map { it.title }.toTypedArray()

        AlertDialog.Builder(requireContext())
            .setTitle(filter.title)
            .setSingleChoiceItems(labels, filter.currentSelect) { dialog, which ->
                if (filter.currentSelect != which) {
                    filter.currentSelect = which
                    filterAdapter.notifyItemChanged(position)
                    currentPage = 1
                    hasMore = true
                    RefreshSpinnerOverlay.show(view)
                    loadSeries(reset = true)
                }
                dialog.dismiss()
            }
            .show()
    }

    private fun loadSeries(reset: Boolean) {
        isLoading = true
        if (reset) {
            currentPage = 1
            hasMore = true
        }
        networkManager.getAllSeries(
            currentPage,
            seasonType,
            filterAdapter.allFilters(),
            object : NetResultCallback<BaseResponse<GetAllSeriesWrapper>> {
                override fun onResponse(response: BaseResponse<GetAllSeriesWrapper>?) {
                    isLoading = false
                    if (!isAdded) return
                    RefreshSpinnerOverlay.hide(view)
                    val list = response?.data?.list.orEmpty()
                    if (list.isNotEmpty()) {
                        viewInfo.visibility = View.GONE
                        if (reset) {
                            gridAdapter.replaceAll(list)
                            recyclerView.scrollToPosition(0)
                            recyclerView.post {
                                if (isAdded && !isFilterExpanded) {
                                    recyclerView.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
                                }
                            }
                        } else {
                            gridAdapter.appendAll(list)
                        }
                        if (list.size < 24) {
                            hasMore = false
                        }
                    } else if (reset) {
                        gridAdapter.replaceAll(emptyList())
                        viewInfo.visibility = View.VISIBLE
                        imageInfo.setImageResource(R.mipmap.empty)
                        textInfo.setText(R.string.empty_data)
                        hasMore = false
                    } else {
                        hasMore = false
                    }
                }

                override fun onFailure(th: Throwable?) {
                    isLoading = false
                    if (!isAdded) return
                    RefreshSpinnerOverlay.hide(view)
                    if (reset) {
                        viewInfo.visibility = View.VISIBLE
                        imageInfo.setImageResource(R.mipmap.net_error)
                        textInfo.text = th?.message ?: getString(R.string.net_error)
                    } else {
                        Toast.makeText(requireContext(), "加载失败: ${th?.message ?: "网络异常"}", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        )
    }

    private fun openSeriesItem(item: LaneItemModel) {
        val act = activity as? MainActivity ?: return
        val sid = item.season_id
        val title = item.title.orEmpty()
        if (sid > 0L) {
            networkManager.getVideoEpisodes(sid, null, object : NetResultCallback<Base2Response<EpisodesDetailModel>> {
                override fun onResponse(response: Base2Response<EpisodesDetailModel>?) {
                    if (!isAdded) return
                    val firstEp = response?.result?.episodes?.firstOrNull()
                    if (firstEp != null) {
                        act.openVideoPlayer(
                            firstEp.bvid.orEmpty(),
                            firstEp.aid,
                            firstEp.cid,
                            "$title ${firstEp.long_title.orEmpty()}".trim(),
                            title
                        )
                    } else if (item.oid > 0L) {
                        act.openVideoPlayer("", item.oid, 0L, title, "")
                    } else {
                        Toast.makeText(requireContext(), "暂无可播放剧集", Toast.LENGTH_SHORT).show()
                    }
                }

                override fun onFailure(th: Throwable?) {
                    if (!isAdded) return
                    if (item.oid > 0L) {
                        act.openVideoPlayer("", item.oid, 0L, title, "")
                    } else {
                        Toast.makeText(requireContext(), "获取剧集详情失败", Toast.LENGTH_SHORT).show()
                    }
                }
            })
        } else if (item.oid > 0L) {
            act.openVideoPlayer("", item.oid, 0L, title, "")
        }
    }

    private fun opt(title: String, value: String): AllSeriesFilterOption =
        AllSeriesFilterOption().apply {
            this.title = title
            this.value = value
        }

    private fun filter(titleRes: Int, iconRes: Int, key: String, options: List<AllSeriesFilterOption>): AllSeriesFilterModel =
        AllSeriesFilterModel().apply {
            this.title = getString(titleRes)
            this.iconResourceId = iconRes
            this.key = key
            this.options = options
        }

    private fun orderFilter(type: Int): AllSeriesFilterModel {
        val options = when (type) {
            SeriesTypeEnum.Anime.type, SeriesTypeEnum.ChinaAnime.type -> listOf(
                opt("追番人数", "3"), opt("最近更新", "0"), opt("最高评分", "4"),
                opt("播放数量", "2"), opt("开播时间", "5")
            )
            SeriesTypeEnum.Variety.type -> listOf(
                opt("播放数量", "2"), opt("最近更新", "0"), opt("最新上映", "6"),
                opt("最高评分", "4"), opt("弹幕数量", "1")
            )
            SeriesTypeEnum.Movie.type -> listOf(
                opt("播放数量", "2"), opt("最近更新", "0"), opt("最新上映", "6"), opt("最高评分", "4")
            )
            SeriesTypeEnum.Drama.type -> listOf(
                opt("播放数量", "2"), opt("最近更新", "0"), opt("弹幕数量", "1"),
                opt("追剧人数", "3"), opt("最高评分", "4")
            )
            SeriesTypeEnum.Documentary.type -> listOf(
                opt("播放数量", "2"), opt("最高评分", "4"), opt("最近更新", "0"),
                opt("最新上映", "6"), opt("弹幕数量", "1")
            )
            else -> listOf(opt("综合排序", "-1"))
        }
        return filter(R.string.filter_order, R.drawable.ic_sort, "order", options)
    }

    private fun typeFilter(): AllSeriesFilterModel =
        filter(
            R.string.filter_type, R.drawable.tab_recommend, "season_version",
            listOf(opt("全部类型", "-1"), opt("正片", "1"), opt("电影", "2"), opt("其他", "3"))
        )

    private fun spokenFilter(): AllSeriesFilterModel =
        filter(
            R.string.filter_spoken, R.drawable.ic_voice, "spoken_language_type",
            listOf(opt("全部配音", "-1"), opt("原声", "1"), opt("中文配音", "2"))
        )

    private fun areaFilter(type: Int): AllSeriesFilterModel {
        val options = when (type) {
            SeriesTypeEnum.Anime.type -> listOf(
                opt("全部地区", "-1"), opt("日本", "2"), opt("美国", "3"),
                opt("其他", "1,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23,24,25,26,27,28,29,30,31,32,33,34,35,36,37,38,39,40,41,42,43,44,45,46,47,48,49,50,51,52,53,54,55,56,57,58,59,60,61,62,63,64,65,66,67,68,69,70")
            )
            SeriesTypeEnum.Drama.type -> listOf(
                opt("全部地区", "-1"), opt("中国", "1"), opt("日本", "2"), opt("美国", "3"),
                opt("英国", "4"), opt("泰国", "10"),
                opt("其他", "5,8,9,11,12,13,14,15,16,17,18,19,20,21,22,23,24,25,26,27,28,29,30,31,32,33,34,35,36,37,38,39,40,41,42,43,44,45,46,47,48,49,50,51,52,53,54,55,56,57,58,59,60,61,62,63,64,65,66,67,68,69,70")
            )
            else -> listOf(
                opt("全部地区", "-1"), opt("中国大陆", "1"), opt("中国港台", "6,7"), opt("美国", "3"),
                opt("日本", "2"), opt("韩国", "8"), opt("法国", "9"), opt("英国", "4"),
                opt("德国", "15"), opt("泰国", "10"), opt("意大利", "35"), opt("西班牙", "13"),
                opt("其他", "5,11,12,14,16,17,18,19,20,21,22,23,24,25,26,27,28,29,30,31,32,33,34,36,37,38,39,40,41,42,43,44,45,46,47,48,49,50,51,52,53,54,55,56,57,58,59,60,61,62,63,64,65,66,67,68,69,70")
            )
        }
        return filter(R.string.filter_area, R.drawable.ic_earth, "area", options)
    }

    private fun statusFilter(): AllSeriesFilterModel =
        filter(
            R.string.filter_status, R.drawable.ic_status, "is_finish",
            listOf(opt("全部状态", "-1"), opt("完结", "1"), opt("连载", "0"))
        )

    private fun payFilter(): AllSeriesFilterModel =
        filter(
            R.string.filter_pay_type, R.drawable.ic_pay, "season_status",
            listOf(opt("全部付费类型", "-1"), opt("免费", "1"), opt("付费", "2,6"), opt("大会员", "4,6"))
        )

    private fun seasonFilter(): AllSeriesFilterModel =
        filter(
            R.string.filter_season, R.drawable.ic_flower, "season_month",
            listOf(opt("全部季度", "-1"), opt("一月", "1"), opt("四月", "4"), opt("七月", "7"), opt("十月", "10"))
        )

    private fun yearFilter(): AllSeriesFilterModel =
        filter(
            R.string.filter_year, R.drawable.ic_calendar, "year",
            listOf(
                opt("全部年份", "-1"),
                opt("2026", "[2026,2027)"), opt("2025", "[2025,2026)"), opt("2024", "[2024,2025)"),
                opt("2023", "[2023,2024)"), opt("2022", "[2022,2023)"), opt("2021", "[2021,2022)"),
                opt("2020", "[2020,2021)"), opt("2019", "[2019,2020)"), opt("2018", "[2018,2019)"),
                opt("2017", "[2017,2018)"), opt("2016", "[2016,2017)"), opt("2015", "[2015,2016)"),
                opt("2014-2010", "[2010,2015)"), opt("2009-2005", "[2005,2010)"),
                opt("2004-2000", "[2000,2005)"), opt("90年代", "[1990,2000)"),
                opt("80年代", "[1980,1990)"), opt("更早", "[,1980)")
            )
        )

    private fun releaseDateFilter(): AllSeriesFilterModel =
        filter(
            R.string.filter_year, R.drawable.ic_calendar, "release_date",
            listOf(
                opt("全部年份", "-1"),
                opt("2026", "[2026-01-01 00:00:00,2027-01-01 00:00:00)"),
                opt("2025", "[2025-01-01 00:00:00,2026-01-01 00:00:00)"),
                opt("2024", "[2024-01-01 00:00:00,2025-01-01 00:00:00)"),
                opt("2023", "[2023-01-01 00:00:00,2024-01-01 00:00:00)"),
                opt("2022", "[2022-01-01 00:00:00,2023-01-01 00:00:00)"),
                opt("2021", "[2021-01-01 00:00:00,2022-01-01 00:00:00)"),
                opt("2020", "[2020-01-01 00:00:00,2021-01-01 00:00:00)"),
                opt("2019", "[2019-01-01 00:00:00,2020-01-01 00:00:00)"),
                opt("2018", "[2018-01-01 00:00:00,2019-01-01 00:00:00)"),
                opt("2017", "[2017-01-01 00:00:00,2018-01-01 00:00:00)"),
                opt("2016", "[2016-01-01 00:00:00,2017-01-01 00:00:00)"),
                opt("2015-2010", "[2010-01-01 00:00:00,2016-01-01 00:00:00)"),
                opt("2009-2005", "[2005-01-01 00:00:00,2010-01-01 00:00:00)"),
                opt("2004-2000", "[2000-01-01 00:00:00,2005-01-01 00:00:00)"),
                opt("90年代", "[1990-01-01 00:00:00,2000-01-01 00:00:00)"),
                opt("80年代", "[1980-01-01 00:00:00,1990-01-01 00:00:00)"),
                opt("更早", "[,1980-01-01 00:00:00)")
            )
        )

    private fun producerFilter(): AllSeriesFilterModel =
        filter(
            R.string.filter_publish, R.drawable.ic_publish, "producer_id",
            listOf(
                opt("全部出品", "-1"), opt("央视", "4"), opt("BBC", "1"), opt("探索频道", "7"),
                opt("国家地理", "14"), opt("NHK", "2"), opt("历史频道", "6"), opt("卫视", "8"),
                opt("自制", "9"), opt("ITV", "5"), opt("SKY", "3"), opt("ZDF", "10"),
                opt("合作机构", "11"), opt("国内其他", "12"), opt("国外其他", "13")
            )
        )

    private fun styleFilter(type: Int): AllSeriesFilterModel {
        val options = when (type) {
            SeriesTypeEnum.Anime.type, SeriesTypeEnum.ChinaAnime.type -> listOf(
                opt("全部风格", "-1"), opt("原创", "10010"), opt("漫画改", "10011"), opt("小说改", "10012"),
                opt("游戏改", "10013"), opt("特摄", "10102"), opt("布袋戏", "10015"), opt("热血", "10016"),
                opt("穿越", "10017"), opt("奇幻", "10018"), opt("战斗", "10020"), opt("搞笑", "10021"),
                opt("日常", "10022"), opt("科幻", "10023"), opt("萌系", "10024"), opt("治愈", "10025"),
                opt("校园", "10026"), opt("少儿", "10027"), opt("泡面", "10028"), opt("恋爱", "10029"),
                opt("少女", "10030"), opt("魔法", "10031"), opt("冒险", "10032"), opt("历史", "10033"),
                opt("架空", "10034"), opt("机战", "10035"), opt("神魔", "10036"), opt("声控", "10037"),
                opt("运动", "10038"), opt("励志", "10039"), opt("音乐", "10040"), opt("推理", "10041"),
                opt("社团", "10042"), opt("智斗", "10043"), opt("催泪", "10044"), opt("美食", "10045"),
                opt("偶像", "10046"), opt("乙女", "10047"), opt("职场", "10048")
            )
            SeriesTypeEnum.Drama.type -> listOf(
                opt("全部风格", "-1"), opt("搞笑", "10021"), opt("奇幻", "10018"), opt("战争", "10058"),
                opt("武侠", "10078"), opt("青春", "10079"), opt("短剧", "10103"), opt("都市", "10080"),
                opt("古装", "10081"), opt("谍战", "10082"), opt("经典", "10083"), opt("情感", "10084"),
                opt("悬疑", "10057"), opt("励志", "10039"), opt("神话", "10085"), opt("穿越", "10017"),
                opt("年代", "10086"), opt("农村", "10087"), opt("刑侦", "10088"), opt("剧情", "10050"),
                opt("家庭", "10061"), opt("历史", "10033"), opt("军旅", "10089")
            )
            SeriesTypeEnum.Movie.type -> listOf(
                opt("全部风格", "-1"), opt("短片", "10104"), opt("剧情", "10050"), opt("喜剧", "10051"),
                opt("爱情", "10052"), opt("动作", "10053"), opt("恐怖", "10054"), opt("科幻", "10023"),
                opt("犯罪", "10055"), opt("惊悚", "10056"), opt("悬疑", "10057"), opt("奇幻", "10018"),
                opt("战争", "10058"), opt("动画", "10059"), opt("传记", "10060"), opt("家庭", "10061"),
                opt("歌舞", "10062"), opt("历史", "10033"), opt("冒险", "10032"), opt("纪实", "10063"),
                opt("灾难", "10064"), opt("漫画改", "10011"), opt("小说改", "10012")
            )
            SeriesTypeEnum.Variety.type -> listOf(
                opt("全部风格", "-1"), opt("音乐", "10040"), opt("访谈", "10090"), opt("脱口秀", "10091"),
                opt("真人秀", "10092"), opt("选秀", "10094"), opt("美食", "10045"), opt("旅游", "10095"),
                opt("晚会", "10098"), opt("演唱会", "10096"), opt("情感", "10084"), opt("喜剧", "10051"),
                opt("亲子", "10097"), opt("文化", "10100"), opt("职场", "10048"), opt("萌宠", "10069"),
                opt("养成", "10099")
            )
            SeriesTypeEnum.Documentary.type -> listOf(
                opt("全部风格", "-1"), opt("历史", "10033"), opt("美食", "10045"), opt("人文", "10065"),
                opt("科技", "10066"), opt("探险", "10067"), opt("宇宙", "10068"), opt("萌宠", "10069"),
                opt("社会", "10070"), opt("动物", "10071"), opt("自然", "10072"), opt("医疗", "10073"),
                opt("军事", "10074"), opt("灾难", "10064"), opt("罪案", "10075"), opt("神秘", "10076"),
                opt("旅行", "10077"), opt("运动", "10038"), opt("电影", "-10")
            )
            else -> listOf(opt("全部风格", "-1"))
        }
        return filter(R.string.filter_style, R.drawable.tab_dynamic, "style_id", options)
    }

    private fun buildFiltersForType(type: Int): List<AllSeriesFilterModel> = when (type) {
        SeriesTypeEnum.Anime.type -> listOf(
            orderFilter(type), typeFilter(), spokenFilter(), areaFilter(type),
            statusFilter(), payFilter(), seasonFilter(), yearFilter(), styleFilter(type)
        )
        SeriesTypeEnum.ChinaAnime.type -> listOf(
            orderFilter(type), typeFilter(), statusFilter(), payFilter(), yearFilter(), styleFilter(type)
        )
        SeriesTypeEnum.Movie.type -> listOf(
            orderFilter(type), areaFilter(type), styleFilter(type), releaseDateFilter(), payFilter()
        )
        SeriesTypeEnum.Drama.type -> listOf(
            orderFilter(type), areaFilter(type), styleFilter(type), releaseDateFilter(), payFilter()
        )
        SeriesTypeEnum.Documentary.type -> listOf(
            orderFilter(type), styleFilter(type), producerFilter(), releaseDateFilter(), payFilter()
        )
        SeriesTypeEnum.Variety.type -> listOf(
            orderFilter(type), payFilter(), styleFilter(type)
        )
        else -> listOf(orderFilter(type))
    }

    private class FilterRailAdapter(
        private val filters: List<AllSeriesFilterModel>,
        private val onFilterFocused: (Boolean) -> Unit,
        private val onFilterClicked: (Int) -> Unit
    ) : RecyclerView.Adapter<FilterRailAdapter.VH>() {

        fun allFilters(): List<AllSeriesFilterModel> = filters
        fun getFilter(pos: Int): AllSeriesFilterModel? = filters.getOrNull(pos)

        class VH(itemView: View) : RecyclerView.ViewHolder(itemView) {
            val clickView: View = itemView.findViewById(R.id.click_view)
            val icon: AppCompatImageView = itemView.findViewById(R.id.image_icon)
            val label: AppCompatTextView = itemView.findViewById(R.id.text_filter)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.cell_series_filter, parent, false)
            return VH(v)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = filters[position]
            holder.icon.setImageResource(item.iconResourceId)
            val options = item.options
            val selectedIdx = item.currentSelect
            val isFiltered = options != null && selectedIdx > 0 && selectedIdx < options.size
            val text = if (options != null && selectedIdx in options.indices) {
                options[selectedIdx].title
            } else {
                item.title
            }
            holder.label.text = text

            val accentColor = Color.parseColor("#FFB388FF")
            val normalColor = Color.WHITE
            val tint = if (isFiltered) accentColor else normalColor
            holder.icon.setColorFilter(tint)
            holder.label.setTextColor(tint)

            holder.clickView.setOnFocusChangeListener { v, hasFocus ->
                if (hasFocus) {
                    v.setBackgroundColor(Color.parseColor("#886750A4"))
                    onFilterFocused(true)
                } else {
                    v.setBackgroundColor(Color.TRANSPARENT)
                }
            }
            holder.clickView.setOnClickListener { onFilterClicked(position) }
        }

        override fun getItemCount(): Int = filters.size
    }

    private class SeriesGridAdapter(
        private val onItemClick: (LaneItemModel) -> Unit,
        private val onItemFocused: () -> Unit
    ) : RecyclerView.Adapter<SeriesGridAdapter.VH>() {

        private val items = mutableListOf<LaneItemModel>()

        fun replaceAll(list: List<LaneItemModel>) {
            items.clear()
            items.addAll(list)
            notifyDataSetChanged()
        }

        fun appendAll(list: List<LaneItemModel>) {
            if (list.isEmpty()) return
            val start = items.size
            items.addAll(list)
            notifyItemRangeInserted(start, list.size)
        }

        class VH(itemView: View) : RecyclerView.ViewHolder(itemView) {
            val clickView: View = itemView.findViewById(R.id.click_view)
            val image: AppCompatImageView = itemView.findViewById(R.id.imageView)
            val badge: AppCompatTextView = itemView.findViewById(R.id.text_badge)
            val title: AppCompatTextView = itemView.findViewById(R.id.textView)
            val sub: AppCompatTextView = itemView.findViewById(R.id.text_sub)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.cell_series, parent, false)
            // Let GridLayoutManager divide width evenly across 6 columns
            v.layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            val vh = VH(v)
            val radiusPx = 8f * parent.resources.displayMetrics.density
            vh.image.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
                }
            }
            vh.image.clipToOutline = true
            return vh
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            val dp = holder.itemView.resources.displayMetrics.density
            holder.title.text = item.title.orEmpty()
            holder.title.setTextColor(Color.WHITE)
            holder.sub.text = item.subTitle.orEmpty()
                .ifEmpty { item.desc.orEmpty() }
                .ifEmpty { item.new_ep?.index_show.orEmpty() }
            holder.sub.setTextColor(Color.parseColor("#B8FFFFFF"))

            val badgeText = item.badge_info?.text.orEmpty()
            val badgeColorHex = item.badge_info?.bg_color.orEmpty()
            if (badgeText.isNotEmpty()) {
                holder.badge.visibility = View.VISIBLE
                holder.badge.text = badgeText
                holder.badge.setTextColor(Color.WHITE)
                val bgColor = runCatching {
                    if (badgeColorHex.startsWith("#")) Color.parseColor(badgeColorHex)
                    else throw IllegalArgumentException()
                }.getOrElse {
                    when {
                        badgeText.contains("会员") -> Color.parseColor("#FFFB7299")
                        badgeText.contains("独家") || badgeText.contains("出品") -> Color.parseColor("#FF00A1D6")
                        else -> Color.parseColor("#FFFB7299")
                    }
                }
                holder.badge.background = GradientDrawable().apply {
                    setColor(bgColor)
                    cornerRadii = floatArrayOf(0f, 0f, 8f * dp, 8f * dp, 0f, 0f, 6f * dp, 6f * dp)
                }
            } else {
                holder.badge.visibility = View.GONE
            }

            val rawCover = item.cover.orEmpty()
            val normUrl = when {
                rawCover.startsWith("//") -> "https:$rawCover"
                rawCover.startsWith("http://") -> rawCover.replaceFirst("http://", "https://")
                else -> rawCover
            }
            val finalUrl = if (normUrl.contains("hdslb.com") && !normUrl.contains("@")) {
                "${normUrl}@360w_480h_1c.webp"
            } else normUrl

            Glide.with(holder.image.context)
                .load(finalUrl)
                .override(360, 480)
                .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                .placeholder(R.drawable.video_placeholder_bg)
                .error(R.drawable.video_placeholder_bg)
                .centerCrop()
                .dontAnimate()
                .into(holder.image)

            holder.clickView.setOnClickListener { onItemClick(item) }
            holder.clickView.setOnFocusChangeListener { v, hasFocus ->
                if (hasFocus) onItemFocused()
                val scale = if (hasFocus) 1.05f else 1.0f
                v.animate().scaleX(scale).scaleY(scale).setDuration(90L).withLayer().start()
            }
        }

        override fun getItemCount(): Int = items.size
    }

    companion object {
        private const val ARG_SEASON_TYPE = "season_type"

        fun newInstance(seasonType: Int): AllSeriesFragment = AllSeriesFragment().apply {
            arguments = Bundle().apply { putInt(ARG_SEASON_TYPE, seasonType) }
        }
    }
}
