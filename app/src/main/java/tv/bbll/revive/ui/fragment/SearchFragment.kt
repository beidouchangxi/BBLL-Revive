package tv.bbll.revive.ui.fragment

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.Html
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.tabs.TabLayout
import tv.bbll.revive.R
import tv.bbll.revive.model.search.SearchType
import tv.bbll.revive.network.LanSearchServer
import tv.bbll.revive.network.NetResultCallback
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.network.response.BaseResponse
import tv.bbll.revive.network.response.HotWordWrapper
import tv.bbll.revive.network.response.SearchResponseWrapper
import tv.bbll.revive.ui.MainActivity
import tv.bbll.revive.ui.adapter.MediaCardItem
import tv.bbll.revive.ui.adapter.VideoGridAdapter
import tv.bbll.revive.ui.view.keyboard.KeyboardView
import tv.bbll.revive.util.PrefUtil
import okhttp3.Cookie
import org.json.JSONArray
import org.json.JSONObject
import org.koin.android.ext.android.inject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class SearchFragment : Fragment() {

    private val networkManager: NetworkManager by inject()
    private val mainHandler = Handler(Looper.getMainLooper())

    private lateinit var editText: EditText
    private lateinit var keyboardView: KeyboardView
    private lateinit var centerRecyclerView: RecyclerView
    private lateinit var hotRecyclerView: RecyclerView
    private lateinit var resultContainer: ViewGroup
    private lateinit var resultTabLayout: TabLayout
    private lateinit var orderButton: View
    private lateinit var orderText: TextView
    private lateinit var resultRecyclerView: RecyclerView
    private lateinit var resultAdapter: VideoGridAdapter
    private lateinit var centerAdapter: PillListAdapter
    private lateinit var hotAdapter: PillListAdapter

    private var lanSearchServer: LanSearchServer? = null
    private val hotKeywords = mutableListOf<String>()
    private val hotDisplayToQuery = mutableMapOf<String, String>()
    private val searchHistory = mutableListOf<String>()

    private var currentKeyword: String = ""
    private var currentSearchType: SearchType = SearchType.Video
    private var currentOrderIndex: Int = 0
    private val searchOrders = listOf(
        "totalrank" to "综合排序",
        "click" to "最多点击",
        "pubdate" to "最新发布",
        "dm" to "最多弹幕",
        "stow" to "最多收藏"
    )
    private var searchPage: Int = 1
    private var searchLoading: Boolean = false
    private var searchHasMore: Boolean = true
    private var pendingSuggestRunnable: Runnable? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_search_new, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        editText = view.findViewById(R.id.edit_text)
        keyboardView = view.findViewById(R.id.view_keyboard)
        centerRecyclerView = view.findViewById(R.id.recycler_view_center)
        hotRecyclerView = view.findViewById(R.id.recycler_view_end)
        resultContainer = view.findViewById(R.id.view_search_result)

        centerRecyclerView.layoutManager = LinearLayoutManager(requireContext())
        hotRecyclerView.layoutManager = LinearLayoutManager(requireContext())

        loadHistoryFromPrefs()

        centerAdapter = PillListAdapter(
            prefix = "🕒 ",
            onClick = { keyword ->
                editText.setText(keyword)
                editText.setSelection(keyword.length)
                performSearch(keyword, append = false)
            },
            onLongClick = { keyword ->
                if (editText.text.toString().trim().isEmpty()) {
                    removeHistoryItem(keyword)
                    Toast.makeText(requireContext(), "已删除搜索记录：$keyword", Toast.LENGTH_SHORT).show()
                    true
                } else false
            }
        )
        centerRecyclerView.adapter = centerAdapter

        hotAdapter = PillListAdapter(
            prefix = "🔥 ",
            onClick = { display ->
                val actualKeyword = hotDisplayToQuery[display] ?: display
                editText.setText(actualKeyword)
                editText.setSelection(actualKeyword.length)
                performSearch(actualKeyword, append = false)
            }
        )
        hotRecyclerView.adapter = hotAdapter

        // Bind original TabLayout (视频/番剧/影视/直播/用户) & sort button inside view_search_result
        resultTabLayout = resultContainer.findViewById(R.id.tab_search_result)
        orderButton = resultContainer.findViewById(R.id.button_order)
        orderText = resultContainer.findViewById(R.id.text_order)
        resultContainer.findViewById<View>(R.id.view_pager_result)?.visibility = View.GONE

        val searchTabs = listOf(
            "视频" to SearchType.Video,
            "番剧" to SearchType.Animation,
            "影视" to SearchType.FilmAndTv,
            "直播" to SearchType.LiveRoom,
            "用户" to SearchType.User
        )
        resultTabLayout.removeAllTabs()
        searchTabs.forEach { (title, _) ->
            resultTabLayout.addTab(resultTabLayout.newTab().setText(title))
        }
        resultTabLayout.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                val (_, type) = searchTabs.getOrElse(tab.position) { searchTabs.first() }
                if (currentSearchType != type) {
                    currentSearchType = type
                    orderButton.visibility = if (type == SearchType.Video) View.VISIBLE else View.GONE
                    if (currentKeyword.isNotEmpty() && resultContainer.visibility == View.VISIBLE) {
                        performSearch(currentKeyword, append = false)
                    }
                }
            }
            override fun onTabUnselected(tab: TabLayout.Tab) {}
            override fun onTabReselected(tab: TabLayout.Tab) {
                if (currentKeyword.isNotEmpty() && resultContainer.visibility == View.VISIBLE) {
                    performSearch(currentKeyword, append = false)
                }
            }
        })

        orderText.text = searchOrders[currentOrderIndex].second
        orderButton.setOnClickListener {
            currentOrderIndex = (currentOrderIndex + 1) % searchOrders.size
            orderText.text = searchOrders[currentOrderIndex].second
            if (currentKeyword.isNotEmpty()) {
                performSearch(currentKeyword, append = false)
            }
        }

        val dp = resources.displayMetrics.density
        val grid = GridLayoutManager(requireContext(), 4)
        resultRecyclerView = RecyclerView(requireContext()).apply {
            layoutManager = grid
            setHasFixedSize(true)
            setItemViewCacheSize(16)
            layoutParams = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams(
                0,
                0
            ).apply {
                topToBottom = R.id.tab_search_result
                bottomToBottom = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID
                startToStart = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID
                endToEnd = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID
            }
            setPadding((16f * dp).toInt(), (8f * dp).toInt(), (16f * dp).toInt(), (28f * dp).toInt())
            clipToPadding = false
        }
        resultAdapter = VideoGridAdapter { item ->
            val act = activity as? MainActivity ?: return@VideoGridAdapter
            when {
                item.isLive -> act.openLivePlayer(item.roomId, item.title, item.upName, item.bvid)
                currentSearchType == SearchType.User && item.bvid.isNotEmpty() -> act.openUpSpace(item.bvid, item.title)
                else -> act.openVideoPlayer(item.bvid, item.aid, item.cid, item.title, item.upName)
            }
        }
        resultRecyclerView.adapter = resultAdapter
        resultRecyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (dy > 0 && !searchLoading && searchHasMore && currentKeyword.isNotEmpty()) {
                    val last = grid.findLastVisibleItemPosition()
                    if (last >= resultAdapter.itemCount - 8) {
                        searchPage++
                        performSearch(currentKeyword, append = true)
                    }
                }
            }
        })
        resultContainer.addView(resultRecyclerView)

        editText.isFocusable = true
        editText.isFocusableInTouchMode = true
        editText.setOnClickListener {
            if (resultContainer.visibility == View.VISIBLE) {
                showKeyboardMode()
            }
            showSystemKeyboard()
        }

        // Wire KeyboardView actions
        keyboardView.onKeyInput = { ch ->
            editText.append(ch)
        }
        keyboardView.onBackspace = {
            val s = editText.text.toString()
            if (s.isNotEmpty()) {
                editText.setText(s.dropLast(1))
                editText.setSelection(editText.text.length)
            }
        }
        keyboardView.onClear = {
            editText.setText("")
            showKeyboardMode()
        }
        keyboardView.onSearch = {
            val q = editText.text.toString().trim()
            if (q.isNotEmpty()) {
                performSearch(q, append = false)
            } else {
                Toast.makeText(requireContext(), "请输入搜索关键词", Toast.LENGTH_SHORT).show()
            }
        }
        keyboardView.onRequestPhoneQrUrl = {
            startLanServer()
        }

        // Instant pinyin-initial & keyword search suggestions when typing; search history when empty
        editText.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val term = s?.toString()?.trim().orEmpty()
                pendingSuggestRunnable?.let { mainHandler.removeCallbacks(it) }
                if (term.isEmpty()) {
                    showHistoryInCenter()
                    return
                }
                val task = Runnable { fetchSearchSuggestions(term) }
                pendingSuggestRunnable = task
                mainHandler.postDelayed(task, 180L)
            }
        })

        editText.setOnEditorActionListener { _, actionId, event ->
            val isSearchAction = actionId == EditorInfo.IME_ACTION_SEARCH ||
                actionId == EditorInfo.IME_ACTION_DONE ||
                actionId == EditorInfo.IME_ACTION_GO ||
                (event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
            if (isSearchAction) {
                val q = editText.text.toString().trim()
                if (q.isNotEmpty()) {
                    hideSystemKeyboard()
                    performSearch(q, append = false)
                }
                true
            } else false
        }

        showHistoryInCenter()
        ensureBuvidCookie()
        loadHotWords()
    }

    private fun showSystemKeyboard() {
        editText.requestFocus()
        editText.setSelection(editText.text?.length ?: 0)
        editText.post {
            val imm = context?.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return@post
            imm.restartInput(editText)
            @Suppress("DEPRECATION")
            imm.showSoftInput(editText, InputMethodManager.SHOW_FORCED)
        }
    }

    private fun hideSystemKeyboard() {
        val imm = context?.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
        imm.hideSoftInputFromWindow(editText.windowToken, 0)
    }

    private fun startLanServer(): String? {
        val ctx = context ?: return null
        if (lanSearchServer == null) {
            lanSearchServer = LanSearchServer(
                context = ctx.applicationContext,
                getHotWords = { hotKeywords.toList() },
                getHistory = { searchHistory.toList() },
                onSearchSubmit = { kw ->
                    if (!isAdded) return@LanSearchServer
                    editText.setText(kw)
                    editText.setSelection(kw.length)
                    performSearch(kw, append = false)
                },
                onHistoryDelete = { kw ->
                    if (!isAdded) return@LanSearchServer
                    removeHistoryItem(kw)
                },
                onHistoryClear = {
                    if (!isAdded) return@LanSearchServer
                    searchHistory.clear()
                    saveHistoryToPrefs()
                    if (editText.text.toString().trim().isEmpty()) {
                        showHistoryInCenter()
                    }
                }
            )
        }
        val url = lanSearchServer?.start()
        if (url == null) {
            Toast.makeText(ctx, "启动手机输入服务失败，请检查网络连接", Toast.LENGTH_SHORT).show()
        }
        return url
    }

    private fun showKeyboardMode() {
        resultContainer.visibility = View.GONE
        keyboardView.visibility = View.VISIBLE
        hotRecyclerView.visibility = View.VISIBLE
        if (editText.text.toString().trim().isEmpty()) {
            showHistoryInCenter()
        } else if (centerAdapter.itemCount > 0) {
            centerRecyclerView.visibility = View.VISIBLE
        }
        keyboardView.requestFocus()
    }

    private fun loadHistoryFromPrefs() {
        searchHistory.clear()
        val raw = PrefUtil.getString(requireContext(), KEY_SEARCH_HISTORY, "[]")
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val s = arr.optString(i, "").trim()
                if (s.isNotEmpty()) searchHistory.add(s)
            }
        }
    }

    private fun saveHistoryToPrefs() {
        val arr = JSONArray()
        searchHistory.take(20).forEach { arr.put(it) }
        PrefUtil.putString(requireContext(), KEY_SEARCH_HISTORY, arr.toString())
    }

    private fun addHistoryItem(keyword: String) {
        val kw = keyword.trim()
        if (kw.isEmpty()) return
        searchHistory.remove(kw)
        searchHistory.add(0, kw)
        if (searchHistory.size > 20) {
            searchHistory.subList(20, searchHistory.size).clear()
        }
        saveHistoryToPrefs()
    }

    private fun removeHistoryItem(keyword: String) {
        val removedIdx = searchHistory.indexOf(keyword)
        searchHistory.remove(keyword)
        saveHistoryToPrefs()
        if (editText.text.toString().trim().isEmpty() && resultContainer.visibility != View.VISIBLE) {
            showHistoryInCenter()
            if (searchHistory.isNotEmpty()) {
                val targetIdx = removedIdx.coerceIn(0, searchHistory.lastIndex)
                centerRecyclerView.post {
                    centerRecyclerView.findViewHolderForAdapterPosition(targetIdx)?.itemView?.requestFocus()
                        ?: centerRecyclerView.getChildAt(0)?.requestFocus()
                }
            } else {
                keyboardView.post { keyboardView.requestFocus() }
            }
        }
    }

    private fun showHistoryInCenter() {
        if (resultContainer.visibility == View.VISIBLE) {
            centerRecyclerView.visibility = View.GONE
            return
        }
        if (searchHistory.isNotEmpty()) {
            centerAdapter.setPrefix("🕒 ")
            centerAdapter.submitList(searchHistory.toList())
            centerRecyclerView.visibility = View.VISIBLE
        } else {
            centerAdapter.submitList(emptyList())
            centerRecyclerView.visibility = View.GONE
        }
    }

    private fun ensureBuvidCookie() {
        val hasBuvid = networkManager.cookiePersistor.loadAll().any { it.name == "buvid3" }
        if (hasBuvid) return
        Thread {
            runCatching {
                val conn = (URL("https://api.bilibili.com/x/frontend/finger/spi").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 4000
                    readTimeout = 4000
                    setRequestProperty("User-Agent", networkManager.currentUA)
                }
                val txt = BufferedReader(InputStreamReader(conn.inputStream, "UTF-8")).use { it.readText() }
                conn.disconnect()
                val data = JSONObject(txt).optJSONObject("data")
                val b3 = data?.optString("b_3").orEmpty()
                val b4 = data?.optString("b_4").orEmpty()
                val toSave = mutableListOf<Cookie>()
                if (b3.isNotEmpty()) {
                    toSave += Cookie.Builder().name("buvid3").value(b3).domain("bilibili.com").path("/").build()
                }
                if (b4.isNotEmpty()) {
                    toSave += Cookie.Builder().name("buvid4").value(b4).domain("bilibili.com").path("/").build()
                }
                if (toSave.isNotEmpty()) {
                    networkManager.cookiePersistor.saveAll(toSave)
                }
            }
        }.start()
    }

    private fun fetchSearchSuggestions(term: String) {
        Thread {
            try {
                val encoded = URLEncoder.encode(term, "UTF-8")
                val urlStr = "https://s.search.bilibili.com/main/suggest?term=$encoded&main_ver=v1&highlight="
                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 4000
                    readTimeout = 5000
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", networkManager.currentUA)
                    setRequestProperty("Referer", "https://search.bilibili.com/")
                }
                val body = BufferedReader(InputStreamReader(conn.inputStream, "UTF-8")).use { it.readText() }
                conn.disconnect()
                val tagArr = JSONObject(body).optJSONObject("result")?.optJSONArray("tag")
                val suggestions = mutableListOf<String>()
                if (tagArr != null) {
                    for (i in 0 until tagArr.length()) {
                        val obj = tagArr.optJSONObject(i) ?: continue
                        val value = obj.optString("value", "").trim()
                        if (value.isNotEmpty()) suggestions.add(value)
                    }
                }
                mainHandler.post {
                    if (!isAdded) return@post
                    if (editText.text.toString().trim() != term) return@post
                    if (suggestions.isNotEmpty() && resultContainer.visibility != View.VISIBLE) {
                        centerAdapter.setPrefix("")
                        centerAdapter.submitList(suggestions)
                        centerRecyclerView.visibility = View.VISIBLE
                    } else {
                        centerRecyclerView.visibility = View.GONE
                    }
                }
            } catch (_: Exception) {
            }
        }.start()
    }

    private fun loadHotWords() {
        networkManager.getSearchHotWord(object : NetResultCallback<HotWordWrapper> {
            override fun onResponse(response: HotWordWrapper?) {
                if (!isAdded) return
                hotKeywords.clear()
                hotDisplayToQuery.clear()
                val displays = response?.list.orEmpty().mapNotNull { hw ->
                    val disp = hw.show_name.ifEmpty { hw.keyword }.trim()
                    val kw = hw.keyword.ifEmpty { disp }.trim()
                    if (disp.isEmpty()) null else {
                        hotKeywords.add(disp)
                        hotDisplayToQuery[disp] = kw
                        disp
                    }
                }
                hotAdapter.submitList(displays)
            }

            override fun onFailure(th: Throwable?) {}
        })
    }

    private fun performSearch(keyword: String, append: Boolean) {
        if (keyword.isEmpty()) return
        if (!append) {
            currentKeyword = keyword
            searchPage = 1
            searchHasMore = true
            addHistoryItem(keyword)
            orderButton.visibility = if (currentSearchType == SearchType.Video) View.VISIBLE else View.GONE
        }
        searchLoading = true
        val orderParam = if (currentSearchType == SearchType.Video) searchOrders[currentOrderIndex].first else "totalrank"
        networkManager.searchByTypeWbi(
            currentSearchType,
            keyword,
            searchPage,
            orderParam,
            object : NetResultCallback<BaseResponse<SearchResponseWrapper>> {
                override fun onResponse(response: BaseResponse<SearchResponseWrapper>?) {
                    searchLoading = false
                    if (!isAdded) return
                    val rawList = response?.data?.result.orEmpty()
                    if (response != null && response.code != 0 && rawList.isEmpty()) {
                        Toast.makeText(
                            requireContext(),
                            "搜索受限 (${response.code}): ${response.message ?: "请稍后重试"}",
                            Toast.LENGTH_SHORT
                        ).show()
                        return
                    }
                    val items = rawList.map { s ->
                        val rawTitle = when (currentSearchType) {
                            SearchType.User -> s.uname.orEmpty().ifEmpty { s.title.orEmpty() }
                            else -> s.title.orEmpty()
                        }
                        val cleanTitle = Html.fromHtml(rawTitle, Html.FROM_HTML_MODE_LEGACY).toString()
                        val cover = when (currentSearchType) {
                            SearchType.User -> s.upic.orEmpty().ifEmpty { s.pic.orEmpty() }
                            SearchType.Animation, SearchType.FilmAndTv -> s.cover.orEmpty().ifEmpty { s.pic.orEmpty() }
                            SearchType.LiveRoom -> s.cover.orEmpty().ifEmpty { s.pic.orEmpty() }
                            else -> s.pic.orEmpty()
                        }
                        val ownerText = when (currentSearchType) {
                            SearchType.LiveRoom -> s.uname.orEmpty()
                            SearchType.User -> s.desc.orEmpty()
                            SearchType.Animation, SearchType.FilmAndTv -> s.index_show.orEmpty()
                            else -> s.author.orEmpty()
                        }
                        MediaCardItem(
                            title = cleanTitle,
                            coverUrl = cover,
                            upName = ownerText,
                            pubTimeText = if (currentSearchType == SearchType.Video) VideoGridAdapter.formatRelativeTime(s.pubdate) else "",
                            playCountText = if (currentSearchType == SearchType.Video) VideoGridAdapter.formatCount(s.play) else "",
                            danmakuText = if (currentSearchType == SearchType.Video) VideoGridAdapter.formatCount(s.video_review) else "",
                            durationText = if (currentSearchType == SearchType.Video) s.duration.orEmpty() else s.index_show.orEmpty(),
                            bvid = if (currentSearchType == SearchType.User) s.mid.orEmpty() else s.bvid.orEmpty(),
                            aid = if (s.aid > 0L) s.aid else s.id,
                            isLive = (currentSearchType == SearchType.LiveRoom),
                            roomId = s.roomid
                        )
                    }
                    searchHasMore = items.size >= 15
                    if (!append) {
                        keyboardView.visibility = View.GONE
                        centerRecyclerView.visibility = View.GONE
                        hotRecyclerView.visibility = View.GONE
                        resultContainer.visibility = View.VISIBLE
                        resultAdapter.submitList(items, false)
                        if (items.isEmpty()) {
                            Toast.makeText(requireContext(), "未找到相关视频", Toast.LENGTH_SHORT).show()
                        } else {
                            resultRecyclerView.post {
                                resultRecyclerView.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
                                    ?: resultRecyclerView.getChildAt(0)?.requestFocus()
                            }
                        }
                    } else if (items.isNotEmpty()) {
                        resultAdapter.submitList(items, true)
                    }
                }

                override fun onFailure(th: Throwable?) {
                    searchLoading = false
                    if (!isAdded) return
                    Toast.makeText(requireContext(), "搜索失败: ${th?.message ?: "网络异常"}", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    override fun onDestroyView() {
        super.onDestroyView()
        pendingSuggestRunnable?.let { mainHandler.removeCallbacks(it) }
        lanSearchServer?.stop()
        lanSearchServer = null
    }

    /**
     * Stadium pill-shaped list adapter matching original BBLL hot search & history chips.
     */
    private class PillListAdapter(
        private var prefix: String,
        private val onClick: (String) -> Unit,
        private val onLongClick: ((String) -> Boolean)? = null
    ) : RecyclerView.Adapter<PillListAdapter.VH>() {

        private val items = mutableListOf<String>()

        fun setPrefix(newPrefix: String) {
            prefix = newPrefix
        }

        fun submitList(newItems: List<String>) {
            items.clear()
            items.addAll(newItems)
            notifyDataSetChanged()
        }

        class VH(val tv: TextView) : RecyclerView.ViewHolder(tv)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val dp = parent.resources.displayMetrics.density
            val normalBg = GradientDrawable().apply {
                setColor(Color.parseColor("#665A5E68"))
                cornerRadius = 999f * dp
            }
            val focusedBg = GradientDrawable().apply {
                setColor(Color.parseColor("#FF9575CD"))
                cornerRadius = 999f * dp
            }
            val tv = TextView(parent.context).apply {
                textSize = 20f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding((22f * dp).toInt(), (11f * dp).toInt(), (22f * dp).toInt(), (11f * dp).toInt())
                isFocusable = true
                isClickable = true
                isLongClickable = (onLongClick != null)
                background = normalBg
                layoutParams = RecyclerView.LayoutParams(
                    RecyclerView.LayoutParams.WRAP_CONTENT,
                    RecyclerView.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(0, (7f * dp).toInt(), 0, (7f * dp).toInt()) }
                setOnFocusChangeListener { v, hasFocus ->
                    v.background = if (hasFocus) focusedBg else normalBg
                }
            }
            return VH(tv)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val raw = items[position]
            holder.tv.text = "$prefix$raw"
            holder.tv.setOnClickListener { onClick(raw) }
            if (onLongClick != null) {
                holder.tv.setOnLongClickListener { onLongClick.invoke(raw) }
            }
        }

        override fun getItemCount(): Int = items.size
    }

    companion object {
        private const val KEY_SEARCH_HISTORY = "bbll_search_history_list"
    }
}
